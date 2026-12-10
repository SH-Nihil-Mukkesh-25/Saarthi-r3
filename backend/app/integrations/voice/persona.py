"""A09: Saarthi's voice is the elder's choice of a daughter or a son.

Hindi verbs agree with the speaker, so a line Saarthi says about itself must match the voice that
speaks it ("मैं बता रही हूँ" in the daughter voice, "मैं बता रहा हूँ" in the son voice). Only
first-person forms change: they end in "हूँ" (I am) or are first-person future ("-ऊँगी"). Forms
about the elder ("आप ले सकती हैं") end in "हैं" and are left alone. Tamil and English verbs do not
mark the speaker's gender, so they need nothing.

Ported in spirit from Maga's `fix_self_gender` (server/experts/runtime.py), reduced to the
unambiguous first-person endings.
"""

from __future__ import annotations

import re
from typing import Literal

Voice = Literal["daughter", "son"]
VOICES: tuple[Voice, ...] = ("daughter", "son")
# The voices shipped before A09 are female, so nothing changes for anyone who never picks.
DEFAULT_VOICE: Voice = "daughter"

_AM = r"(\s+)(हूँ|हूं)"
_TO_SON = [
    (re.compile(r"रही" + _AM), r"रहा\1\2"),
    (re.compile(r"गई" + _AM), r"गया\1\2"),
    (re.compile(r"ती" + _AM), r"ता\1\2"),
    (re.compile(r"([ूऊ][ँं])गी"), r"\1गा"),
]
_TO_DAUGHTER = [
    (re.compile(r"रहा" + _AM), r"रही\1\2"),
    (re.compile(r"गया" + _AM), r"गई\1\2"),
    (re.compile(r"ता" + _AM), r"ती\1\2"),
    (re.compile(r"([ूऊ][ँं])गा"), r"\1गी"),
]


def voice_or_default(value: str | None) -> Voice:
    """A known voice name, else the default (old phones send nothing)."""
    return "son" if value == "son" else DEFAULT_VOICE


def match_self_gender_hi(text: str, voice: Voice) -> str:
    """Saarthi's own first-person Hindi forms in the gender of [voice]."""
    rules = _TO_SON if voice == "son" else _TO_DAUGHTER
    for pattern, repl in rules:
        text = pattern.sub(repl, text)
    return text
