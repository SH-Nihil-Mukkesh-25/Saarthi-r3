# Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
"""Expert cards: the YAML schema, loading, and the tier gate.

Maga loaded every card in server/experts/cards. Here a card is a lesson pack: skills are KB
recipes (guided lessons) or short spoken tips, never-rules refuse, and eval cases ship with it.
Tier C cards (acting for her, health answers) load only with SAARTHI_MAGA_MODE=1.
"""

from __future__ import annotations

import json
from functools import cache
from pathlib import Path
from typing import Literal

import yaml
from pydantic import BaseModel, ConfigDict, Field, model_validator

from app.core.config import get_settings

CARDS_DIR = Path(__file__).resolve().parent / "cards"
SEED = Path(__file__).resolve().parents[2] / "recipes" / "seed" / "saarthi_kb_seed_v1.json"
NAME_PATTERN = r"^[a-z][a-z0-9_]{1,30}$"
Lang = Literal["en", "ta", "hi"]


class Texts(BaseModel):
    model_config = ConfigDict(extra="forbid")
    en: str = Field(min_length=1, max_length=300)
    ta: str = Field(min_length=1, max_length=300)
    hi: str = Field(min_length=1, max_length=300)


class TipLines(BaseModel):
    model_config = ConfigDict(extra="forbid")
    en: list[str] = Field(min_length=1, max_length=6)
    ta: list[str] = Field(min_length=1, max_length=6)
    hi: list[str] = Field(min_length=1, max_length=6)


class Skill(BaseModel):
    model_config = ConfigDict(extra="forbid")
    id: str = Field(pattern=NAME_PATTERN)
    title: Texts
    words: list[str] = Field(min_length=1, max_length=60)
    recipe: str | None = Field(default=None, max_length=60)
    tips: TipLines | None = None

    @model_validator(mode="after")
    def _one_kind(self) -> Skill:
        if (self.recipe is None) == (self.tips is None):
            raise ValueError("a skill is either a recipe lesson or tips, not both")
        return self


class Never(BaseModel):
    model_config = ConfigDict(extra="forbid")
    rule: str = Field(min_length=1, max_length=200)
    words: list[str] = Field(min_length=1, max_length=40)


class EvalCase(BaseModel):
    model_config = ConfigDict(extra="forbid")
    ask: str = Field(min_length=1, max_length=200)
    lang: Lang
    expect: Literal["lesson", "tips", "refuse", "none"]
    skill: str | None = None


class Card(BaseModel):
    model_config = ConfigDict(extra="forbid")
    name: str = Field(pattern=NAME_PATTERN)
    tier: Literal["A", "C"]
    kind: Literal["lesson_pack"]
    title: Texts
    goal: str = Field(min_length=1, max_length=600)
    persona: str = Field(min_length=1, max_length=300)
    skills: list[Skill] = Field(min_length=1, max_length=12)
    never: list[Never] = Field(default_factory=list, max_length=12)
    refuse: Texts
    eval: list[EvalCase] = Field(default_factory=list, max_length=60)


def maga_mode() -> bool:
    return bool(get_settings().saarthi_maga_mode)


def load_cards(folder: Path | None = None) -> dict[str, Card]:
    """Every card in the folder that this build may serve, by name."""
    cards = _read_all(folder or CARDS_DIR)
    if maga_mode():
        return cards
    return {name: card for name, card in cards.items() if card.tier == "A"}


@cache
def _read_all(folder: Path) -> dict[str, Card]:
    """Parsed once per folder per process; a bad card fails here, at first use."""
    out: dict[str, Card] = {}
    for path in sorted(folder.glob("*.yaml")):
        card = Card.model_validate(yaml.safe_load(path.read_text(encoding="utf-8")))
        out[card.name] = card
    return out


@cache
def recipe_ids() -> frozenset[str]:
    """Task ids in the KB seed: the lessons a skill or a draft may point at."""
    raw = json.loads(SEED.read_text(encoding="utf-8"))
    return frozenset(task["id"] for task in raw["tasks"])


@cache
def lesson_ids() -> frozenset[str]:
    """What the Expert Maker may name: KB recipes plus the starter-curriculum lessons."""
    from app.recipes.starter_curriculum import STARTER_CURRICULUM

    return recipe_ids() | {item["id"] for item in STARTER_CURRICULUM}
