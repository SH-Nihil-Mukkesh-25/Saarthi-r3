"""Sarvam Bulbul and ElevenLabs TTS clients. Both stream raw 16 kHz mono s16le PCM.

Model and voice IDs come from settings, pinned by eval/voice_lab/probe.py
(results: docs/evals/VOICE_LAB.md).
"""

from __future__ import annotations

import asyncio
from collections.abc import AsyncGenerator, AsyncIterator
from typing import Any, Protocol

import httpx

from app.core.logging import get_logger

log = get_logger(__name__)

SAMPLE_RATE = 16_000
_ELEVEN_V3 = "eleven_v3"
_LANGUAGE_CODE_MODELS = ("eleven_flash", "eleven_turbo")  # only these accept language_code


class TtsProviderError(RuntimeError):
    """A provider refused or dropped a synthesis request. `status` is the HTTP status, if any."""

    def __init__(self, provider: str, status: int | None, detail: str) -> None:
        super().__init__(f"{provider} tts failed ({status}): {detail[:200]}")
        self.provider = provider
        self.status = status


class NoCache(bytes):
    """Audio from a stand-in model (flash after a slow v3 start).

    Play it, but don't cache it as the real voice.
    """


class TtsProvider(Protocol):
    name: str

    @property
    def uses_tone(self) -> bool: ...

    def settings_tag(self, locale: str, rate: float) -> str: ...

    def stream(
        self, text: str, locale: str, rate: float, tone: str | None = None
    ) -> AsyncIterator[bytes]: ...


def _clamp(value: float, low: float, high: float) -> float:
    return round(min(high, max(low, value)), 2)


async def _post_pcm(
    client: httpx.AsyncClient,
    provider: str,
    url: str,
    *,
    headers: dict[str, str],
    body: dict[str, Any],
    params: dict[str, str] | None = None,
) -> AsyncGenerator[bytes, None]:
    """POST and yield sample-aligned PCM chunks (an HTTP chunk can split a 2-byte sample)."""
    try:
        async with client.stream("POST", url, headers=headers, json=body, params=params) as resp:
            if resp.status_code != 200:
                detail = (await resp.aread())[:300].decode(errors="replace")
                raise TtsProviderError(provider, resp.status_code, detail)
            carry = b""
            async for chunk in resp.aiter_bytes():
                data = carry + chunk
                cut = len(data) & ~1
                carry = data[cut:]
                if cut:
                    yield data[:cut]
    except httpx.HTTPError as exc:
        raise TtsProviderError(provider, None, type(exc).__name__) from exc


class SarvamTts:
    """Sarvam `/text-to-speech/stream` (Bulbul). Pace follows the user's speech rate.

    `models` optionally overrides `model` per locale (e.g. bulbul:v3 for Tamil).
    A locale without a speaker uses the en-IN speaker and that speaker's model.
    """

    name = "sarvam"
    uses_tone = False

    def __init__(
        self,
        client: httpx.AsyncClient,
        *,
        api_key: str,
        model: str,
        speakers: dict[str, str],
        base_url: str,
        models: dict[str, str] | None = None,
    ) -> None:
        self._client = client
        self._api_key = api_key
        self._model = model
        self._models = models or {}
        self._speakers = speakers
        self._url = f"{base_url.rstrip('/')}/text-to-speech/stream"

    def _voice_locale(self, locale: str) -> str:
        return locale if self._speakers.get(locale) else "en-IN"

    def _speaker(self, locale: str) -> str:
        return self._speakers[self._voice_locale(locale)]

    def _model_for(self, locale: str) -> str:
        return self._models.get(self._voice_locale(locale)) or self._model

    def settings_tag(self, locale: str, rate: float) -> str:
        return f"{self._model_for(locale)}|{self._speaker(locale)}|{_clamp(rate, 0.5, 2.0)}"

    async def stream(
        self, text: str, locale: str, rate: float, tone: str | None = None
    ) -> AsyncIterator[bytes]:
        body = {
            "text": text,
            "target_language_code": locale,
            "model": self._model_for(locale),
            "speaker": self._speaker(locale),
            "pace": _clamp(rate, 0.5, 2.0),
            "speech_sample_rate": SAMPLE_RATE,
            "output_audio_codec": "linear16",
        }
        async for chunk in _post_pcm(
            self._client,
            self.name,
            self._url,
            headers={"api-subscription-key": self._api_key},
            body=body,
        ):
            yield chunk


class ElevenTts:
    """ElevenLabs `/v1/text-to-speech/{voice}/stream`.

    With eleven_v3 the line's tone tag is prepended. A v3 first byte slower than
    `first_byte_s` (or a v3 error) hands the line to `fallback_model`, uncached.
    """

    name = "elevenlabs"

    def __init__(
        self,
        client: httpx.AsyncClient,
        *,
        api_key: str,
        model: str,
        fallback_model: str,
        voices: dict[str, str],
        base_url: str,
        first_byte_s: float = 2.0,
    ) -> None:
        self._client = client
        self._api_key = api_key
        self._model = model
        self._fallback_model = fallback_model
        self._voices = voices
        self._base = base_url.rstrip("/")
        self._first_byte_s = first_byte_s

    @property
    def uses_tone(self) -> bool:
        return self._model.startswith(_ELEVEN_V3)

    def _voice(self, locale: str) -> str:
        return self._voices.get(locale) or self._voices["en-IN"]

    def settings_tag(self, locale: str, rate: float) -> str:
        if self.uses_tone:
            return f"{self._model}|{self._voice(locale)}"
        return f"{self._model}|{self._voice(locale)}|{_clamp(rate, 0.7, 1.2)}"

    def _body(
        self, text: str, locale: str, rate: float, model: str, tone: str | None
    ) -> dict[str, Any]:
        if model.startswith(_ELEVEN_V3):
            settings: dict[str, Any] = {"stability": 0.5, "similarity_boost": 0.9}
            text = f"{tone} {text}" if tone else text
        else:
            settings = {
                "stability": 0.7,
                "similarity_boost": 0.75,
                "style": 0.0,
                "use_speaker_boost": True,
                "speed": _clamp(rate, 0.7, 1.2),
            }
        body: dict[str, Any] = {"text": text, "model_id": model, "voice_settings": settings}
        if model.startswith(_LANGUAGE_CODE_MODELS):
            body["language_code"] = locale.split("-")[0]
        return body

    def _post(
        self, text: str, locale: str, rate: float, model: str, tone: str | None
    ) -> AsyncGenerator[bytes, None]:
        return _post_pcm(
            self._client,
            self.name,
            f"{self._base}/v1/text-to-speech/{self._voice(locale)}/stream",
            headers={"xi-api-key": self._api_key},
            body=self._body(text, locale, rate, model, tone),
            params={"output_format": f"pcm_{SAMPLE_RATE}"},
        )

    async def stream(
        self, text: str, locale: str, rate: float, tone: str | None = None
    ) -> AsyncIterator[bytes]:
        if not self.uses_tone:
            async for chunk in self._post(text, locale, rate, self._model, None):
                yield chunk
            return
        gen = self._post(text, locale, rate, self._model, tone)
        try:
            first = await asyncio.wait_for(anext(gen), self._first_byte_s)
        except StopAsyncIteration:
            return
        except (TimeoutError, TtsProviderError) as exc:
            await gen.aclose()
            log.warning("eleven_v3_fallback", reason=type(exc).__name__, model=self._fallback_model)
            async for chunk in self._post(text, locale, rate, self._fallback_model, None):
                yield NoCache(chunk)
            return
        yield first
        async for chunk in gen:
            yield chunk
