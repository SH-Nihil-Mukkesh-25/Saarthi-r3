# Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
"""Rule runtime for a lesson pack: which skill does her request want, or does a never-rule refuse?

Maga's runtime ranked with rules before any LLM call; this keeps only the rules. Never-rules are
checked first, so a request to pay or press Book is refused even when it names a skill.
"""

from __future__ import annotations

import re
from dataclasses import dataclass
from typing import Literal

from app.companion.experts.catalog import Card, Lang, Skill

Kind = Literal["lesson", "tips", "refuse", "none"]
_LATIN = re.compile(r"^[a-z0-9 '\-]+$")


@dataclass(frozen=True)
class Answer:
    kind: Kind
    skill: str | None = None
    recipe: str | None = None
    say: tuple[str, ...] = ()


def _has(text: str, word: str) -> bool:
    word = word.lower()
    if _LATIN.match(word):
        return re.search(rf"(?<![a-z0-9]){re.escape(word)}(?![a-z0-9])", text) is not None
    return word in text


def _score(text: str, words: list[str]) -> int:
    """Each matched word counts its own length in words, so a phrase beats a single word."""
    return sum(len(w.split()) for w in words if _has(text, w))


def _best_skill(text: str, card: Card) -> Skill | None:
    best: Skill | None = None
    best_score = 0
    for skill in card.skills:
        score = _score(text, skill.words)
        if score > best_score:
            best, best_score = skill, score
    return best


def answer(card: Card, request: str, lang: Lang) -> Answer:
    text = " ".join(request.lower().split())
    if any(_score(text, rule.words) for rule in card.never):
        return Answer("refuse", say=(getattr(card.refuse, lang),))
    skill = _best_skill(text, card)
    if skill is None:
        return Answer("none")
    if skill.recipe is not None:
        return Answer("lesson", skill=skill.id, recipe=skill.recipe)
    assert skill.tips is not None
    return Answer("tips", skill=skill.id, say=tuple(getattr(skill.tips, lang)))
