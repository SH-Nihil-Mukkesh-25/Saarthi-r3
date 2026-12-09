"""Batch speech-to-text: Sarvam saaras (primary) then ElevenLabs Scribe (fallback).

A provider that fails `breaker_failures` times in a row is skipped for `breaker_cooldown_s`,
unless it is the only one left. Audio is forwarded and never stored by Saarthi.
"""

from __future__ import annotations

import time
from collections.abc import Callable
from dataclasses import dataclass
from typing import Any, Protocol

import httpx

from app.core.config import Settings, get_settings
from app.core.latency import record_stage_latency
from app.core.logging import get_logger
from app.integrations.voice.text import locale_for

log = get_logger(__name__)

_THREE_LETTER = {"eng": "en", "tam": "ta", "hin": "hi"}


@dataclass(frozen=True)
class Transcript:
    text: str
    language: str | None


class SttUnavailableError(RuntimeError):
    """No provider could transcribe the clip."""


class SttProviderError(RuntimeError):
    def __init__(self, provider: str, status: int | None, detail: str) -> None:
        super().__init__(f"{provider} stt failed ({status}): {detail[:200]}")
        self.provider = provider
        self.status = status


class SttProvider(Protocol):
    name: str

    async def transcribe(self, wav: bytes, language: str | None) -> Transcript: ...


def _short_language(code: str | None) -> str | None:
    """'ta-IN' / 'tam' / 'ta' -> 'ta'; unknown -> None."""
    if not code:
        return None
    low = code.lower()
    if low in _THREE_LETTER:
        return _THREE_LETTER[low]
    short = low.split("-")[0]
    return short if short in ("en", "ta", "hi") else None


async def _post_wav(
    client: httpx.AsyncClient,
    provider: str,
    url: str,
    headers: dict[str, str],
    data: dict[str, str],
    wav: bytes,
) -> dict[str, Any]:
    try:
        resp = await client.post(
            url, headers=headers, data=data, files={"file": ("speech.wav", wav, "audio/wav")}
        )
    except httpx.HTTPError as exc:
        raise SttProviderError(provider, None, type(exc).__name__) from exc
    if resp.status_code != 200:
        raise SttProviderError(provider, resp.status_code, resp.text)
    body: dict[str, Any] = resp.json()
    return body


class SarvamStt:
    """Sarvam `/speech-to-text`. codemix mode keeps English words in Latin script."""

    name = "sarvam"

    def __init__(
        self, client: httpx.AsyncClient, *, api_key: str, model: str, mode: str, base_url: str
    ) -> None:
        self._client = client
        self._api_key = api_key
        self._model = model
        self._mode = mode
        self._url = f"{base_url.rstrip('/')}/speech-to-text"

    async def transcribe(self, wav: bytes, language: str | None) -> Transcript:
        # Explicit language whenever known: auto-detect mislabels short Indic phrases.
        code = locale_for(language) if language else "unknown"
        data = {"model": self._model, "mode": self._mode, "language_code": code}
        body = await _post_wav(
            self._client, self.name, self._url, {"api-subscription-key": self._api_key}, data, wav
        )
        text = str(body.get("transcript") or "").strip()
        return Transcript(text=text, language=_short_language(body.get("language_code")))


class ElevenStt:
    """ElevenLabs Scribe `/v1/speech-to-text`."""

    name = "elevenlabs"

    def __init__(
        self, client: httpx.AsyncClient, *, api_key: str, model: str, base_url: str
    ) -> None:
        self._client = client
        self._api_key = api_key
        self._model = model
        self._url = f"{base_url.rstrip('/')}/v1/speech-to-text"

    async def transcribe(self, wav: bytes, language: str | None) -> Transcript:
        data = {"model_id": self._model}
        short = _short_language(language)
        if short:
            data["language_code"] = short
        body = await _post_wav(
            self._client, self.name, self._url, {"xi-api-key": self._api_key}, data, wav
        )
        text = str(body.get("text") or "").strip()
        return Transcript(text=text, language=_short_language(body.get("language_code")))


