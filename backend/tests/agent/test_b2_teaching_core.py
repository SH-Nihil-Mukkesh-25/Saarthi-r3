"""Failing tests first for B2a teaching layer: T1 why_text schema & zero-LLM synthesis."""
from __future__ import annotations

from unittest.mock import patch

import pytest

from app.agent.nodes.live_agent import get_live_agent_cache, live_agent_node
from app.agent.prompts.teaching import synthesize_why_text
from app.agent.schemas import GuideStepDirective, PostconditionPackage, StepSpec, TargetSpec
from app.agent.state import SessionState


@pytest.fixture(autouse=True)
def _clear_cache() -> None:
    get_live_agent_cache().clear()
    yield
    get_live_agent_cache().clear()


def test_t1_synthesize_why_text_is_short_and_localized() -> None:
    en = synthesize_why_text(action="tap", target_label="Settings", language="en")
    ta = synthesize_why_text(action="tap", target_label="Settings", language="ta")
    hi = synthesize_why_text(action="tap", target_label="Settings", language="hi")
    menu_why = synthesize_why_text(action="tap", target_label="More options", language="en")

    for txt in (en, ta, hi, menu_why):
        assert txt
        assert len(txt.split()) <= 12
    assert "menu" in menu_why.lower() or "options" in menu_why.lower()
    assert en != ta and en != hi


def test_t1_schemas_accept_optional_why_text() -> None:
    step = StepSpec(
        step_id="s1",
        instruction_key="open_settings",
        target_spec=TargetSpec(labels=["Settings"], package="com.whatsapp"),
        expected_after=PostconditionPackage(package="com.whatsapp"),
        speech_text="Tap Settings.",
        caption_text="Tap Settings",
        why_text="This opens settings so you can adjust text size.",
    )
    assert step.why_text and len(step.why_text.split()) <= 12

    directive = GuideStepDirective(
        snapshot_id="snap_1",
        step_id="s1",
        step_index=1,
        step_total=2,
        target_id="e1",
        speech_text="Tap Settings.",
        caption_text="Tap Settings",
        why_text="Opens app settings.",
    )
    assert directive.why_text == "Opens app settings."


@pytest.mark.asyncio
async def test_t1_live_agent_populates_why_text_with_zero_extra_llm_calls() -> None:
    snap = {
        "snapshot_id": "snap-teach",
        "package": "com.google.android.youtube",
        "elements": [
            {
                "id": "e1",
                "role": "button",
                "text": "Settings",
                "desc": "Settings",
                "region": "top_right",
                "clickable": True,
                "visible": True,
                "bounds_norm": [0.8, 0.05, 0.95, 0.12],
            },
            {
                "id": "e2",
                "role": "button",
                "text": "Back",
                "desc": "Back",
                "region": "top_left",
                "clickable": True,
                "visible": True,
                "bounds_norm": [0.02, 0.05, 0.15, 0.12],
            },
        ],
    }
    calls = 0

    async def _fake_model(prompt: str, timeout_seconds: float | None = None, *, tier: str = "fast"):
        nonlocal calls
        calls += 1
        return {
            "action": "tap",
            "element_id": "e1",
            "instruction": "Tap Settings",
            "why_text": "Opens video options like captions and speed.",
            "confidence": 0.92,
        }

    with patch("app.agent.nodes.live_agent.call_live_agent_model", side_effect=_fake_model):
        out = await live_agent_node(
            SessionState(
                session_id="teach-1",
                goal="Change video quality",
                snapshot=snap,
                live_agent_active=True,
            )
        )
    assert calls == 1
    assert out["directive"]["type"] == "GUIDE_STEP"
    assert out["directive"]["why_text"] == "Opens video options like captions and speed."
