"""Per-install daily caps for companion LLM calls.

Reuses the cloud-vision cap pattern and its `vision_usage` counter table (one row per scope, key
and IST day; conditional `UPDATE ... WHERE escalations < cap` so concurrent calls cannot overshoot).
Companion scopes are prefixed so they never collide with vision scopes. Counts only, never text.
"""

from __future__ import annotations

from datetime import datetime

from sqlalchemy import update
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.db.models import VisionUsage
from app.vision.budget import _ensure_row, vision_day


async def reserve_daily(
    db: AsyncSession,
    *,
    scope: str,
    key: str,
    cap: int,
    settings: Settings,
    now: datetime | None = None,
) -> bool:
    """Count one call against (scope, key) today. False, counting nothing, when cap is hit."""
    if cap <= 0:
        return False
    day = vision_day(settings, now)
    try:
        await _ensure_row(db, scope, key, day)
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
            await db.rollback()
            return False
        await db.commit()
    except BaseException:
        await db.rollback()
        raise
    return True
