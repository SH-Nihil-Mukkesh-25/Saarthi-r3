"""POST /v1/scam/check: Groq fast-tier category check for messages tier 1 found UNSURE.

The model returns only a category and a confidence from a closed schema; it never writes words
the senior hears. Timeout, 429, cap or invalid output all fall back so the phone uses its tier-1
verdict with the softer template. Logs carry request id, verdict and latency, never the text.
"""

from __future__ import annotations

import asyncio
import time
import uuid
from typing import Annotated, Any, Literal

from fastapi import APIRouter, Depends
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy.ext.asyncio import AsyncSession

from app.companion.budget import reserve_daily
from app.companion.sensitive import redact_for_companion
from app.core.auth import get_current_install_id
from app.core.config import get_settings
from app.core.logging import get_logger
from app.db.database import get_db
from app.integrations.groq_client import call_groq_structured

router = APIRouter(prefix="/scam", tags=["companion"])
log = get_logger(__name__)

TIER2_TIMEOUT_SECONDS = 2.5
CAP_SCOPE = "scam_t2"
ScamType = Literal[
    "otp", "kyc", "prize", "digital_arrest", "remote_access", "upi_collect", "phishing_link"
]
_LLM_TYPES = frozenset(
    {
        "otp",
        "kyc",
        "prize",
        "digital_arrest",
        "remote_access",
        "upi_collect",
        "phishing_link",
        "none",
    }
)
SCAM_CHECK_SCHEMA: dict[str, Any] = {
    "type": "object",
    "properties": {
        "scam_type": {"type": "string", "enum": sorted(_LLM_TYPES)},
        "confidence": {"type": "number", "minimum": 0, "maximum": 1},
    },
    "required": ["scam_type", "confidence"],
    "additionalProperties": False,
}
_SYSTEM = (
    "You classify one SMS, WhatsApp or on-screen message sent to an older adult in India. "
    "Numbers are already masked as [otp], [num], [card] and similar. Decide if it is a scam "
    "attempt and which kind: otp (asks to share or forward a code), kyc (KYC/account blocked "
    "threat), prize (lottery or prize with a fee), digital_arrest (police/CBI/customs/parcel "
    "threat or video verification), remote_access (install AnyDesk/QuickSupport or similar), "
    "upi_collect (enter PIN or accept collect request to receive money), phishing_link (asks "
    "to open a suspicious link or APK), or none. Genuine bank OTP messages that say 'do not "
    "share', delivery updates and transaction alerts are none. Reply with JSON only."
)


class ScamCheckRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    redacted_text: str = Field(min_length=1, max_length=1000)
    source: Literal["sms", "whatsapp", "screen", "share"]
    tier1_score: float = Field(ge=0.0, le=1.0)
    lang: Literal["en", "ta", "hi"] = "en"


class ScamCheckResponse(BaseModel):
    scam_type: ScamType | None
    confidence: float
    tier: Literal["llm", "fallback"]
    fallback: Literal["timeout", "unavailable", "invalid", "cap"] | None = None


async def classify_with_llm(prompt: str) -> dict[str, Any] | None:
    """One Groq fast-tier structured call. Returns None when no model or key is available."""
    return await call_groq_structured(
        prompt,
        SCAM_CHECK_SCHEMA,
        tier="fast",
        reasoning_effort="low",
        timeout_seconds=TIER2_TIMEOUT_SECONDS,
        system_prefix=_SYSTEM,
        schema_name="scam_check",
    )


def _build_prompt(req: ScamCheckRequest) -> str:
    text = redact_for_companion(req.redacted_text)[:600]
    return f"Source: {req.source}. Language: {req.lang}.\nMessage: {text}"


def _parse(raw: dict[str, Any] | None) -> tuple[str, float] | None:
    if not isinstance(raw, dict):
        return None
    scam_type = raw.get("scam_type")
    confidence = raw.get("confidence")
    if scam_type not in _LLM_TYPES:
        return None
    if isinstance(confidence, bool) or not isinstance(confidence, int | float):
        return None
    if not 0.0 <= float(confidence) <= 1.0:
        return None
    return str(scam_type), float(confidence)


def _fallback(reason: Literal["timeout", "unavailable", "invalid", "cap"]) -> ScamCheckResponse:
    return ScamCheckResponse(scam_type=None, confidence=0.0, tier="fallback", fallback=reason)


@router.post("/check", response_model=ScamCheckResponse)
async def scam_check(
    req: ScamCheckRequest,
    install_id: Annotated[str, Depends(get_current_install_id)],
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> ScamCheckResponse:
    request_id = uuid.uuid4().hex[:12]
    settings = get_settings()
    started = time.perf_counter()
    if not await reserve_daily(
        db,
        scope=CAP_SCOPE,
        key=install_id,
        cap=settings.scam_tier2_daily_per_install,
        settings=settings,
    ):
        log.info("scam_check", request_id=request_id, verdict="fallback_cap", latency_ms=0)
        return _fallback("cap")

    result: ScamCheckResponse
    try:
        raw = await asyncio.wait_for(
            classify_with_llm(_build_prompt(req)), timeout=TIER2_TIMEOUT_SECONDS
        )
    except TimeoutError:
        result = _fallback("timeout")
    except Exception as exc:  # 429 and transport errors: phone keeps its tier-1 verdict
        log.warning("scam_check_llm_error", request_id=request_id, error=type(exc).__name__)
        result = _fallback("unavailable")
    else:
        parsed = _parse(raw)
        if raw is None:
            result = _fallback("unavailable")
        elif parsed is None:
            result = _fallback("invalid")
        else:
            scam_type, confidence = parsed
            result = ScamCheckResponse(
                scam_type=None if scam_type == "none" else scam_type,  # type: ignore[arg-type]
                confidence=round(confidence, 3),
                tier="llm",
            )
    log.info(
        "scam_check",
        request_id=request_id,
        verdict=result.scam_type or result.fallback or "none",
        tier=result.tier,
        latency_ms=round((time.perf_counter() - started) * 1000),
    )
    return result
