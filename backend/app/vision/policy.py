"""Server-side privacy gate for cloud vision. Every check fails closed.

Order: master switch → consent → screen sensitivity → redaction attestation → image checks.
A refusal happens before any provider call; the image bytes are discarded by the caller.
"""

from __future__ import annotations

import base64
import binascii
from dataclasses import dataclass

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import Settings
from app.db.models import VisionConsent
from app.vision.schemas import RedactionAttestation, VisionSelectRequest


@dataclass(frozen=True)
class ImageCheck:
    jpeg: bytes | None
    refusal: str | None


async def consent_granted(db: AsyncSession, install_id: str) -> bool:
    row = (
        await db.execute(select(VisionConsent).where(VisionConsent.install_id == install_id))
    ).scalar_one_or_none()
    return bool(row is not None and row.granted and row.granted_at is not None)


def allowed_redaction_engines(settings: Settings) -> set[str]:
    return {e.strip() for e in settings.vision_redaction_engines_allowed.split(",") if e.strip()}


def redaction_refusal(att: RedactionAttestation | None, settings: Settings) -> str | None:
    """None when the phone's redaction report is acceptable; else a reason code."""
    if att is None:
        return "redaction_missing"
    if not att.verified:
        return "redaction_unverified"
    if att.engine_id not in allowed_redaction_engines(settings):
        # Empty allowlist = no OCR/redaction engine has been independently verified yet.
        return "redaction_engine_not_allowed"
    if att.uncovered_text_ratio > settings.vision_max_uncovered_text_ratio:
        return "redaction_uncertain"
    return None


async def request_refusal(
    db: AsyncSession, install_id: str, req: VisionSelectRequest, settings: Settings
) -> str | None:
    if not settings.vision_cloud_enabled:
        return "cloud_vision_disabled"
    if not await consent_granted(db, install_id):
        return "consent_required"
    if req.sensitive_screen or req.secure_window:
        return "sensitive_screen"
    if len(req.candidates) > settings.vision_max_candidates:
        return "too_many_candidates"
    return redaction_refusal(req.redaction, settings)


async def circle_image_refusal(
    db: AsyncSession, install_id: str, att: RedactionAttestation | None, settings: Settings
) -> str | None:
    """Circle-to-Ask images obey the same gate as /vision/select.

    Master switch, consent and redaction report, in that order.
    """
    if not settings.vision_cloud_enabled:
        return "cloud_vision_disabled"
    if not await consent_granted(db, install_id):
        return "consent_required"
    return redaction_refusal(att, settings)


def check_image(b64: str, width: int, height: int, settings: Settings) -> ImageCheck:
    """Decode and validate a JPEG crop: size, magic bytes, real dimensions ≤ the long-edge cap."""
    # base64 is ~4/3 of the bytes; reject oversize before decoding.
    if len(b64) > (settings.vision_max_image_bytes * 4) // 3 + 8:
        return ImageCheck(None, "image_too_large")
    try:
        raw = base64.b64decode(b64, validate=True)
    except (binascii.Error, ValueError):
        return ImageCheck(None, "image_invalid")
    if len(raw) > settings.vision_max_image_bytes:
        return ImageCheck(None, "image_too_large")
    if not raw.startswith(b"\xff\xd8"):
        return ImageCheck(None, "image_invalid")
    dims = jpeg_dimensions(raw)
    if dims is None:
        return ImageCheck(None, "image_invalid")
    cap = settings.vision_max_image_long_edge_px
    if max(dims) > cap or max(width, height) > cap or dims != (width, height):
        return ImageCheck(None, "image_dimensions")
    return ImageCheck(raw, None)


def jpeg_dimensions(data: bytes) -> tuple[int, int] | None:
    """(width, height) from the first SOF marker, or None."""
    i = 2
    n = len(data)
    while i + 4 <= n:
        if data[i] != 0xFF:
            return None
        marker = data[i + 1]
        if marker == 0xFF:
            i += 1
            continue
        if marker in (0xD8, 0x01) or 0xD0 <= marker <= 0xD7:
            i += 2
            continue
        seg_len = int.from_bytes(data[i + 2 : i + 4], "big")
        if seg_len < 2:
            return None
        if marker in (0xC0, 0xC1, 0xC2, 0xC3, 0xC5, 0xC6, 0xC7, 0xC9, 0xCA, 0xCB, 0xCD, 0xCE, 0xCF):
            if i + 9 > n:
                return None
            h = int.from_bytes(data[i + 5 : i + 7], "big")
            w = int.from_bytes(data[i + 7 : i + 9], "big")
            return (w, h) if w > 0 and h > 0 else None
        i += 2 + seg_len
    return None
