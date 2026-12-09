"""TTS service: provider failover before first byte, caching, text prep, warm-up."""

from __future__ import annotations

from collections.abc import AsyncIterator
from pathlib import Path

import pytest

from app.integrations.voice.cache import TtsDiskCache
from app.integrations.voice.providers import NoCache, TtsProviderError
from app.integrations.voice.service import TtsMeta, TtsService, TtsUnavailableError, ack_text


class FakeProvider:
    def __init__(
        self,
        name: str,
        chunks: list[bytes] | None = None,
        *,
        fail_before: bool = False,
        fail_after_first: bool = False,
        uses_tone: bool = False,
    ) -> None:
        self.name = name
        self.chunks = chunks if chunks is not None else [b"\x01\x02", b"\x03\x04"]
        self.fail_before = fail_before
        self.fail_after_first = fail_after_first
        self.uses_tone = uses_tone
        self.calls: list[dict[str, object]] = []

    def settings_tag(self, locale: str, rate: float) -> str:
        return f"{self.name}-model|{rate}"

    async def stream(
        self, text: str, locale: str, rate: float, tone: str | None = None
    ) -> AsyncIterator[bytes]:
        self.calls.append({"text": text, "locale": locale, "rate": rate, "tone": tone})
        if self.fail_before:
            raise TtsProviderError(self.name, 503, "down")
        for i, chunk in enumerate(self.chunks):
            if self.fail_after_first and i == 1:
                raise TtsProviderError(self.name, None, "dropped")
            yield chunk


def _service(tmp_path: Path, *providers: FakeProvider) -> TtsService:
    return TtsService(
        list(providers),
        TtsDiskCache(tmp_path, max_bytes=1_000_000),
        cdn_base="http://test/v1/voice/tts",
        default_rate=0.85,
    )


async def _collect(gen: AsyncIterator[bytes]) -> bytes:
    return b"".join([c async for c in gen])


async def test_primary_audio_is_streamed_then_served_from_cache(tmp_path: Path) -> None:
    primary = FakeProvider("sarvam")
    svc = _service(tmp_path, primary, FakeProvider("elevenlabs"))

    meta1 = TtsMeta()
    assert await _collect(svc.stream("Tap Settings", "en", meta=meta1)) == b"\x01\x02\x03\x04"
    meta2 = TtsMeta()
    assert await _collect(svc.stream("Tap Settings", "en", meta=meta2)) == b"\x01\x02\x03\x04"

    assert len(primary.calls) == 1
    assert (meta1.provider, meta1.cached) == ("sarvam", False)
    assert (meta2.provider, meta2.cached) == ("sarvam", True)
    assert meta1.key == meta2.key == svc.key_for("Tap Settings", "en")


async def test_fallback_speaks_when_primary_fails_before_first_byte(tmp_path: Path) -> None:
    fallback = FakeProvider("elevenlabs", [b"\x07\x08"])
    svc = _service(tmp_path, FakeProvider("sarvam", fail_before=True), fallback)

    meta = TtsMeta()
    assert await _collect(svc.stream("Tap Settings", "en", meta=meta)) == b"\x07\x08"
    assert meta.provider == "elevenlabs"
    assert len(fallback.calls) == 1


async def test_failure_after_audio_started_is_not_hidden_and_not_cached(tmp_path: Path) -> None:
    primary = FakeProvider("sarvam", fail_after_first=True)
    fallback = FakeProvider("elevenlabs")
    svc = _service(tmp_path, primary, fallback)

    with pytest.raises(TtsProviderError):
        await _collect(svc.stream("Tap Settings", "en"))
    assert fallback.calls == []
    assert list(tmp_path.glob("*.pcm")) == []


async def test_all_providers_failing_raises_unavailable(tmp_path: Path) -> None:
    svc = _service(
        tmp_path,
        FakeProvider("sarvam", fail_before=True),
        FakeProvider("elevenlabs", fail_before=True),
    )
    with pytest.raises(TtsUnavailableError):
        await _collect(svc.stream("Tap Settings", "en"))


async def test_no_providers_configured_raises_unavailable(tmp_path: Path) -> None:
    svc = _service(tmp_path)
    assert svc.configured is False
    with pytest.raises(TtsUnavailableError):
        await _collect(svc.stream("Tap Settings", "en"))


