"""A02: answer in the language she spoke this turn.

The transcript's script decides: Tamil letters give `ta`, Devanagari gives `hi`.
Latin text decides nothing (Tanglish, Hinglish, English and "ok" all look alike), so
her saved language stays. Her saved setting is never changed: the result is a copy
used for this turn only.
"""

from __future__ import annotations

from typing import Literal

from app.agent.schemas import Preferences

SpokenLanguage = Literal["ta", "hi"]

_TAMIL = (0x0B80, 0x0BFF)
_DEVANAGARI = (0x0900, 0x097F)
# One stray letter (a mis-heard syllable) must not flip the reply language.
MIN_LETTERS = 2

_CAPTION_SCRIPT = {"ta": "tamil", "hi": "devanagari"}


def _count(text: str, block: tuple[int, int]) -> int:
    lo, hi = block
    return sum(1 for ch in text if lo <= ord(ch) <= hi)


def spoken_script_language(text: str) -> SpokenLanguage | None:
    """`ta` or `hi` when the transcript is written in only that script; None otherwise."""
    tamil = _count(text, _TAMIL)
    hindi = _count(text, _DEVANAGARI)
    if tamil >= MIN_LETTERS and hindi == 0:
        return "ta"
    if hindi >= MIN_LETTERS and tamil == 0:
        return "hi"
    return None


def prefs_for_turn(saved: Preferences, text: str) -> Preferences:
    """Her preferences for this turn: the spoken language when the script is clear."""
    spoken = spoken_script_language(text)
    if spoken is None or saved.language == spoken:
        return saved
    if spoken == "ta" and saved.language == "ta_mixed":
        return saved
    return saved.model_copy(
        update={"language": spoken, "caption_script": _CAPTION_SCRIPT[spoken]}
    )
