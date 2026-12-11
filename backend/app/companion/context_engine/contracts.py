# Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
"""The engine's pack types (Maga's core.contracts) and its latency hook, on Saarthi's logger."""
from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any

from app.core.logging import get_logger

log = get_logger(__name__)


@dataclass
class ContextItem:
    text: str
    kind: str  # "person" | "routine" | "preference" | "episode" | "fact" | ...
    source: str  # id of the node/edge/chunk it came from
    score: float


@dataclass
class ContextPack:
    items: list[ContextItem] = field(default_factory=list)
    tokens: int = 0
    ms: float = 0.0
    # Set by the engine after assembly: (owner, fact id) per item, a debug dict, reasons, skipped count.
    ids: list[tuple[str, int | None]] = field(default_factory=list)
    trace: dict[str, Any] = field(default_factory=dict)
    whys: list[str] = field(default_factory=list)
    skipped: int = 0

    def render(self) -> str:
        return "\n".join(f"- [{i.kind}] {i.text}" for i in self.items)


def mark(session: str, stage: str, ms: float, **extra: Any) -> None:
    """Maga's latency mark. Saarthi logs stage timings; never the query or fact text."""
    safe = {k: v for k, v in extra.items() if k not in ("query", "text")}
    log.debug("context_stage", session=session, stage=stage, ms=round(ms, 2), **safe)
