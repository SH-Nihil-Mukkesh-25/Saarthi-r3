"""Cloud vision selection: policy → image check → budget → provider → strict response validation.

The model may only name one of the submitted candidate ids (or none). Anything else — malformed
JSON, an unknown id, coordinates — is an abstention. Image bytes live only for this call.
Logs carry ids/counts/reasons only: never the image, labels, goal or model text.
"""

from __future__ import annotations

import json
import time
from typing import Any

from sqlalchemy.ext.asyncio import AsyncSession

from app.agent.prompts.sanitization import UNTRUSTED_DATA_RULE, wrap_untrusted_ui_block
from app.core.config import get_settings
from app.core.latency import record_stage_latency
from app.core.logging import get_logger
from app.llm.groq import strip_json_fences
from app.vision import budget, policy
from app.vision.provider import VisionProviderError, get_vision_provider
from app.vision.schemas import VisionSelectRequest, VisionSelectResponse

log = get_logger(__name__)

_COORD_KEYS = {"x", "y", "bbox", "box", "bounds", "coordinates", "point", "x1", "y1", "x2", "y2"}


def _has_coord_key(obj: Any) -> bool:
    """True when any dict (top-level or nested) contains a forbidden coordinate key."""
    if isinstance(obj, dict):
        for k, v in obj.items():
            if str(k).lower() in _COORD_KEYS or _has_coord_key(v):
                return True
    elif isinstance(obj, list):
        return any(_has_coord_key(item) for item in obj)
    return False


def build_prompt(req: VisionSelectRequest) -> str:
    lines = [
        (
            f"[{c.mark}] id={c.id} kind={c.kind} "
            f"label={json.dumps(c.label or '(none)', ensure_ascii=False)}"
        )
        for c in sorted(req.candidates, key=lambda c: c.mark)
    ]
    return (
        "You help an elderly person find ONE control on their phone screen. "
        "They will tap it themselves.\n"
        f"{UNTRUSTED_DATA_RULE}\n"
        "The image is a partly blurred crop of the screen; "
        "numbered boxes mark the candidates listed below.\n"
        f"Step target: {req.goal}\n"
        f"{wrap_untrusted_ui_block(chr(10).join(lines))}\n"
        "Answer with JSON only: "
        '{"candidate_id": "<one id from the list>" or null, "confidence": 0..1}.\n'
        "Use null when no box clearly matches. Never give coordinates. Never invent an id."
    )


def parse_selection(text: str, submitted: set[str]) -> tuple[str | None, float | None, str]:
    """(candidate_id, confidence, reason). candidate_id is None unless it is one of [submitted]."""
    try:
        data: Any = json.loads(strip_json_fences(text))
    except (ValueError, TypeError):
        return None, None, "malformed_response"
    if not isinstance(data, dict) or "candidate_id" not in data:
        return None, None, "malformed_response"
    if _has_coord_key(data):
        return None, None, "coordinates_present"
    cid = data.get("candidate_id")
    conf_raw = data.get("confidence")
    conf = (
        float(conf_raw)
        if isinstance(conf_raw, int | float) and not isinstance(conf_raw, bool)
        else None
    )
    if conf is not None:
        conf = min(1.0, max(0.0, conf))
    if cid is None:
        return None, None, "model_abstained"
    if not isinstance(cid, str) or cid not in submitted:
        return None, None, "unknown_candidate"
    return cid, conf, "selected"


async def select(
    db: AsyncSession, install_id: str, session_id: str, req: VisionSelectRequest
) -> VisionSelectResponse:
    settings = get_settings()
    started = time.perf_counter()

    def done(
        status: str, reason: str, cid: str | None = None, conf: float | None = None
    ) -> VisionSelectResponse:
        ms = (time.perf_counter() - started) * 1000
        record_stage_latency(
            "vision_select", ms, session_id=session_id, outcome=f"{status}:{reason}"
        )
        log.info(
            "vision_select",
            install_id=install_id,
            status=status,
            reason=reason,
            candidates=len(req.candidates),
            ms=round(ms, 1),
        )
        return VisionSelectResponse(
            status=status,  # type: ignore[arg-type]
            candidate_id=cid,
            selection_confidence=conf,
            reason=reason,
            observation_id=req.observation_id,
        )

    refusal = await policy.request_refusal(db, install_id, req, settings)
    if refusal is not None:
        return done("refused", refusal)
    image = policy.check_image(req.image_jpeg_base64, req.image_width, req.image_height, settings)
    if image.refusal is not None or image.jpeg is None:
        return done("refused", image.refusal or "image_invalid")

    try:
        day = await budget.reserve(db, install_id, req.task_key, settings)
    except budget.BudgetExceededError as exc:
        return done("refused", f"budget_exhausted_{exc.scope}")

    provider = get_vision_provider()
    ids = [c.id for c in req.candidates]
    jpeg = image.jpeg
    try:
        reply = await provider.complete(build_prompt(req), jpeg, ids)
    except VisionProviderError as exc:
        await budget.record_outcome(
            db,
            install_id,
            req.task_key,
            day,
            settings,
            failed=True,
            input_tokens=0,
            output_tokens=0,
        )
        return done("abstain", exc.reason)
    finally:
        del jpeg  # never kept past the call

    cost = await budget.record_outcome(
        db,
        install_id,
        req.task_key,
        day,
        settings,
        failed=False,
        input_tokens=reply.input_tokens,
        output_tokens=reply.output_tokens,
    )
    log.info(
        "vision_usage",
        install_id=install_id,
        provider=provider.name,
        model=reply.model,
        input_tokens=reply.input_tokens,
        output_tokens=reply.output_tokens,
        est_cost_micro_usd=cost,
    )
    cid, conf, reason = parse_selection(reply.text, set(ids))
    if cid is None:
        return done("abstain", reason)
    return done("selected", reason, cid, conf)
