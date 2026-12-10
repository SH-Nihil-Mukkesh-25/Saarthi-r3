"""Shared Family Link pieces: caregiver auth, pairing-claim attempt limit, server-side events."""

from __future__ import annotations

import hashlib
import hmac
import time
import uuid
from collections import defaultdict, deque
from datetime import UTC, datetime
from typing import Any

from fastapi import HTTPException, status
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.companion.events import CompanionEvent, EventKind, Severity, broker
from app.core.logging import get_logger
from app.db.models import FamilyHouseholdRow, SafetyEventRow

log = get_logger(__name__)


def hash_token(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


# B31: a household holds at most this many family members.
MAX_MEMBERS = 5

Member = dict[str, str | None]


def members(row: FamilyHouseholdRow) -> list[Member]:
    """Every family member of the household. A household paired before B31 has one,
    held in caregiver_token_hash, and it is listed first."""
    listed = [dict(m) for m in (row.caregivers or [])]
    legacy = row.caregiver_token_hash
    if legacy and not any(m.get("h") == legacy for m in listed):
        listed.insert(
            0,
            {
                "id": "m0",
                "h": legacy,
                "name": row.caregiver_name,
                "relation": row.caregiver_relation,
                "lang": row.caregiver_lang,
            },
        )
    return listed


def member_for(row: FamilyHouseholdRow, caregiver_token: str | None) -> Member | None:
    if not caregiver_token:
        return None
    wanted = hash_token(caregiver_token)
    found = None
    for m in members(row):
        # Compare against every entry so the time taken does not reveal which matched.
        if hmac.compare_digest(str(m.get("h") or ""), wanted):
            found = m
    return found


def require_member(
    row: FamilyHouseholdRow | None, caregiver_token: str | None
) -> tuple[FamilyHouseholdRow, Member]:
    """The household and the family member whose token this is; 403 otherwise."""
    if row is None or not row.consent_family_status or not members(row):
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Family link inactive")
    member = member_for(row, caregiver_token)
    if member is None:
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Invalid caregiver token")
    return row, member


def require_valid_caregiver(
    row: FamilyHouseholdRow | None, caregiver_token: str | None
) -> FamilyHouseholdRow:
    return require_member(row, caregiver_token)[0]


def with_member_added(row: FamilyHouseholdRow, token_hash: str, name: str) -> list[Member]:
    """The new member list; 409 when the household is full."""
    current = members(row)
    if len(current) >= MAX_MEMBERS:
        raise HTTPException(status_code=status.HTTP_409_CONFLICT, detail="Household is full")
    entry: Member = {
        "id": uuid.uuid4().hex[:8],
        "h": token_hash,
        "name": name,
        "relation": None,
        "lang": None,
    }
    return [*current, entry]


def with_member_changed(
    row: FamilyHouseholdRow, member_id: str, **changes: str | None
) -> list[Member]:
    return [{**m, **changes} if m.get("id") == member_id else m for m in members(row)]


def with_member_removed(row: FamilyHouseholdRow, member_id: str) -> list[Member]:
    return [m for m in members(row) if m.get("id") != member_id]


async def household_by_id(db: AsyncSession, family_id: str) -> FamilyHouseholdRow | None:
    return (
        await db.execute(
            select(FamilyHouseholdRow).where(FamilyHouseholdRow.family_id == family_id)
        )
    ).scalar_one_or_none()


async def household_for_update(db: AsyncSession, family_id: str) -> FamilyHouseholdRow | None:
    """The household row, locked until commit, for routes that rewrite the member list.

    Without the lock two claims (or a claim and a leave) could each write the whole list and
    one would be lost. SQLite ignores FOR UPDATE; it serialises writers on its own.
    """
    return (
        await db.execute(
            select(FamilyHouseholdRow)
            .where(FamilyHouseholdRow.family_id == family_id)
            .with_for_update()
        )
    ).scalar_one_or_none()


async def household_by_install(db: AsyncSession, install_id: str) -> FamilyHouseholdRow | None:
    return (
        await db.execute(
            select(FamilyHouseholdRow).where(FamilyHouseholdRow.install_id == install_id)
        )
    ).scalar_one_or_none()


class ClaimLimiter:
    """At most [max_failures] wrong pairing codes per client per [window_s] seconds.

    A 6-digit code has 900,000 values and lives 24 hours; this keeps guessing impractical.
    """

    def __init__(self, max_failures: int = 10, window_s: float = 600.0) -> None:
        self.max_failures = max_failures
        self.window_s = window_s
        self._fails: dict[str, deque[float]] = defaultdict(deque)

    def _trim(self, key: str, now: float) -> deque[float]:
        q = self._fails[key]
        while q and now - q[0] > self.window_s:
            q.popleft()
        return q

    def blocked(self, key: str) -> bool:
        return len(self._trim(key, time.monotonic())) >= self.max_failures

    def fail(self, key: str) -> None:
        self._trim(key, time.monotonic()).append(time.monotonic())

    def reset(self) -> None:
        self._fails.clear()


claim_limiter = ClaimLimiter()


async def record_server_event(
    db: AsyncSession,
    row: FamilyHouseholdRow,
    *,
    kind: EventKind,
    severity: Severity,
    summary_key: str,
    params: dict[str, Any] | None = None,
) -> dict[str, Any] | None:
    """Stores an event the server itself observed (pairing, family tasks).

    Same closed CompanionEvent shape as phone events; dropped when family sharing is off.
    The caller commits, then calls [publish].
    """
    if not row.consent_family_status:
        return None
    event = CompanionEvent(
        id=str(uuid.uuid4()),
        ts=datetime.now(UTC),
        kind=kind,
        severity=severity,
        summary_key=summary_key,
        params=params or {},
    )
    db.add(
        SafetyEventRow(
            id=event.id,
            household_id=row.family_id,
            ts=event.ts,
            kind=event.kind,
            severity=event.severity,
            summary_key=event.summary_key,
            params=dict(event.params),
            family_visible=True,
        )
    )
    log.info("family_server_event", kind=kind)
    return event.to_public(row.family_id)


def publish(family_id: str, public: dict[str, Any] | None) -> None:
    """Call after commit so a live dashboard never sees an event that was rolled back."""
    if public is not None:
        broker.publish(family_id, public)
