"""Batch STT: Sarvam saaras primary, ElevenLabs Scribe fallback, circuit breaker, mock mode."""

from __future__ import annotations

import httpx
import pytest

from app.integrations.voice.stt import (
    ElevenStt,
    SarvamStt,
    SttChain,
    SttProviderError,
    SttUnavailableError,
    Transcript,
)

WAV = b"RIFF" + b"\x00" * 60


def _client(handler) -> httpx.AsyncClient:  # type: ignore[no-untyped-def]
    return httpx.AsyncClient(transport=httpx.MockTransport(handler))


async def test_sarvam_sends_model_mode_and_locale_and_maps_language() -> None:
    seen: list[httpx.Request] = []

    def handler(request: httpx.Request) -> httpx.Response:
        seen.append(request)
        return httpx.Response(
            200, json={"transcript": "  WhatsApp திற  ", "language_code": "ta-IN"}
        )

    stt = SarvamStt(
        _client(handler),
        api_key="sk",
        model="saaras:v4",
        mode="codemix",
        base_url="https://sarvam.test",
    )
    out = await stt.transcribe(WAV, "ta")

    assert out == Transcript(text="WhatsApp திற", language="ta")
    req = seen[0]
    assert req.url == "https://sarvam.test/speech-to-text"
    assert req.headers["api-subscription-key"] == "sk"
    body = req.content.decode("latin-1")
    for field, value in (("model", "saaras:v4"), ("mode", "codemix"), ("language_code", "ta-IN")):
        assert f'name="{field}"\r\n\r\n{value}' in body
    assert 'filename="speech.wav"' in body


async def test_sarvam_without_hint_asks_for_auto_detect() -> None:
    seen: list[httpx.Request] = []

    def handler(request: httpx.Request) -> httpx.Response:
        seen.append(request)
        return httpx.Response(200, json={"transcript": "hi", "language_code": "en-IN"})

    stt = SarvamStt(
        _client(handler), api_key="k", model="saaras:v4", mode="codemix", base_url="https://s"
    )
    await stt.transcribe(WAV, None)
    assert 'name="language_code"\r\n\r\nunknown' in seen[0].content.decode("latin-1")


async def test_eleven_sends_model_and_maps_three_letter_language() -> None:
    seen: list[httpx.Request] = []

    def handler(request: httpx.Request) -> httpx.Response:
        seen.append(request)
        return httpx.Response(200, json={"text": "नमस्ते", "language_code": "hin"})

    stt = ElevenStt(_client(handler), api_key="xi", model="scribe_v1", base_url="https://el.test")
    out = await stt.transcribe(WAV, "hi")

    assert out == Transcript(text="नमस्ते", language="hi")
    req = seen[0]
    assert req.url == "https://el.test/v1/speech-to-text"
    assert req.headers["xi-api-key"] == "xi"
    body = req.content.decode("utf-8", errors="replace")
    assert 'name="model_id"\r\n\r\nscribe_v1' in body
    assert 'name="language_code"\r\n\r\nhi' in body


async def test_provider_http_error_raises_with_status() -> None:
    stt = ElevenStt(
        _client(lambda r: httpx.Response(401, json={})),
        api_key="k",
        model="scribe_v1",
        base_url="https://e",
    )
    with pytest.raises(SttProviderError) as err:
        await stt.transcribe(WAV, "en")
    assert err.value.status == 401


class FakeStt:
    def __init__(self, name: str, *, fail: bool = False, text: str = "open settings") -> None:
        self.name = name
        self.fail = fail
        self.text = text
        self.calls = 0

    async def transcribe(self, wav: bytes, language: str | None) -> Transcript:
        self.calls += 1
        if self.fail:
            raise SttProviderError(self.name, 503, "down")
        return Transcript(text=self.text, language=language)


async def test_chain_uses_primary_when_healthy() -> None:
    primary, fallback = FakeStt("sarvam"), FakeStt("elevenlabs")
    out = await SttChain([primary, fallback]).transcribe(WAV, "en")
    assert out.text == "open settings"
    assert (primary.calls, fallback.calls) == (1, 0)


async def test_chain_falls_back_when_primary_fails() -> None:
    fallback = FakeStt("elevenlabs", text="from fallback")
    out = await SttChain([FakeStt("sarvam", fail=True), fallback]).transcribe(WAV, "en")
    assert out.text == "from fallback"


async def test_chain_all_failing_raises_unavailable() -> None:
    chain = SttChain([FakeStt("sarvam", fail=True), FakeStt("elevenlabs", fail=True)])
    with pytest.raises(SttUnavailableError):
        await chain.transcribe(WAV, "en")


async def test_chain_without_providers_raises_unavailable() -> None:
    with pytest.raises(SttUnavailableError):
        await SttChain([]).transcribe(WAV, "en")


async def test_breaker_skips_a_failing_primary_until_cooldown() -> None:
    now = [1000.0]
    primary, fallback = FakeStt("sarvam", fail=True), FakeStt("elevenlabs")
    chain = SttChain(
        [primary, fallback], breaker_failures=3, breaker_cooldown_s=60, clock=lambda: now[0]
    )

    for _ in range(3):
        await chain.transcribe(WAV, "en")
    assert primary.calls == 3

    await chain.transcribe(WAV, "en")  # breaker open: primary skipped
    assert primary.calls == 3

    now[0] += 61  # cooldown over: primary tried again
    primary.fail = False
    await chain.transcribe(WAV, "en")
    assert primary.calls == 4


async def test_breaker_never_skips_the_last_remaining_provider() -> None:
    now = [0.0]
    only = FakeStt("sarvam", fail=True)
    chain = SttChain([only], breaker_failures=1, breaker_cooldown_s=60, clock=lambda: now[0])
    for _ in range(2):
        with pytest.raises(SttUnavailableError):
            await chain.transcribe(WAV, "en")
    assert only.calls == 2


async def test_empty_transcript_is_a_valid_answer_not_a_failure() -> None:
    primary, fallback = FakeStt("sarvam", text=""), FakeStt("elevenlabs")
    out = await SttChain([primary, fallback]).transcribe(WAV, "en")
    assert out.text == ""
    assert fallback.calls == 0
