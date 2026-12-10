"""B03: a long line is synthesised clause by clause, so first audio waits on the first clause."""

from __future__ import annotations

from pathlib import Path

import pytest

from app.integrations.voice.service import TtsMeta, TtsUnavailableError
from app.integrations.voice.text import CLAUSE_SPLIT_FROM, split_clauses
from tests.voice.test_tts_service import FakeProvider, _collect, _service

LONG_EN = (
    "Open Settings and scroll down to Display. Then tap Font size, "
    "and move the slider to the right until the letters look comfortable. Tell me when it is done."
)


def test_short_lines_stay_whole() -> None:
    assert split_clauses("Tap Settings.") == ["Tap Settings."]
    assert len("Tap Settings.") < CLAUSE_SPLIT_FROM


def test_long_english_line_splits_on_sentence_ends_and_keeps_every_word() -> None:
    parts = split_clauses(LONG_EN)
    assert len(parts) >= 2
    assert parts[0] == "Open Settings and scroll down to Display."
    assert " ".join(parts) == LONG_EN


def test_hindi_danda_and_tamil_full_stop_split() -> None:
    hi = (
        "सेटिंग्स खोलिए और नीचे डिस्प्ले तक जाइए। "
        "फिर फ़ॉन्ट साइज़ दबाइए और स्लाइडर को दाईं ओर ले जाइए। हो जाए तो बताइए।"
    )
    ta = (
        "செட்டிங்ஸ் திறந்து கீழே டிஸ்ப்ளே வரை செல்லுங்கள். "
        "பிறகு எழுத்து அளவை அழுத்தி ஸ்லைடரை வலது பக்கம் நகர்த்துங்கள். "
        "முடிந்ததும் சொல்லுங்கள்."
    )
    for line in (hi, ta):
        parts = split_clauses(line)
        assert len(parts) >= 2
        assert " ".join(parts) == line


def test_tiny_pieces_are_merged_into_their_neighbour() -> None:
    line = "Yes. Now open WhatsApp, tap the three dots at the top right, and choose Settings."
    parts = split_clauses(line)
    assert parts[0].startswith("Yes. Now open")


def test_numbers_and_abbreviations_do_not_split() -> None:
    line = "Your dose is 2.5 mg at 8.30 in the morning, so take it after breakfast with water."
    assert split_clauses(line) == [line]


async def test_service_asks_the_provider_once_per_clause_and_caches_the_whole_line(
    tmp_path: Path,
) -> None:
    provider = FakeProvider("sarvam")
    svc = _service(tmp_path, provider)
    meta = TtsMeta()
    audio = await _collect(svc.stream(LONG_EN, "en", meta=meta))
    clauses = split_clauses(LONG_EN)
    assert len(provider.calls) == len(clauses)
    assert audio == b"\x01\x02\x03\x04" * len(clauses)
    again = TtsMeta()
    assert await _collect(svc.stream(LONG_EN, "en", meta=again)) == audio
    assert again.cached is True
    assert len(provider.calls) == len(clauses)


async def test_a_failure_after_the_first_clause_ends_the_line_and_is_not_cached(
    tmp_path: Path,
) -> None:
    provider = FakeProvider("sarvam", fail_after_first=True)
    svc = _service(tmp_path, provider, FakeProvider("elevenlabs"))
    got: list[bytes] = []
    with pytest.raises(Exception):  # noqa: B017 - same contract as a whole-line failure
        async for chunk in svc.stream(LONG_EN, "en"):
            got.append(chunk)
    assert got == [b"\x01\x02"]
    assert not await svc.is_cached(LONG_EN, "en")


async def test_unconfigured_service_still_refuses(tmp_path: Path) -> None:
    svc = _service(tmp_path)
    with pytest.raises(TtsUnavailableError):
        await _collect(svc.stream(LONG_EN, "en"))
