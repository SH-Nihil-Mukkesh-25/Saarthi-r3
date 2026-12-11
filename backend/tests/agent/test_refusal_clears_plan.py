"""A refused or non-task utterance must drop the previous task's plan (real-user test, 2026-12-11).

Before the fix, asking "Someone called from bank asking my OTP" right after a Bluetooth task
returned the refusal text together with the old Bluetooth plan, and the phone started guiding.
"""
from __future__ import annotations

from unittest.mock import AsyncMock, patch

import pytest

from app.agent.nodes.intent import intent_node
from app.agent.prompts.scam_guard import ScamVerdict
from app.agent.state import SessionState

_OLD_PLAN = {
    "recipe_id": "settings.bluetooth",
    "goal": "Turn on Bluetooth",
    "app_package": "com.android.settings",
    "steps": [],
    "completion_check": {},
}


def _not_scam() -> AsyncMock:
    verdict = ScamVerdict(
        is_scam=False, category="", reason="", speech_text="", caption_text=""
    )
    return AsyncMock(return_value=verdict)


@pytest.mark.asyncio
async def test_otp_refusal_drops_previous_plan_and_warns() -> None:
    state = SessionState(
        transcript="Someone called from bank asking my OTP to unblock account. Should I give it",
        plan=_OLD_PLAN,
        high_level_plan=["Tap Connections", "Tap Bluetooth"],
        current_step=1,
        app="Settings",
    )
    with patch("app.agent.nodes.intent.assess_scam_text_with_llm", new=_not_scam()):
        out = await intent_node(state)

    assert out["intent_class"] == "unsupported_sensitive"
    assert out["plan"] is None
    assert out["high_level_plan"] == []
    assert out["current_step"] == 0
    assert "Never share your OTP" in out["directive"]["caption_text"]


@pytest.mark.asyncio
async def test_yes_keeps_the_pending_plan() -> None:
    state = SessionState(transcript="yes", high_level_plan=["Tap Connections"])
    out = await intent_node(state)

    assert out.get("control_command") == "YES"
    assert "high_level_plan" not in out