async def test_stand_in_audio_is_played_but_not_cached(tmp_path: Path) -> None:
    primary = FakeProvider("elevenlabs", [NoCache(b"\x01\x02")])
    svc = _service(tmp_path, primary)
    await _collect(svc.stream("Tap", "en"))
    await _collect(svc.stream("Tap", "en"))
    assert len(primary.calls) == 2


async def test_text_is_normalized_and_language_reconciled_before_synthesis(tmp_path: Path) -> None:
    primary = FakeProvider("sarvam")
    svc = _service(tmp_path, primary)
    await _collect(svc.stream("உங்கள் OTP 482913", "en", rate=0.9))
    call = primary.calls[0]
    assert call["locale"] == "ta-IN"
    assert call["text"] == "உங்கள் OTP நான்கு எட்டு இரண்டு ஒன்பது ஒன்று மூன்று"
    assert call["rate"] == 0.9


async def test_tone_is_passed_only_to_providers_that_use_it(tmp_path: Path) -> None:
    toned = FakeProvider("elevenlabs", uses_tone=True)
    svc = _service(tmp_path, toned)
    await _collect(svc.stream("This is a scam", "en"))
    assert toned.calls[0]["tone"] == "[serious, firm but kind]"

    plain = FakeProvider("sarvam")
    svc2 = _service(tmp_path / "b", plain)
    await _collect(svc2.stream("This is a scam", "en"))
    assert plain.calls[0]["tone"] is None


def test_key_changes_with_rate_and_language(tmp_path: Path) -> None:
    svc = _service(tmp_path, FakeProvider("sarvam"))
    base = svc.key_for("Tap", "en")
    assert svc.key_for("Tap", "en", rate=0.7) != base
    assert (
        svc.key_for("Tap", "hi") == base
    )  # Latin text is spoken in English whatever the app language
    assert svc.key_for("टैप", "hi") != svc.key_for("टैप", "en", rate=0.7)
    assert svc.audio_url(base) == f"http://test/v1/voice/tts/{base}.pcm"


async def test_synthesize_returns_whole_clip_with_url(tmp_path: Path) -> None:
    svc = _service(tmp_path, FakeProvider("sarvam"))
    clip = await svc.synthesize("Tap", "en")
    assert clip.pcm == b"\x01\x02\x03\x04"
    assert clip.cached is False
    assert clip.provider == "sarvam"
    assert clip.speech_rate == 0.85
    assert (await svc.synthesize("Tap", "en")).cached is True


async def test_schedule_warm_synthesizes_each_text_once(tmp_path: Path) -> None:
    primary = FakeProvider("sarvam")
    svc = _service(tmp_path, primary)
    task = svc.schedule_warm(["Step one", "Step two", "Step one"], "en")
    assert task is not None
    await task
    assert [c["text"] for c in primary.calls] == ["Step one", "Step two"]


async def test_schedule_warm_survives_provider_errors(tmp_path: Path) -> None:
    svc = _service(tmp_path, FakeProvider("sarvam", fail_before=True))
    task = svc.schedule_warm(["Step one"], "en")
    assert task is not None
    await task  # must not raise


def test_schedule_warm_is_a_no_op_without_providers(tmp_path: Path) -> None:
    assert _service(tmp_path).schedule_warm(["x"], "en") is None


@pytest.mark.parametrize("lang", ["en", "ta", "hi"])
def test_ack_text_exists_for_each_language(lang: str) -> None:
    assert ack_text(lang)


async def test_startup_warm_caches_ack_and_filler_lines_per_language(tmp_path: Path) -> None:
    from app.integrations.voice.service import startup_lines, warm_startup_lines

    provider = FakeProvider("sarvam")
    svc = _service(tmp_path, provider)

    tasks = warm_startup_lines(svc)
    for task in tasks:
        await task

    assert len(tasks) == 3
    spoken = {c["text"] for c in provider.calls}
    assert "One moment, let me check…" in spoken or "One moment, let me check..." in spoken
    assert any("நிமிடம்" in t for t in spoken)
    assert all(len(startup_lines(lang)) >= 3 for lang in ("en", "ta", "hi"))
    assert await svc.cached_clip(svc.key_for(startup_lines("hi")[0], "hi")) is not None


def test_startup_warm_is_a_no_op_without_providers(tmp_path: Path) -> None:
    from app.integrations.voice.service import warm_startup_lines

    assert warm_startup_lines(_service(tmp_path)) == []
