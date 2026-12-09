"""Tests for b1d Route Memory same-install 0-LLM reuse, label extraction, and m5 AssistSpec."""
from __future__ import annotations

import pytest

from app.agent.schemas import AssistSpec
from app.api.v1.sessions import _extract_step_target_label
from app.db.database import get_session_factory
from app.nav.memory import record_completed_task, search_task_memory, task_memory_to_plan


@pytest.mark.asyncio
async def test_route_memory_same_install_reuses_learned_route_before_crowd_promotion() -> None:
    async with get_session_factory()() as db:
        saved = await record_completed_task(
            db,
            install_id="inst_elder_1",
            consent_trace=True,
            package="com.google.android.youtube",
            goal="Turn on video captions",
            steps=[
                {
                    "from_signature": "sig_1",
                    "to_signature": "sig_2",
                    "selector_key": "e2",
                    "target_label": "Settings",
                    "action": "tap",
                    "caption_text": "Tap Settings",
                },
                {
                    "from_signature": "sig_2",
                    "to_signature": "sig_3",
                    "selector_key": "e4",
                    "target_label": "Captions",
                    "action": "tap",
                    "caption_text": "Tap Captions",
                },
            ],
        )
        await db.commit()
        assert saved is not None
        assert saved.status == "candidate"

        # Different install should NOT see unpromoted candidate yet
        other_hits = await search_task_memory(
            db,
            query="Turn on video captions",
            app_package="com.google.android.youtube",
            install_id="inst_other_99",
        )
        assert other_hits == []

        # Same install DOES get instant 0-LLM route memory reuse with semantic labels
        same_hits = await search_task_memory(
            db,
            query="Turn on video captions",
            app_package="com.google.android.youtube",
            install_id="inst_elder_1",
        )
        assert len(same_hits) == 1
        plan = task_memory_to_plan(same_hits[0], current_package="com.google.android.youtube")
        assert plan.steps[0].target_spec.labels == ["Settings"]
        assert plan.steps[1].target_spec.labels == ["Captions"]


def test_extract_step_target_label_avoids_ephemeral_snapshot_ids() -> None:
    assert _extract_step_target_label("e2", "Tap Playback speed") == "Playback speed"
    assert _extract_step_target_label("e11", "Select Dark theme") == "Dark theme"
    assert _extract_step_target_label("com.wa:id/menu", "Tap Menu") == "com.wa:id/menu"


def test_m5_assist_spec_supports_safe_intent_shortcuts() -> None:
    alarm = AssistSpec(type="OPEN_ALARM", action="OPEN_ALARM:07:30")
    dialer = AssistSpec(type="PREFILL_DIALER", action="PREFILL_DIALER:+919876543210")
    wifi = AssistSpec(type="OPEN_SETTINGS", action="OPEN_WIFI")
    assert alarm.type == "OPEN_ALARM"
    assert dialer.type == "PREFILL_DIALER"
    assert wifi.type == "OPEN_SETTINGS"
