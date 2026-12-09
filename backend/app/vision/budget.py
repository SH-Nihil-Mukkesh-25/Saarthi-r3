"""Cloud vision escalation budgets: per-install daily, per-task, global daily.

Day = IST calendar day.

`reserve()` increments all three counters in one transaction, each with a conditional UPDATE
(`... WHERE escalations < cap`), so concurrent requests cannot overshoot a cap. If any scope is
full, the transaction rolls back and nothing is counted. A reserved escalation stays counted even
if the provider then fails: retries or provider switching can never bypass a cap.
"""

from __future__ import annotations

from datetime import UTC, datetime, timedelta, timezone, tzinfo

from sqlalchemy import delete, update
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.dialects.sqlite import insert as sqlite_insert
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.core.logging import get_logger
from app.db.models import VisionUsage

log = get_logger(__name__)

_IST = timezone(timedelta(hours=5, minutes=30), name="IST")


class BudgetExceededError(Exception):
    def __init__(self, scope: str) -> None:
        super().__init__(f"vision budget exhausted: {scope}")
        self.scope = scope


def _tz(name: str) -> tzinfo:
    try:
        from zoneinfo import ZoneInfo

        return ZoneInfo(name)
    except Exception:
        # Windows without tzdata: India has no DST, so a fixed +05:30 offset is exact
        # for Asia/Kolkata.
        if name in ("Asia/Kolkata", "Asia/Calcutta", "IST"):
            return _IST
        log.warning("vision_timezone_fallback_utc", tz=name)
        return UTC


def vision_day(settings: Settings, now: datetime | None = None) -> str:
    moment = now or datetime.now(tz=UTC)
    if moment.tzinfo is None:
        moment = moment.replace(tzinfo=UTC)
    return moment.astimezone(_tz(settings.vision_day_timezone)).strftime("%Y-%m-%d")


def task_scope_key(install_id: str, task_key: str) -> str:
    return f"{install_id}:{task_key}"


def _scopes(install_id: str, task_key: str, settings: Settings) -> list[tuple[str, str, int]]:
    return [
        ("global", "", settings.vision_daily_global),
        ("install", install_id, settings.vision_daily_per_install),
        ("task", task_scope_key(install_id, task_key), settings.vision_per_task),
    ]


async def _ensure_row(db: AsyncSession, scope: str, key: str, day: str) -> None:
    dialect = db.bind.dialect.name if db.bind is not None else ""
    ins = pg_insert if dialect == "postgresql" else sqlite_insert
    stmt = (
        ins(VisionUsage)
        .values(
            scope=scope,
            scope_key=key,
            day=day,
            escalations=0,
            failures=0,
            input_tokens=0,
            output_tokens=0,
            est_cost_micro_usd=0,
        )
        .on_conflict_do_nothing(index_elements=["scope", "scope_key", "day"])
    )
    await db.execute(stmt)


async def reserve(
    db: AsyncSession,
    install_id: str,
    task_key: str,
    settings: Settings,
    now: datetime | None = None,
) -> str:
    """Count one escalation in every scope.

    Raises BudgetExceededError(scope) and counts nothing when any scope is full.
    """
    day = vision_day(settings, now)
    scopes = _scopes(install_id, task_key, settings)
    try:
        for scope, key, _cap in scopes:
            await _ensure_row(db, scope, key, day)
        for scope, key, cap in scopes:
            res = await db.execute(
                update(VisionUsage)
                .where(
                    VisionUsage.scope == scope,
                    VisionUsage.scope_key == key,
                    VisionUsage.day == day,
                    VisionUsage.escalations < cap,
                )
                .values(escalations=VisionUsage.escalations + 1)
            )
            if res.rowcount != 1:  # type: ignore[attr-defined]
                raise BudgetExceededError(scope)
        await db.commit()
    except BaseException:
        await db.rollback()
        raise
    return day


def estimate_cost_micro_usd(input_tokens: int, output_tokens: int, settings: Settings) -> int:
    """Published-price estimate in micro-USD; not a billing record."""
    usd = (
        input_tokens * settings.vision_price_input_per_m_usd
        + output_tokens * settings.vision_price_output_per_m_usd
    ) / 1_000_000
    return round(usd * 1_000_000)


async def record_outcome(
    db: AsyncSession,
    install_id: str,
    task_key: str,
    day: str,
    settings: Settings,
    *,
    failed: bool,
    input_tokens: int,
    output_tokens: int,
) -> int:
    """Add provider usage to the already-reserved rows. Returns the cost estimate (micro-USD)."""
    cost = estimate_cost_micro_usd(input_tokens, output_tokens, settings)
    for scope, key, _cap in _scopes(install_id, task_key, settings):
        await db.execute(
            update(VisionUsage)
            .where(VisionUsage.scope == scope, VisionUsage.scope_key == key, VisionUsage.day == day)
            .values(
                failures=VisionUsage.failures + (1 if failed else 0),
                input_tokens=VisionUsage.input_tokens + input_tokens,
                output_tokens=VisionUsage.output_tokens + output_tokens,
                est_cost_micro_usd=VisionUsage.est_cost_micro_usd + cost,
            )
        )
    await db.commit()
    return cost


async def delete_install_usage(db: AsyncSession, install_id: str) -> None:
    """Remove per-install and per-task counters for a device (device data deletion)."""
    await db.execute(
        delete(VisionUsage).where(
            (VisionUsage.scope == "install") & (VisionUsage.scope_key == install_id)
        )
    )
    await db.execute(
        delete(VisionUsage).where(
            (VisionUsage.scope == "task") & (VisionUsage.scope_key.startswith(f"{install_id}:"))
        )
    )
