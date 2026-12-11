"""Maga port F05: the terminal persona harness answers through the real intent node (stub LLM)."""

from __future__ import annotations

import asyncio
import importlib.util
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[2] / "scripts" / "persona_chat.py"


def _load():
    spec = importlib.util.spec_from_file_location("persona_chat", SCRIPT)
    assert spec and spec.loader
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def test_health_question_is_routed_out_of_scope_with_the_stub() -> None:
    pc = _load()
    pc.setup(live=False)
    out = asyncio.run(pc.turn("Can I take two Dolo tablets tonight?", "en", 1))
    line = pc.show(out)
    assert line.startswith("[out_of_scope -> ASK]")
    assert "doctor" in line.lower()


def test_show_handles_an_empty_result() -> None:
    assert _load().show({}) == "[? -> -]"
