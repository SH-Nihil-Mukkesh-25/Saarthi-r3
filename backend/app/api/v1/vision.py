"""Cloud vision endpoints (visual intelligence Phase 3).

- GET/PUT /v1/vision/consent: Cloud Vision consent, separate from Smart sight; OFF by default.
- POST /v1/sessions/{session_id}/vision/select: pick one device-supplied candidate id, or abstain.
Both are inert while `vision_cloud_enabled` is false or no redaction engine is allowlisted.
"""

from __future__ import annotations

from datetime import UTC, datetime
from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.auth import get_current_install_id
from app.core.config import get_settings
from app.core.errors import session_not_found
from app.core.logging import get_logger
from app.db.database import get_db
from app.db.models import Session as DbSession
from app.db.models import VisionConsent
from app.vision import service
from app.vision.schemas import (
    VisionConsentIn,
    VisionConsentOut,
    VisionSelectRequest,
    VisionSelectResponse,
)

log = get_logger(__name__)
router = APIRouter(tags=["vision"])


def _out(row: VisionConsent | None) -> VisionConsentOut:
    enabled = get_settings().vision_cloud_enabled
    if row is None:
        return VisionConsentOut(
            granted=False,
            disclosure_version="",
            granted_at=None,
            revoked_at=None,
            cloud_enabled=enabled,
        )
    return VisionConsentOut(
        granted=row.granted,
        disclosure_version=row.disclosure_version,
        granted_at=row.granted_at,
        revoked_at=row.revoked_at,
        cloud_enabled=enabled,
    )


@router.get("/vision/consent", response_model=VisionConsentOut)
async def get_consent(
    install_id: Annotated[str, Depends(get_current_install_id)],
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> VisionConsentOut:
    row = (
        await db.execute(select(VisionConsent).where(VisionConsent.install_id == install_id))
    ).scalar_one_or_none()
    return _out(row)


@router.put("/vision/consent", response_model=VisionConsentOut)
async def put_consent(
    body: VisionConsentIn,
    install_id: Annotated[str, Depends(get_current_install_id)],
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> VisionConsentOut:
    if body.granted and not body.disclosure_version:
        # Consent is only valid against a specific disclosure text the user saw.
        raise HTTPException(status_code=422, detail="disclosure_version required to grant consent")
    row = (
        await db.execute(select(VisionConsent).where(VisionConsent.install_id == install_id))
    ).scalar_one_or_none()
    if row is None:
        row = VisionConsent(install_id=install_id, granted=False, disclosure_version="")
        db.add(row)
    now = datetime.now(tz=UTC)
    if body.granted:
        row.granted = True
        row.disclosure_version = body.disclosure_version
        row.granted_at = now
        row.revoked_at = None
    else:
        row.granted = False
        row.revoked_at = now
    await db.commit()
    log.info("vision_consent_changed", install_id=install_id, granted=body.granted)
    return _out(row)


@router.post("/sessions/{session_id}/vision/select", response_model=VisionSelectResponse)
async def vision_select(
    session_id: str,
    body: VisionSelectRequest,
    install_id: Annotated[str, Depends(get_current_install_id)],
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> VisionSelectResponse:
    owned = (
        await db.execute(
            select(DbSession.session_id).where(
                DbSession.session_id == session_id, DbSession.install_id == install_id
            )
        )
    ).scalar_one_or_none()
    if owned is None:
        raise session_not_found()
    return await service.select(db, install_id, session_id, body)
