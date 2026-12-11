# Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
"""Lesson-pack routes. Family: list, detail, turn on/off per household, use counts, Expert Maker
draft (never stored: a person publishes a card by adding it to the repo). Phone: the packs that
are on, and a use count. Packs are OFF until the family turns one on.
"""

from __future__ import annotations

from typing import Annotated, Any

import yaml
from fastapi import APIRouter, Depends, Header, HTTPException, Path, status
from pydantic import BaseModel, Field, field_validator
from sqlalchemy.ext.asyncio import AsyncSession

from app.companion.experts.catalog import NAME_PATTERN, Card, lesson_ids, load_cards
from app.companion.family.core import household_by_id, household_by_install, require_member
from app.companion.sensitive import contains_sensitive
from app.core.auth import get_current_install_id
from app.db.database import get_db
from app.db.models import FamilyHouseholdRow

router = APIRouter(prefix="/family", tags=["experts"])
ATTRIBUTION = (
    "# Adapted from Maga (github.com/SiddarthAA/maga), MIT License, "
    "(c) 2026 Siddartha Aralakuppe Yogesha."
)
MAX_USES = 100_000
PackName = Annotated[str, Path(pattern=NAME_PATTERN)]
CaregiverToken = Annotated[str | None, Header()]


def _settings(row: FamilyHouseholdRow) -> dict[str, dict[str, Any]]:
    return dict(row.expert_settings or {})


def _card(name: str) -> Card:
    card = load_cards().get(name)
    if card is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="No such lesson pack")
    return card


def _public(card: Card) -> dict[str, Any]:
    return card.model_dump(exclude={"eval", "tier", "kind"})


async def _family_row(db: AsyncSession, family_id: str, token: str | None) -> FamilyHouseholdRow:
    return require_member(await household_by_id(db, family_id), token)[0]


async def _phone_row(db: AsyncSession, install_id: str) -> FamilyHouseholdRow:
    row = await household_by_install(db, install_id)
    if row is None or not row.consent_family_status:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Not paired")
    return row


# Phone routes first: "/phone/experts" would otherwise match "/{family_id}/experts".
@router.get("/phone/experts")
async def phone_packs(
    install_id: Annotated[str, Depends(get_current_install_id)],
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, list[dict[str, Any]]]:
    prefs = _settings(await _phone_row(db, install_id))
    cards = load_cards().values()
    return {"experts": [_public(c) for c in cards if prefs.get(c.name, {}).get("on")]}


@router.post("/phone/experts/{name}/used")
async def phone_used(
    name: PackName,
    install_id: Annotated[str, Depends(get_current_install_id)],
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, int]:
    row = await _phone_row(db, install_id)
    _card(name)
    await db.refresh(row, with_for_update=True)  # a toggle at the same time must not be lost
    prefs = _settings(row)
    entry = prefs.get(name, {})
    if not entry.get("on"):
        raise HTTPException(status_code=status.HTTP_409_CONFLICT, detail="Lesson pack is off")
    prefs[name] = {**entry, "uses": min(int(entry.get("uses", 0)) + 1, MAX_USES)}
    row.expert_settings = prefs
    await db.commit()
    return {"uses": prefs[name]["uses"]}


@router.get("/{family_id}/experts")
async def list_packs(
    family_id: str,
    x_caregiver_token: CaregiverToken = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, list[dict[str, Any]]]:
    prefs = _settings(await _family_row(db, family_id, x_caregiver_token))
    return {
        "experts": [
            {
                "name": card.name,
                "title": card.title.model_dump(),
                "goal": card.goal,
                "enabled": bool(prefs.get(card.name, {}).get("on")),
                "uses": int(prefs.get(card.name, {}).get("uses", 0)),
            }
            for card in load_cards().values()
        ]
    }


@router.get("/{family_id}/experts/{name}")
async def pack_detail(
    family_id: str,
    name: PackName,
    x_caregiver_token: CaregiverToken = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, Any]:
    prefs = _settings(await _family_row(db, family_id, x_caregiver_token))
    return {**_public(_card(name)), "enabled": bool(prefs.get(name, {}).get("on"))}


class Toggle(BaseModel):
    enabled: bool


@router.put("/{family_id}/experts/{name}")
async def set_pack(
    family_id: str,
    name: PackName,
    body: Toggle,
    x_caregiver_token: CaregiverToken = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, Any]:
    row = await _family_row(db, family_id, x_caregiver_token)
    _card(name)
    await db.refresh(row, with_for_update=True)  # a use count at the same time must not be lost
    prefs = _settings(row)
    prefs[name] = {**prefs.get(name, {}), "on": body.enabled}
    row.expert_settings = prefs  # a new dict, so the JSON column is marked dirty
    await db.commit()
    return {"name": name, "enabled": body.enabled}


@router.get("/{family_id}/experts/{name}/uses")
async def pack_uses(
    family_id: str,
    name: PackName,
    x_caregiver_token: CaregiverToken = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, Any]:
    prefs = _settings(await _family_row(db, family_id, x_caregiver_token))
    _card(name)
    return {"name": name, "uses": int(prefs.get(name, {}).get("uses", 0))}


def _plain(value: str) -> str:
    value = " ".join(value.split())
    if not value or contains_sensitive(value) or any(ch in value for ch in "<>{}"):
        raise ValueError("plain words only, without numbers like OTPs or markup")
    return value


class DraftIn(BaseModel):
    title: str = Field(min_length=1, max_length=60)
    goal: str = Field(min_length=1, max_length=300)
    skills: list[str] = Field(min_length=1, max_length=8)
    never: list[str] = Field(default_factory=list, max_length=8)

    @field_validator("title", "goal")
    @classmethod
    def _text(cls, value: str) -> str:
        return _plain(value)

    @field_validator("never")
    @classmethod
    def _rules(cls, value: list[str]) -> list[str]:
        return [_plain(v)[:160] for v in value]

    @field_validator("skills")
    @classmethod
    def _skills(cls, value: list[str]) -> list[str]:
        known = lesson_ids()
        if any(v not in known for v in value):
            raise ValueError("every skill must be an existing lesson")
        return list(dict.fromkeys(value))


def _draft(body: DraftIn) -> dict[str, Any]:
    return {
        "name": "draft",
        "tier": "A",
        "kind": "lesson_pack",
        "title": {"en": body.title, "ta": "NEEDS TRANSLATION", "hi": "NEEDS TRANSLATION"},
        "goal": body.goal,
        "skills": [{"id": f"s{i + 1}", "recipe": r} for i, r in enumerate(body.skills)],
        "never": [{"rule": rule, "words": []} for rule in body.never],
        "eval": [],
    }


@router.post("/{family_id}/experts/draft")
async def draft_pack(
    family_id: str,
    body: DraftIn,
    x_caregiver_token: CaregiverToken = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, Any]:
    await _family_row(db, family_id, x_caregiver_token)
    card = _draft(body)
    text = yaml.safe_dump(card, allow_unicode=True, sort_keys=False)
    return {
        "draft": card,
        "yaml": f"{ATTRIBUTION}\n# DRAFT: a person reviews and publishes.\n{text}",
        "published": False,
    }
