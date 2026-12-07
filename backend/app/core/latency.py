"""Text-free JSONL stage latency telemetry."""
from __future__ import annotations

import json
import threading
from datetime import UTC, datetime
from pathlib import Path
from typing import Any

from app.core.config import get_settings
from app.core.logging import get_logger

log = get_logger(__name__)
_WRITE_LOCK = threading.Lock()


def record_stage_latency(
    stage: str,
    ms: float,
    *,
    session_id: str | None = None,
    model: str | None = None,
    provider: str | None = None,
    plan_layer: str | None = None,
    outcome: str | None = None,
    log_path: str | Path | None = None,
) -> None:
    """Append a strictly text-free latency sample to the configured JSONL log."""
    target = Path(log_path) if log_path is not None else Path(get_settings().latency_log_path)
    entry: dict[str, Any] = {
        "ts": datetime.now(UTC).isoformat(),
        "stage": str(stage),
        "ms": round(max(0.0, float(ms)), 2),
    }
    if session_id:
        entry["session_id"] = str(session_id)
    if model:
        entry["model"] = str(model)
    if provider:
        entry["provider"] = str(provider)
    if plan_layer:
        entry["plan_layer"] = str(plan_layer)
    if outcome:
        entry["outcome"] = str(outcome)

    line = json.dumps(entry, separators=(",", ":")) + "\n"
    try:
        with _WRITE_LOCK:
            target.parent.mkdir(parents=True, exist_ok=True)
            with target.open("a", encoding="utf-8") as fh:
                fh.write(line)
    except OSError as exc:
        log.warning("latency_log_write_failed", error=type(exc).__name__)