class SttChain:
    def __init__(
        self,
        providers: list[SttProvider],
        *,
        breaker_failures: int = 3,
        breaker_cooldown_s: float = 60.0,
        clock: Callable[[], float] = time.monotonic,
    ) -> None:
        self._providers = providers
        self._breaker_failures = breaker_failures
        self._cooldown = breaker_cooldown_s
        self._clock = clock
        self._fails: dict[str, int] = {}
        self._open_until: dict[str, float] = {}

    @property
    def configured(self) -> bool:
        return bool(self._providers)

    def _candidates(self) -> list[SttProvider]:
        now = self._clock()
        healthy = [p for p in self._providers if self._open_until.get(p.name, 0.0) <= now]
        return healthy or list(self._providers)  # never leave the user with nothing to try

    def _record(self, name: str, ok: bool) -> None:
        if ok:
            self._fails[name] = 0
            return
        self._fails[name] = self._fails.get(name, 0) + 1
        if self._fails[name] >= self._breaker_failures:
            self._open_until[name] = self._clock() + self._cooldown
            log.warning("stt_breaker_open", provider=name, cooldown_s=self._cooldown)

    async def transcribe(self, wav: bytes, language: str | None) -> Transcript:
        if not self._providers:
            raise SttUnavailableError("no STT provider configured")
        errors: list[str] = []
        for provider in self._candidates():
            t0 = time.monotonic()
            try:
                result = await provider.transcribe(wav, language)
            except SttProviderError as exc:
                self._record(provider.name, ok=False)
                record_stage_latency(
                    "stt",
                    (time.monotonic() - t0) * 1000.0,
                    provider=provider.name,
                    outcome=f"error_{exc.status}",
                )
                log.warning("stt_provider_failed", provider=provider.name, status=exc.status)
                errors.append(str(exc))
                continue
            self._record(provider.name, ok=True)
            record_stage_latency(
                "stt", (time.monotonic() - t0) * 1000.0, provider=provider.name, outcome="ok"
            )
            return result
        raise SttUnavailableError("; ".join(errors))


def _build_providers(settings: Settings, client: httpx.AsyncClient) -> list[SttProvider]:
    available: dict[str, SttProvider] = {}
    if settings.sarvam_api_key:
        available["sarvam"] = SarvamStt(
            client,
            api_key=settings.sarvam_api_key,
            model=settings.sarvam_stt_model,
            mode=settings.sarvam_stt_mode,
            base_url=settings.sarvam_base_url,
        )
    if settings.elevenlabs_api_key:
        available["elevenlabs"] = ElevenStt(
            client,
            api_key=settings.elevenlabs_api_key,
            model=settings.elevenlabs_stt_model,
            base_url=settings.elevenlabs_base_url,
        )
    order = [n.strip() for n in settings.stt_provider_order.split(",") if n.strip()]
    for name in order:
        if name not in available:
            log.warning("stt_provider_skipped", provider=name, reason="no API key or unknown name")
    return [available[n] for n in order if n in available]


_chain: SttChain | None = None


def get_stt_chain() -> SttChain:
    global _chain
    if _chain is None:
        settings = get_settings()
        client = httpx.AsyncClient(
            timeout=httpx.Timeout(settings.stt_timeout_seconds, connect=3.0),
            limits=httpx.Limits(keepalive_expiry=600),
        )
        _chain = SttChain(_build_providers(settings, client))
    return _chain


def reset_stt_chain() -> None:
    """Drop the cached chain (tests / settings reload)."""
    global _chain
    _chain = None


async def transcribe_wav(audio: bytes, *, language: str | None = None) -> Transcript:
    """Transcribe a WAV clip. `language` (en/ta/hi) is a hint; auto-detect otherwise."""
    settings = get_settings()
    hint = _short_language(language)
    if settings.saarthi_mock:
        record_stage_latency("stt", 0.0, model="mock-stt-v1", provider="mock", outcome="ok")
        return Transcript(text="Open Settings", language=hint or "en")
    return await get_stt_chain().transcribe(audio, hint)
