"""A09: the elder picks a daughter or son voice; Hindi self-references agree with it."""

from __future__ import annotations

from pathlib import Path

from app.integrations.voice.cache import TtsDiskCache
from app.integrations.voice.persona import DEFAULT_VOICE, match_self_gender_hi, voice_or_default
from app.integrations.voice.service import TtsMeta, TtsService
from tests.voice.test_tts_service import FakeProvider, _collect


def _service(tmp_path: Path, daughter: FakeProvider, son: FakeProvider) -> TtsService:
    return TtsService(
        [daughter],
        TtsDiskCache(tmp_path, max_bytes=1_000_000),
        cdn_base="http://test/v1/voice/tts",
        default_rate=0.85,
        voices={"son": [son]},
    )


def test_default_voice_is_the_daughter_voice_shipped_today() -> None:
    assert DEFAULT_VOICE == "daughter"
    assert voice_or_default(None) == "daughter"
    assert voice_or_default("son") == "son"
    assert voice_or_default("uncle") == "daughter"


def test_son_voice_speaks_saarthi_in_masculine_first_person() -> None:
    assert match_self_gender_hi("मैं बता रही हूँ।", "son") == "मैं बता रहा हूँ।"
    assert match_self_gender_hi("मैं मदद कर सकती हूं", "son") == "मैं मदद कर सकता हूं"
    assert match_self_gender_hi("मैं फिर बताऊँगी।", "son") == "मैं फिर बताऊँगा।"
    assert match_self_gender_hi("मैं समझ गई हूँ", "son") == "मैं समझ गया हूँ"


def test_daughter_voice_speaks_saarthi_in_feminine_first_person() -> None:
    assert match_self_gender_hi("मैं बता रहा हूँ।", "daughter") == "मैं बता रही हूँ।"
    assert match_self_gender_hi("मैं फिर बताऊंगा", "daughter") == "मैं फिर बताऊंगी"


def test_forms_about_the_elder_are_left_alone() -> None:
    line = "आप दवा ले सकती हैं। आप बहुत अच्छा कर रही हैं।"
    assert match_self_gender_hi(line, "son") == line
    assert match_self_gender_hi(line, "daughter") == line


async def test_son_voice_uses_the_son_provider_and_its_own_cache(tmp_path: Path) -> None:
    daughter, son = FakeProvider("sarvam", [b"\x01\x01"]), FakeProvider("sarvam-son", [b"\x02\x02"])
    svc = _service(tmp_path, daughter, son)
    assert await _collect(svc.stream("Tap Settings", "en")) == b"\x01\x01"
    meta = TtsMeta()
    assert await _collect(svc.stream("Tap Settings", "en", meta=meta, voice="son")) == b"\x02\x02"
    assert meta.provider == "sarvam-son"
    assert svc.key_for("Tap Settings", "en") != svc.key_for("Tap Settings", "en", voice="son")
    assert await svc.is_cached("Tap Settings", "en", voice="son")


async def test_son_voice_sends_masculine_hindi_to_the_provider(tmp_path: Path) -> None:
    daughter, son = FakeProvider("sarvam"), FakeProvider("sarvam-son")
    svc = _service(tmp_path, daughter, son)
    await _collect(svc.stream("मैं बता रही हूँ", "hi", voice="son"))
    assert son.calls[0]["text"] == "मैं बता रहा हूँ"


async def test_unknown_voice_or_unconfigured_son_falls_back_to_daughter(tmp_path: Path) -> None:
    daughter = FakeProvider("sarvam")
    svc = TtsService(
        [daughter],
        TtsDiskCache(tmp_path, max_bytes=1_000_000),
        cdn_base="http://test/v1/voice/tts",
        default_rate=0.85,
    )
    assert await _collect(svc.stream("Tap Settings", "en", voice="son")) == b"\x01\x02\x03\x04"
    assert len(daughter.calls) == 1
