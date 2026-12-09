"""Tests for P-5 blocker detection (6 blocker kinds) and P-6 scroll-loop hash cutoff."""
from __future__ import annotations

from unittest.mock import patch

import pytest

from app.agent.nodes.live_agent import get_live_agent_cache, live_agent_node
from app.agent.nodes.recover import recover_node
from app.agent.schemas import Plan, PostconditionPackage, ScreenSnapshot, StepSpec, TargetSpec
from app.agent.state import SessionState


@pytest.fixture(autouse=True)
def _clear_cache() -> None:
    get_live_agent_cache().clear()
    yield
    get_live_agent_cache().clear()


def _base_plan(pkg: str = "com.ubercab") -> dict:
    return Plan(
        plan_version=1,
        goal="Book a ride",
        app_package=pkg,
        steps=[
            StepSpec(
                step_id="s1",
                instruction_key="open_ride",
                target_spec=TargetSpec(labels=["Ride"], package=pkg),
                expected_after=PostconditionPackage(package=pkg),
                speech_text="Tap Ride",
                caption_text="Tap Ride",
                risk="none",
            )
        ],
        completion_check=PostconditionPackage(package=pkg),
    ).model_dump()


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("pkg", "elements", "expected_snippet"),
    [
        (
            "com.ubercab",
            [
                {
                    "id": "e1",
                    "role": "text",
                    "text": "How was your trip with Ramesh?",
                    "region": "middle_center",
                    "clickable": False,
                    "visible": True,
                    "bounds_norm": [0.1, 0.3, 0.9, 0.4],
                },
                {
                    "id": "e2",
                    "role": "button",
                    "text": "Skip",
                    "region": "bottom_center",
                    "clickable": True,
                    "visible": True,
                    "bounds_norm": [0.2, 0.7, 0.8, 0.8],
                },
            ],
            "Skip",
        ),
        (
            "com.whatsapp",
            [
                {
                    "id": "e1",
                    "role": "text",
                    "text": "Update available: New version ready",
                    "region": "middle_center",
                    "clickable": False,
                    "visible": True,
                    "bounds_norm": [0.1, 0.3, 0.9, 0.4],
                },
                {
                    "id": "e2",
                    "role": "button",
                    "text": "Later",
                    "region": "bottom_center",
                    "clickable": True,
                    "visible": True,
                    "bounds_norm": [0.2, 0.7, 0.8, 0.8],
                },
            ],
            "Later",
        ),
        (
            "com.ubercab",
            [
                {
                    "id": "e1",
                    "role": "image_button",
                    "text": None,
                    "desc": "Close PiP window",
                    "view_id": "com.google.android.youtube:id/pip_close",
                    "region": "top_right",
                    "clickable": True,
                    "visible": True,
                    "bounds_norm": [0.85, 0.08, 0.96, 0.16],
                },
            ],
            "video",
        ),
        (
            "com.ubercab",
            [
                {
                    "id": "e1",
                    "role": "text",
                    "text": "Incoming WhatsApp notification banner",
                    "view_id": "com.android.systemui:id/heads_up_banner",
                    "region": "top_center",
                    "clickable": True,
                    "visible": True,
                    "bounds_norm": [0.04, 0.02, 0.96, 0.14],
                },
            ],
            "notification",
        ),
        (
            "com.android.systemui",
            [
                {
                    "id": "e1",
                    "role": "button",
                    "text": "Clear all",
                    "view_id": "com.android.systemui:id/dismiss_text",
                    "region": "bottom_right",
                    "clickable": True,
                    "visible": True,
                    "bounds_norm": [0.7, 0.85, 0.95, 0.92],
                },
            ],
            "notification",
        ),
        (
            "com.google.android.permissioncontroller",
            [
                {
                    "id": "e1",
                    "role": "text",
                    "text": "Allow App to access your location?",
                    "region": "middle_center",
                    "clickable": False,
                    "visible": True,
                    "bounds_norm": [0.1, 0.4, 0.9, 0.5],
                },
                {
                    "id": "e2",
                    "role": "button",
                    "text": "While using the app",
                    "region": "middle_center",
                    "clickable": True,
                    "visible": True,
                    "bounds_norm": [0.1, 0.55, 0.9, 0.65],
                },
            ],
            "While using the app",
        ),
    ],
)
async def test_p5_recover_detects_all_six_blocker_kinds(
    pkg: str,
    elements: list[dict],
    expected_snippet: str,
) -> None:
    snap = ScreenSnapshot.model_validate(
        {
            "snapshot_id": "snap-blocker",
            "package": pkg,
            "elements": elements,
        }
    ).model_dump()
    out = await recover_node(
        SessionState(
            session_id="blk-1",
            snapshot=snap,
            plan=_base_plan("com.ubercab" if pkg != "com.whatsapp" else "com.whatsapp"),
        )
    )
    directive = out["directive"]
    assert directive["type"] in ("GUIDE_STEP", "SPEAK", "ASK")
    combined = f"{directive['speech_text']} {directive['caption_text']}".lower()
    assert expected_snippet.lower() in combined


@pytest.mark.asyncio
async def test_p6_live_agent_stops_scroll_loop_on_identical_hash() -> None:
    snap = {
        "snapshot_id": "snap-scroll",
        "package": "com.example.settings",
        "can_scroll_down": True,
        "elements": [
            {
                "id": "e1",
                "role": "button",
                "text": "Network & internet",
                "region": "top_center",
                "clickable": True,
                "scrollable": True,
                "visible": True,
                "bounds_norm": [0.1, 0.2, 0.9, 0.3],
            },
            {
                "id": "e2",
                "role": "button",
                "text": "Battery",
                "region": "middle_center",
                "clickable": True,
                "scrollable": False,
                "visible": True,
                "bounds_norm": [0.1, 0.4, 0.9, 0.5],
            },
        ],
    }

    async def _always_scroll(
        prompt: str,
        timeout_seconds: float | None = None,
        *,
        tier: str = "fast",
    ):
        return {
            "action": "scroll_down",
            "element_id": None,
            "instruction": "Scroll down to see more",
            "confidence": 0.9,
        }

    with patch("app.agent.nodes.live_agent.call_live_agent_model", side_effect=_always_scroll):
        s1 = await live_agent_node(
            SessionState(
                session_id="scr-1",
                goal="Find Developer options",
                snapshot=snap,
                live_agent_active=True,
                steps_done=["scroll_down::Scroll down", "scroll_down::Scroll down"],
                last_guided_page_key="unused",
            )
        )
    # After repeated scroll_down without advancing, stop scrolling and ask user
    assert s1["directive"]["type"] == "ASK"
