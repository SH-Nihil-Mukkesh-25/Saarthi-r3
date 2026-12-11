# Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
"""Maga port F05: talk to Saarthi's turn pipeline from a terminal, as a senior would.

Runs the backend's intent and answer nodes in-process. By default the LLM is the offline stub
(no keys, no network), so it shows routing: intent class and the directive the phone would get.
--live uses the configured LLM client (keys from backend/.env); nothing else is called.

    python scripts/persona_chat.py --lang ta
    python scripts/persona_chat.py --say "Can I take two Dolo tablets tonight?"
"""

from __future__ import annotations

import argparse
import asyncio
import os
import sys
from pathlib import Path
from typing import Any

BACKEND = Path(__file__).resolve().parents[1] / "backend"
sys.path.insert(0, str(BACKEND))
os.environ.setdefault("DATABASE_URL", "sqlite+aiosqlite:///:memory:")
os.environ.setdefault("GROQ_API_KEY", "persona-placeholder")
os.environ.setdefault("JWT_SECRET", "persona-chat-local-secret-32chars!")
os.environ.setdefault("APP_ENV", "test")

LANGS = ("en", "ta", "hi", "ta_mixed")


async def turn(text: str, lang: str, n: int) -> dict[str, Any]:
    from app.agent.nodes.intent import answer_node, intent_node
    from app.agent.schemas import Preferences
    from app.agent.state import SessionState

    state = SessionState(
        session_id=f"persona_{n}",
        event_type="UTTERANCE",
        transcript=text,
        prefs=Preferences(language=lang),
    )
    out = await intent_node(state)
    if not out.get("directive") and out.get("intent_class"):
        follow = state.model_copy(update={"intent_class": out["intent_class"]})
        out = {**out, **(await answer_node(follow))}
    return out


def show(out: dict[str, Any]) -> str:
    d = out.get("directive") or {}
    said = d.get("caption_text") or d.get("tts_text") or d.get("text") or ""
    return f"[{out.get('intent_class', '?')} -> {d.get('type', '-')}] {said}".rstrip()


def setup(live: bool) -> None:
    if live:
        return
    from app.llm.factory import set_llm_client
    from app.llm.stub import StubGroqClient

    set_llm_client(StubGroqClient())


async def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--lang", choices=LANGS, default="en")
    ap.add_argument("--live", action="store_true", help="use the configured LLM, not the stub")
    ap.add_argument("--say", action="append", help="one utterance; repeatable; no prompt loop")
    args = ap.parse_args()
    setup(args.live)
    scripted = list(args.say or [])
    n = 0
    while True:
        if args.say:
            if not scripted:
                return 0
            text = scripted.pop(0)
            print(f"you> {text}")
        else:
            try:
                text = input("you> ").strip()
            except EOFError:
                return 0
        if text in {"", "/quit", "/exit"}:
            return 0
        n += 1
        print(f"saarthi> {show(await turn(text, args.lang, n))}")


if __name__ == "__main__":
    raise SystemExit(asyncio.run(main()))
