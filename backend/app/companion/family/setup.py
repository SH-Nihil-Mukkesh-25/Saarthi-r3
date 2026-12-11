# Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.  # noqa: E501
"""Maga port E19: which setup steps her phone has done (Maga's onboarding routes). The phone
reports five yes/no values while paired; the family website shows them as ticks on the pairing
page. Only these closed keys are stored: no app names, no screen content.
"""

from __future__ import annotations

from datetime import UTC, datetime
from typing import Annotated

from fastapi import APIRouter, Depends, Header, HTTPException, status
from pydantic import BaseModel, ConfigDict, StrictBool
from sqlalchemy.ext.asyncio import AsyncSession

from app.companion.family.core import household_by_id, household_by_install, require_member
from app.core.auth import get_current_install_id
from app.db.database import get_db

router = APIRouter(prefix="/family", tags=["family-setup"])


class SetupSteps(BaseModel):
    """Maga's ONBOARD_STEPS, every one required."""

    model_config = ConfigDict(extra="forbid")

    accessibility: StrictBool
    overlay: StrictBool
    mic: StrictBool
    notifications: StrictBool
    voice_test: StrictBool


class SetupIn(BaseModel):
    model_config = ConfigDict(extra="forbid")

    steps: SetupSteps


EMPTY = SetupSteps(
    accessibility=False, overlay=False, mic=False, notifications=False, voice_test=False
)


@router.post("/phone/setup")
async def report_setup(
    body: SetupIn,
    install_id: Annotated[str, Depends(get_current_install_id)],
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, bool]:
    row = await household_by_install(db, install_id)
    if row is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Not paired")
    row.setup_steps = {
        **body.steps.model_dump(),
        "updated_at": datetime.now(UTC).isoformat(timespec="seconds"),
    }
    await db.commit()
    return {"saved": True}


@router.get("/{family_id}/setup")
async def read_setup(
    family_id: str,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, object]:
    row, _ = require_member(await household_by_id(db, family_id), x_caregiver_token)
    saved = dict(row.setup_steps or {})
    updated = saved.pop("updated_at", None)
    try:
        steps = SetupSteps.model_validate(saved) if saved else EMPTY
    except ValueError:
        steps = EMPTY  # an old or damaged value reads as "nothing reported yet"
        updated = None
    return {"steps": steps.model_dump(), "updated_at": updated}
