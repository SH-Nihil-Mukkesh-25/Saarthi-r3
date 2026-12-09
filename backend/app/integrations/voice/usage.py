"""Daily per-install voice caps: speech-to-text seconds and synthesized TTS characters.

Paid provider calls are bounded per phone. Cached TTS clips cost nothing and are never counted.
Over the TTS cap the phone gets 429 and uses its own voice; over the STT cap, typing works.
"""

from __future__ import annotations

import math
from datetime import UTC, datetime

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import get_settings
from app.core.errors import rate_limited
from app.core.logging import get_logger
from app.db.models import UsageVoice

log = get_logger(__name__)


async def _today_row(db: AsyncSession, install_id: str) -> UsageVoice:
    today = datetime.now(tz=UTC).strftime("%Y-%m-%d")
    res = await db.execute(
        select(UsageVoice).where(UsageVoice.install_id == install_id, UsageVoice.day == today)
    )
    row = res.scalar_one_or_none()
    if row is None:
        row = UsageVoice(
            install_id=install_id,
            day=today,
            seconds=0,
            utterances=0,
            token_mints=0,
            fallbacks=0,
            stt_seconds=0,
            tts_chars=0,
        )
        db.add(row)
    return row


async def ensure_stt_allowed(db: AsyncSession, install_id: str) -> None:
    row = await _today_row(db, install_id)
    if (row.stt_seconds or 0) >= get_settings().voice_daily_stt_seconds_cap:
        log.warning("voice_stt_cap_reached", install_id=install_id)
        raise rate_limited("Daily speech limit reached")


async def charge_stt(db: AsyncSession, install_id: str, seconds: float) -> None:
    row = await _today_row(db, install_id)
    row.stt_seconds = (row.stt_seconds or 0) + max(1, math.ceil(seconds))
    await db.commit()


async def charge_tts(db: AsyncSession, install_id: str, chars: int) -> None:
    """Count characters about to be synthesized; 429 if they would pass today's cap."""
    row = await _today_row(db, install_id)
    used = row.tts_chars or 0
    if used + chars > get_settings().voice_daily_tts_chars_cap:
        log.warning("voice_tts_cap_reached", install_id=install_id)
        raise rate_limited("Daily natural voice limit reached")
    row.tts_chars = used + chars
    await db.commit()
