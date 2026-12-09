"""Phase 1b B2: the celebration lines are warmed at startup and match the phone's text."""

from __future__ import annotations

import re
from pathlib import Path

import pytest

from app.integrations.voice.service import _CELEBRATION, startup_lines

_KT = (
    Path(__file__).resolve().parents[3]
    / "mobile/android/app/src/main/kotlin/ai/saarthi/overlay/CelebrationText.kt"
)


def test_celebration_lines_are_warmed_for_each_language() -> None:
    for lang in ("en", "ta", "hi"):
        lines = startup_lines(lang)
        assert len(_CELEBRATION[lang]) == 6
        assert all(line in lines for line in _CELEBRATION[lang])


def test_celebration_lines_have_no_emoji() -> None:
    for lines in _CELEBRATION.values():
        for line in lines:
            assert all(ord(ch) < 0x10000 for ch in line), line


@pytest.mark.skipif(not _KT.exists(), reason="mobile sources not available (backend container)")
def test_celebration_lines_match_device() -> None:
    src = _KT.read_text(encoding="utf-8")
    for lang in ("en", "ta", "hi"):
        block = re.search(rf"private val {lang} = mapOf\((.*?)\n    \)\n", src, re.S)
        assert block, lang
        device_lines = re.findall(r'"([^"]+)"', block.group(1))
        assert device_lines == _CELEBRATION[lang], lang
