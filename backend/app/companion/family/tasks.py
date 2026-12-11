"""Family-sent guided tasks (Family Link L7).

A family member offers a verified curriculum skill. The phone hears it through poke/poll and only
the senior's yes starts the normal guided flow. `done` is accepted only after `accepted` and is
sent by the phone only when the guidance engine verified the finish.
"""

from __future__ import annotations

import uuid
from datetime import UTC, datetime, timedelta
from typing import Any, Literal

from fastapi import HTTPException, status
from sqlalchemy import delete, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.companion.events import EventKind
from app.companion.family.brief import is_known_skill
from app.db.models import FamilyHouseholdRow, FamilyTaskRow

MAX_OPEN_TASKS = 3
EXPIRE_AFTER = timedelta(hours=2)
REDELIVER_AFTER = timedelta(minutes=10)
OPEN = ("sent", "accepted")

Answer = Literal["accepted", "declined", "done", "stopped"]
# "stopped": the senior said yes, then stopped the guide. Finishing it later still counts.
_NEXT: dict[str, dict[str, str]] = {
    "sent": {"accepted": "accepted", "declined": "declined"},
    "accepted": {"done": "done", "stopped": "stopped"},
    "stopped": {"done": "done"},
}
ANSWER_EVENT: dict[str, tuple[EventKind, str]] = {
    "accepted": ("task_accepted", "family.task.accepted"),
    "declined": ("task_declined", "family.task.declined"),
    "done": ("task_done", "family.task.done"),
    "stopped": ("task_stopped", "family.task.stopped"),
}


def _aware(ts: datetime) -> datetime:
    return ts if ts.tzinfo is not None else ts.replace(tzinfo=UTC)


def _expired(row: FamilyTaskRow, now: datetime) -> bool:
    return row.status == "sent" and now - _aware(row.created_at) >= EXPIRE_AFTER


def to_public(row: FamilyTaskRow) -> dict[str, Any]:
    return {
        "task_id": row.task_id,
        "skill_id": row.skill_id,
        "status": row.status,
        "created_at": _aware(row.created_at).isoformat(),
        "answered_at": _aware(row.answered_at).isoformat() if row.answered_at else None,
    }


async def expire_stale(db: AsyncSession, household_id: str, now: datetime) -> None:
    rows = (
        await db.execute(
            select(FamilyTaskRow).where(
                FamilyTaskRow.household_id == household_id, FamilyTaskRow.status == "sent"
            )
        )
    ).scalars()
    for row in rows:
        if _expired(row, now):
            row.status = "expired"
            row.answered_at = now


async def create_task(
    db: AsyncSession, household: FamilyHouseholdRow, skill_id: str
) -> FamilyTaskRow:
    if not is_known_skill(skill_id):
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="Unknown skill")
    now = datetime.now(UTC)
    await expire_stale(db, household.family_id, now)
    open_rows = (
        await db.execute(
            select(FamilyTaskRow.task_id).where(
                FamilyTaskRow.household_id == household.family_id,
                FamilyTaskRow.status.in_(OPEN),
            )
        )
    ).all()
    if len(open_rows) >= MAX_OPEN_TASKS:
        raise HTTPException(
            status_code=status.HTTP_429_TOO_MANY_REQUESTS,
            detail=f"At most {MAX_OPEN_TASKS} open lessons at a time",
        )
    row = FamilyTaskRow(
        task_id=f"ft_{uuid.uuid4().hex[:16]}",
        household_id=household.family_id,
        skill_id=skill_id,
        status="sent",
        created_at=now,
    )
    db.add(row)
    return row


async def list_tasks(db: AsyncSession, household_id: str, limit: int = 20) -> list[FamilyTaskRow]:
    await expire_stale(db, household_id, datetime.now(UTC))
    return list(
        (
            await db.execute(
                select(FamilyTaskRow)
                .where(FamilyTaskRow.household_id == household_id)
                .order_by(FamilyTaskRow.created_at.desc())
                .limit(limit)
            )
        ).scalars()
    )


async def next_for_phone(
    db: AsyncSession, household: FamilyHouseholdRow
) -> dict[str, str] | None:
    """The oldest unanswered task not delivered in the last 10 minutes; marks it delivered."""
    now = datetime.now(UTC)
    await expire_stale(db, household.family_id, now)
    rows = (
        await db.execute(
            select(FamilyTaskRow)
            .where(
                FamilyTaskRow.household_id == household.family_id,
                FamilyTaskRow.status == "sent",
            )
            .order_by(FamilyTaskRow.created_at)
        )
    ).scalars()
    for row in rows:
        if row.delivered_at is None or now - _aware(row.delivered_at) >= REDELIVER_AFTER:
            row.delivered_at = now
            return {
                "task_id": row.task_id,
                "skill_id": row.skill_id,
                "caregiver_name": household.caregiver_name or "",
            }
    return None


async def answer_task(
    db: AsyncSession, household: FamilyHouseholdRow, task_id: str, answer: Answer
) -> FamilyTaskRow:
    row = await db.get(FamilyTaskRow, task_id)
    if row is None or row.household_id != household.family_id:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="No such task")
    now = datetime.now(UTC)
    if _expired(row, now):
        row.status = "expired"
        row.answered_at = now
    nxt = _NEXT.get(row.status, {}).get(answer)
    if nxt is None:
        raise HTTPException(status_code=status.HTTP_409_CONFLICT, detail=f"Task is {row.status}")
    row.status = nxt
    row.answered_at = now
    return row


async def purge(db: AsyncSession, household_id: str) -> None:
    await db.execute(delete(FamilyTaskRow).where(FamilyTaskRow.household_id == household_id))
