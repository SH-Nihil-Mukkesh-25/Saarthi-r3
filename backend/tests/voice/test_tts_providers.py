"""Sarvam and ElevenLabs TTS clients: request shape, PCM alignment, errors, v3 fallback."""

from __future__ import annotations

import asyncio
import json
from collections.abc import AsyncIterator

import httpx
import pytest

from app.integrations.voice.providers import ElevenTts, NoCache, SarvamTts, TtsProviderError

SPEAKERS = {
    "en-IN": "shalini_en_companion",
    "ta-IN": "vijay_ta_narration",
    "hi-IN": "roopa_hi_companion",
}
VOICES = {"en-IN": "voice_en", "ta-IN": "voice_ta", "hi-IN": "voice_hi"}


def _client(handler) -> httpx.AsyncClient:  # type: ignore[no-untyped-def]
    return httpx.AsyncClient(transport=httpx.MockTransport(handler))


async def _collect(gen: AsyncIterator[bytes]) -> list[bytes]:
    return [chunk async for chunk in gen]


async def test_sarvam_streams_linear16_with_language_speaker_and_pace() -> None:
    seen: list[httpx.Request] = []

    def handler(request: httpx.Request) -> httpx.Response:
        seen.append(request)
        return httpx.Response(200, content=b"\x01\x02\x03")

    tts = SarvamTts(
        _client(handler),
        api_key="sk_test",
        model="bulbul:v4-flash",
        speakers=SPEAKERS,
        base_url="https://sarvam.test",
    )
    out = await _collect(tts.stream("வணக்கம்", "ta-IN", 0.85))

    assert b"".join(out) == b"\x01\x02"  # odd trailing byte held back: samples stay aligned
    req = seen[0]
    assert req.url == "https://sarvam.test/text-to-speech/stream"
    assert req.headers["api-subscription-key"] == "sk_test"
    body = json.loads(req.content)
    assert body == {
        "text": "வணக்கம்",
        "target_language_code": "ta-IN",
        "model": "bulbul:v4-flash",
        "speaker": "vijay_ta_narration",
        "pace": 0.85,
        "speech_sample_rate": 16000,
        "output_audio_codec": "linear16",
    }


def test_sarvam_settings_tag_covers_model_speaker_and_pace() -> None:
    tts = SarvamTts(
        httpx.AsyncClient(),
        api_key="k",
        model="bulbul:v4-flash",
        speakers=SPEAKERS,
        base_url="https://sarvam.test",
    )
    assert tts.settings_tag("hi-IN", 0.9) == "bulbul:v4-flash|roopa_hi_companion|0.9"


async def test_sarvam_uses_per_locale_model_override() -> None:
    seen: list[httpx.Request] = []

    def handler(request: httpx.Request) -> httpx.Response:
        seen.append(request)
        return httpx.Response(200, content=b"\x01\x02")

    tts = SarvamTts(
        _client(handler),
        api_key="k",
        model="bulbul:v4-flash",
        models={"ta-IN": "bulbul:v3", "hi-IN": ""},
        speakers={**SPEAKERS, "ta-IN": "kavitha"},
        base_url="https://sarvam.test",
    )
    await _collect(tts.stream("வணக்கம்", "ta-IN", 0.85))
    await _collect(tts.stream("नमस्ते", "hi-IN", 0.85))

    ta, hi = (json.loads(r.content) for r in seen)
    assert (ta["model"], ta["speaker"]) == ("bulbul:v3", "kavitha")
    assert (hi["model"], hi["speaker"]) == ("bulbul:v4-flash", "roopa_hi_companion")
    assert tts.settings_tag("ta-IN", 0.85) == "bulbul:v3|kavitha|0.85"


def test_sarvam_locale_without_speaker_uses_english_voice_and_model() -> None:
    tts = SarvamTts(
        httpx.AsyncClient(),
        api_key="k",
        model="bulbul:v4-flash",
        models={"en-IN": "bulbul:v3", "ta-IN": "bulbul:v3"},
        speakers={"en-IN": "roopa", "ta-IN": ""},
        base_url="https://sarvam.test",
    )
    assert tts.settings_tag("ta-IN", 1.0) == "bulbul:v3|roopa|1.0"
    assert tts.settings_tag("bn-IN", 1.0) == "bulbul:v3|roopa|1.0"


