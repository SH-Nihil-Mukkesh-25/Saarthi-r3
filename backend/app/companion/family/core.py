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


def require_valid_caregiver(
    row: FamilyHouseholdRow | None, caregiver_token: str | None
) -> FamilyHouseholdRow:
    if row is None or not row.consent_family_status or not row.caregiver_token_hash:
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Family link inactive")
    if not caregiver_token or not hmac.compare_digest(
        row.caregiver_token_hash, hash_token(caregiver_token)
    ):
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Invalid caregiver token")
    return row


async def household_by_id(db: AsyncSession, family_id: str) -> FamilyHouseholdRow | None:
    return (
        await db.execute(
            select(FamilyHouseholdRow).where(FamilyHouseholdRow.family_id == family_id)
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
