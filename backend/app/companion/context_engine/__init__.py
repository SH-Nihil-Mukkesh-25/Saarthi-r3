# Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
"""Context engine (Maga port, M1). `make_engine()` returns the process-wide engine.

Memory stays on her phone first; this server copy holds only what the phone syncs while the
`memory_family_share` consent is on (Tier B), plus turn memory in Maga mode (Tier C).
"""
from __future__ import annotations

from functools import cache

from .engine import Engine
from .lexicon import fold


@cache
def make_engine() -> Engine:
    return Engine()


__all__ = ["Engine", "make_engine", "fold"]
