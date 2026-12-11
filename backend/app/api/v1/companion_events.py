"""Companion events for the family dashboard: phone ingest, history and a live SSE stream.

Phone writes use device auth and are dropped unless the household's family-sharing consent is on.
Dashboard reads use the caregiver token. Payloads never carry free text (see CompanionEvent).
"""

from __future__ import annotations

from datetime import UTC, datetime
from typing import Annotated, Any

from fastapi import APIRouter, Depends, Header, HTTPException, Query, Response, status
from fastapi.responses import StreamingResponse
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.api.v1.family import _require_valid_caregiver
from app.companion.events import CompanionEvent, broker, sse_frames
from app.core.auth import get_current_install_id
from app.core.logging import get_logger
from app.db.database import get_db
from app.db.models import FamilyHouseholdRow, FamilyReminderRow, SafetyEventRow

router = APIRouter(prefix="/family", tags=["companion"])
log = get_logger(__name__)
_HISTORY_MAX = 200
# Dose events also set today's ring for that dose time, so the dashboard rings and the
# overview status follow the phone (real-user test 2026-12-11: rings stayed empty after Taken).
_RING_STATUS = {"dose_taken": "taken", "dose_snoozed": "snoozed", "missed_dose": "missed"}
_RING_LABEL = "Medicine"


async def _update_dose_ring(db: AsyncSession, family_id: str, event: CompanionEvent) -> None:
    ring_status = _RING_STATUS.get(event.kind)
    dose_time = event.params.get("dose_time")
    if ring_status is None or not isinstance(dose_time, str):
        return
    label = event.params.get("label")
    label = label if isinstance(label, str) and label else _RING_LABEL
    ring = (
        await db.execute(
            select(FamilyReminderRow).where(
                FamilyReminderRow.family_id == family_id,
                FamilyReminderRow.scheduled_hhmm == dose_time,
                FamilyReminderRow.label == label,
            )
        )
    ).scalar_one_or_none()
    if ring is None:
        db.add(
            FamilyReminderRow(
                family_id=family_id, label=label, scheduled_hhmm=dose_time, status=ring_status
            )
        )
        return
    ring.status = ring_status
    ring.updated_at = datetime.now(UTC)


async def _household(db: AsyncSession, family_id: str) -> FamilyHouseholdRow | None:
    return (
        await db.execute(
            select(FamilyHouseholdRow).where(FamilyHouseholdRow.family_id == family_id)
        )
    ).scalar_one_or_none()


def _row_to_public(row: SafetyEventRow) -> dict[str, Any]:
    return {
        "id": row.id,
        "household_id": row.household_id,
        # SQLite returns naive datetimes; every stored ts is UTC.
        "ts": (row.ts if row.ts.tzinfo else row.ts.replace(tzinfo=UTC)).isoformat(),
        "kind": row.kind,
        "severity": row.severity,
        "summary_key": row.summary_key,
        "params": dict(row.params or {}),
        "family_visible": row.family_visible,
    }


@router.post("/{family_id}/events", status_code=status.HTTP_201_CREATED)
async def ingest_event(
    family_id: str,
    event: CompanionEvent,
    response: Response,
    install_id: Annotated[str, Depends(get_current_install_id)],
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, bool]:
    row = await _household(db, family_id)
    if row is None or row.install_id != install_id:
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Not this household")
    if not row.consent_family_status:
        response.status_code = status.HTTP_202_ACCEPTED
        log.info("companion_event_dropped", kind=event.kind, reason="consent_off")
        return {"stored": False}
    if await db.get(SafetyEventRow, event.id) is not None:
        return {"stored": False}
    db.add(
        SafetyEventRow(
            id=event.id,
            household_id=family_id,
            ts=event.ts,
            kind=event.kind,
            severity=event.severity,
            summary_key=event.summary_key,
            params=dict(event.params),
            family_visible=event.family_visible,
        )
    )
    await _update_dose_ring(db, family_id, event)
    await db.commit()
    log.info("companion_event_stored", kind=event.kind, severity=event.severity)
    if event.family_visible:
        broker.publish(family_id, event.to_public(family_id))
    return {"stored": True}


@router.get("/{family_id}/events")
async def event_history(
    family_id: str,
    since: Annotated[datetime | None, Query()] = None,
    before: Annotated[datetime | None, Query()] = None,
    limit: Annotated[int, Query(ge=1, le=_HISTORY_MAX)] = 50,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> dict[str, list[dict[str, Any]]]:
    _require_valid_caregiver(await _household(db, family_id), x_caregiver_token)
    query = select(SafetyEventRow).where(
        SafetyEventRow.household_id == family_id,
        SafetyEventRow.family_visible.is_(True),
    )
    if since is not None:
        query = query.where(SafetyEventRow.ts > since)
    if before is not None:  # Maga port M2 /history: the next older page
        query = query.where(SafetyEventRow.ts < before)
    rows = (await db.execute(query.order_by(SafetyEventRow.ts.desc()).limit(limit))).scalars()
    return {"events": [_row_to_public(r) for r in rows]}


@router.get("/{family_id}/stream")
async def event_stream(
    family_id: str,
    x_caregiver_token: Annotated[str | None, Header()] = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> StreamingResponse:
    _require_valid_caregiver(await _household(db, family_id), x_caregiver_token)
    queue = broker.subscribe(family_id)

    async def body() -> Any:
        try:
            async for frame in sse_frames(queue):
                yield frame
        finally:
            broker.unsubscribe(family_id, queue)

    return StreamingResponse(
        body(),
        media_type="text/event-stream",
        headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"},
    )
