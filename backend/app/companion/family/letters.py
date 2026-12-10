"""E12: daily letters. One per household per finished day, stored as counts, rendered on read.

A day is a calendar day in India time. A day is stored only once it ended more than 24 hours
ago, because the phone's outbox may still deliver that day's events late; until then it is
computed live and not stored. Letters older than [KEEP_DAYS] are deleted.
"""

from __future__ import annotations

from datetime import UTC, date, datetime, time, timedelta, timezone
from typing import Any

from sqlalchemy import delete, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.ext.asyncio import AsyncSession

from app.companion.family.brief import day_counts, day_summary, skill_title
from app.db.models import FamilyLetterRow, SafetyEventRow

IST = timezone(timedelta(hours=5, minutes=30), "IST")
SHOW_DAYS = 14
KEEP_DAYS = 30
LATE_EVENTS = timedelta(hours=24)


def day_start(day: date) -> datetime:
    return datetime.combine(day, time.min, tzinfo=IST)


def letter_day_ready(day: date, now: datetime) -> bool:
    """True once [day] ended more than a day ago, so its letter can be stored for good."""
    return day_start(day) + timedelta(days=1) + LATE_EVENTS <= now


def _aware(ts: datetime) -> datetime:
    return ts if ts.tzinfo is not None else ts.replace(tzinfo=UTC)


async def _events_by_day(
    db: AsyncSession, family_id: str, first: date, now: datetime
) -> dict[date, list[dict[str, Any]]]:
    rows = (
        await db.execute(
            select(SafetyEventRow).where(
                SafetyEventRow.household_id == family_id,
                SafetyEventRow.family_visible.is_(True),
                SafetyEventRow.ts >= day_start(first),
                SafetyEventRow.ts < now,
            )
        )
    ).scalars()
    by_day: dict[date, list[dict[str, Any]]] = {}
    for r in rows:
        ts = _aware(r.ts)
        by_day.setdefault(ts.astimezone(IST).date(), []).append(
            {"kind": r.kind, "ts": ts, "params": dict(r.params or {})}
        )
    return by_day


async def letters(
    db: AsyncSession, family_id: str, *, lang: str, now: datetime
) -> list[dict[str, Any]]:
    """Letters for the finished days of the last [SHOW_DAYS] days that had events, newest first.

    Stores any ready day that is not stored yet. Today is never a letter: the brief covers it.
    """
    today = now.astimezone(IST).date()
    first = today - timedelta(days=SHOW_DAYS)
    await db.execute(
        delete(FamilyLetterRow).where(
            FamilyLetterRow.family_id == family_id,
            FamilyLetterRow.day < (today - timedelta(days=KEEP_DAYS)).isoformat(),
        )
    )
    stored = {
        row.day: dict(row.counts or {})
        for row in (
            await db.execute(
                select(FamilyLetterRow).where(
                    FamilyLetterRow.family_id == family_id,
                    FamilyLetterRow.day >= first.isoformat(),
                )
            )
        ).scalars()
    }
    live = await _events_by_day(db, family_id, first, now)
    out: dict[str, dict[str, Any]] = {}
    for day, rows in live.items():
        key = day.isoformat()
        if day >= today or key in stored:
            continue
        counts = day_counts(rows)
        if letter_day_ready(day, now):
            db.add(FamilyLetterRow(family_id=family_id, day=key, counts=counts))
            stored[key] = counts
        else:
            out[key] = counts
    try:
        await db.commit()
    except IntegrityError:
        # Another request stored the same day first; its counts came from the same rows.
        await db.rollback()
    out.update(stored)
    return [_render(day, out[day], lang) for day in sorted(out, reverse=True)]


def _render(day: str, counts: dict[str, Any], lang: str) -> dict[str, Any]:
    learned = [t for t in (skill_title(s, lang) for s in counts.get("skills", [])) if t]
    return {
        "day": day,
        "summary": day_summary(
            taken=int(counts.get("taken", 0)),
            missed=int(counts.get("missed", 0)),
            scams=int(counts.get("scams", 0)),
            learned=learned,
            lang=lang,
        ),
        "learned": learned,
    }


async def purge(db: AsyncSession, family_id: str) -> None:
    """Revoke: every letter of the household goes. The caller commits."""
    await db.execute(delete(FamilyLetterRow).where(FamilyLetterRow.family_id == family_id))
