"""Maga port E04/B23: the family adds or edits a medicine reminder for the parent.

The server is a relay only: the reminder waits on the household until the phone's next
poke/poll, which hands it over once and clears it. The phone saves it as a FAMILY reminder,
which rings only while medicine_from_family is ON there. No event or log line carries the label.
"""

from __future__ import annotations

import re
import secrets
from typing import Annotated, Any, Literal

from fastapi import APIRouter, Depends, Header, HTTPException, status
from pydantic import BaseModel, Field, field_validator
from sqlalchemy.ext.asyncio import AsyncSession

from app.companion.family.core import household_by_id, require_valid_caregiver
from app.companion.sensitive import contains_sensitive
from app.db.database import get_db
from app.db.models import FamilyHouseholdRow

router = APIRouter(prefix="/family", tags=["family"])

MAX_PENDING = 10
_HHMM = re.compile(r"^([01]\d|2[0-3]):[0-5]\d$")
Purpose = Literal["bp", "sugar", "thyroid", "heart", "pain", "other"]


class MedicineIn(BaseModel):
    id: str | None = Field(default=None, pattern=r"^fam_[a-z0-9]{4,24}$")
    label: str = Field(min_length=1, max_length=40)
    times: list[str] = Field(min_length=1, max_length=6)
    days: list[int] | None = Field(default=None, min_length=1, max_length=7)
    purpose: Purpose | None = None

    @field_validator("label")
    @classmethod
    def _label(cls, value: str) -> str:
        value = value.strip()
        if not value or contains_sensitive(value):
            raise ValueError("label must be a medicine name, without numbers like OTPs")
        return value

    @field_validator("times")
    @classmethod
    def _times(cls, value: list[str]) -> list[str]:
        if any(not _HHMM.match(t) for t in value):
            raise ValueError("times must be HH:MM")
        return sorted(set(value))

    @field_validator("days")
    @classmethod
    def _days(cls, value: list[int] | None) -> list[int] | None:
        if value is not None and any(d < 1 or d > 7 for d in value):
            raise ValueError("days are 1 (Monday) to 7 (Sunday)")
        return sorted(set(value)) if value is not None else None


@router.post("/{family_id}/medicine")
async def queue_medicine(
    family_id: str,
    body: MedicineIn,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, bool]:
    row = require_valid_caregiver(await household_by_id(db, family_id), x_caregiver_token)
    pending = list(row.pending_medicines or [])
    if len(pending) >= MAX_PENDING:
        raise HTTPException(
            status_code=status.HTTP_429_TOO_MANY_REQUESTS,
            detail="Wait for the phone to collect the reminders already sent",
        )
    item = body.model_dump(exclude_none=True)
    item.setdefault("id", f"fam_{secrets.token_hex(6)}")
    row.pending_medicines = [*pending, item]  # a new list, so the JSON column is marked dirty
    await db.commit()
    return {"queued": True}


def take_pending(row: FamilyHouseholdRow) -> list[dict[str, Any]] | None:
    """For poke/poll: hand the queued reminders over once and clear them."""
    items = row.pending_medicines
    if not items:
        return None
    row.pending_medicines = None
    return list(items)
