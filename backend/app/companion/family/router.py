"""Family Link endpoints that extend family.py: caregiver profile (more added per task)."""

from __future__ import annotations

from typing import Annotated, Literal

from fastapi import APIRouter, Depends, Header
from pydantic import BaseModel, Field, field_validator
from sqlalchemy.ext.asyncio import AsyncSession

from app.companion.family.brief import skill_list
from app.companion.family.core import (
    household_by_id,
    publish,
    record_server_event,
    require_valid_caregiver,
)
from app.companion.sensitive import contains_sensitive
from app.db.database import get_db

router = APIRouter(prefix="/family", tags=["family"])

Relation = Literal[
    "son", "daughter", "grandson", "granddaughter", "nephew", "niece", "sibling", "spouse", "other"
]
Lang = Literal["en", "ta", "hi"]


class ProfileIn(BaseModel):
    display_name: str = Field(min_length=1, max_length=40)
    relation: Relation
    language: Lang

    @field_validator("display_name")
    @classmethod
    def _name_is_a_name(cls, value: str) -> str:
        value = value.strip()
        if not value or contains_sensitive(value) or any(ch.isdigit() for ch in value):
            raise ValueError("display name must be a name")
        return value


class ProfileOut(BaseModel):
    display_name: str
    relation: str
    language: str


@router.post("/{family_id}/profile", response_model=ProfileOut)
async def set_caregiver_profile(
    family_id: str,
    body: ProfileIn,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> ProfileOut:
    row = require_valid_caregiver(await household_by_id(db, family_id), x_caregiver_token)
    first_time = row.caregiver_relation is None
    row.caregiver_name = body.display_name
    row.caregiver_relation = body.relation
    row.caregiver_lang = body.language
    public = None
    if first_time:
        row.connected_notice_pending = True
        public = await record_server_event(
            db,
            row,
            kind="pairing_connected",
            severity="info",
            summary_key="family.pairing.connected",
            params={"label": body.display_name},
        )
    await db.commit()
    publish(row.family_id, public)
    return ProfileOut(
        display_name=body.display_name, relation=body.relation, language=body.language
    )


@router.get("/{family_id}/skills")
async def list_skills(
    family_id: str,
    lang: Lang | None = None,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, list[dict[str, str]]]:
    """The verified starter-curriculum skills, titled in the caregiver's language."""
    row = require_valid_caregiver(await household_by_id(db, family_id), x_caregiver_token)
    return {"skills": skill_list(lang or row.caregiver_lang or "en")}