async def test_sarvam_http_error_raises_provider_error() -> None:
    tts = SarvamTts(
        _client(lambda r: httpx.Response(429, json={"error": "rate"})),
        api_key="k",
        model="bulbul:v4-flash",
        speakers=SPEAKERS,
        base_url="https://sarvam.test",
    )
    with pytest.raises(TtsProviderError) as err:
        await _collect(tts.stream("hi", "en-IN", 0.85))
    assert err.value.status == 429


async def test_eleven_flash_sends_language_code_and_clamped_speed() -> None:
    seen: list[httpx.Request] = []

    def handler(request: httpx.Request) -> httpx.Response:
        seen.append(request)
        return httpx.Response(200, content=b"\x00\x01\x02\x03")

    tts = ElevenTts(
        _client(handler),
        api_key="xi_test",
        model="eleven_flash_v2_5",
        fallback_model="eleven_flash_v2_5",
        voices=VOICES,
        base_url="https://el.test",
    )
    out = await _collect(tts.stream("नमस्ते", "hi-IN", 0.5))

    assert b"".join(out) == b"\x00\x01\x02\x03"
    req = seen[0]
    assert req.url.path == "/v1/text-to-speech/voice_hi/stream"
    assert req.url.params["output_format"] == "pcm_16000"
    assert req.headers["xi-api-key"] == "xi_test"
    body = json.loads(req.content)
    assert body["model_id"] == "eleven_flash_v2_5"
    assert body["language_code"] == "hi"
    assert body["voice_settings"]["speed"] == 0.7  # 0.5 clamped to ElevenLabs' minimum
    assert tts.uses_tone is False


async def test_eleven_v3_prefixes_tone_and_omits_speed() -> None:
    seen: list[httpx.Request] = []

    def handler(request: httpx.Request) -> httpx.Response:
        seen.append(request)
        return httpx.Response(200, content=b"\x00\x01")

    tts = ElevenTts(
        _client(handler),
        api_key="k",
        model="eleven_v3",
        fallback_model="eleven_flash_v2_5",
        voices=VOICES,
        base_url="https://el.test",
    )
    await _collect(
        tts.stream("Do not share your OTP", "en-IN", 0.85, tone="[serious, firm but kind]")
    )

    body = json.loads(seen[0].content)
    assert tts.uses_tone is True
    assert body["model_id"] == "eleven_v3"
    assert body["text"] == "[serious, firm but kind] Do not share your OTP"
    assert "language_code" not in body
    assert "speed" not in body["voice_settings"]


async def test_eleven_v3_slow_first_byte_falls_back_to_flash_uncached() -> None:
    async def slow() -> AsyncIterator[bytes]:
        await asyncio.sleep(0.5)
        yield b"\x09\x09"

    def handler(request: httpx.Request) -> httpx.Response:
        if json.loads(request.content)["model_id"] == "eleven_v3":
            return httpx.Response(200, content=slow())
        return httpx.Response(200, content=b"\x05\x06")

    tts = ElevenTts(
        _client(handler),
        api_key="k",
        model="eleven_v3",
        fallback_model="eleven_flash_v2_5",
        voices=VOICES,
        base_url="https://el.test",
        first_byte_s=0.05,
    )
    out = await _collect(tts.stream("Tap here", "en-IN", 0.85))

    assert b"".join(out) == b"\x05\x06"
    assert all(isinstance(chunk, NoCache) for chunk in out)


async def test_eleven_auth_error_raises_provider_error() -> None:
    tts = ElevenTts(
        _client(lambda r: httpx.Response(401, json={"detail": "bad key"})),
        api_key="k",
        model="eleven_flash_v2_5",
        fallback_model="eleven_flash_v2_5",
        voices=VOICES,
        base_url="https://el.test",
    )
    with pytest.raises(TtsProviderError) as err:
        await _collect(tts.stream("hi", "en-IN", 0.85))
    assert err.value.status == 401
