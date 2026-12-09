"""A state-change request ("turn on Wi-Fi") must not be answered by the open-Settings shortcut.

Device baseline 2026-12-09 (docs/evals/device_runs/baseline_2026-12-09.md, J1): the shortcut
returned one step whose target label was "Settings", so the phone boxed the Settings page title
and never reached the Wi-Fi switch. The local recipe must be used instead, in the user's language.
"""

from __future__ import annotations

import pytest

from app.agent.nodes.plan import plan_node
from app.agent.state import Preferences, SessionState


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("lang", "transcript"),
    [
        ("en", "Turn on Wi-Fi"),
        ("ta", "வைஃபை ஆன் பண்ணு"),
        ("hi", "वाई-फाई चालू करो"),
    ],
)
async def test_wifi_on_uses_local_recipe_not_settings_shortcut(lang: str, transcript: str) -> None:
    out = await plan_node(
        SessionState(
            session_id=f"s_wifi_{lang}",
            install_id="i1",
            prefs=Preferences(language=lang),
            transcript=transcript,
            app="Settings",
        )
    )
    assert out["plan_layer"] == "recipe"
    assert out["gemini_calls"] == 0
    steps = out["plan"]["steps"]
    assert len(steps) >= 3
    # MIUI names the Wi-Fi row and switch "WLAN".
    labels = {label for st in steps for label in st["target_spec"]["labels"]}
    assert "WLAN" in labels
    # Every step has an instruction in the user's language (the phone shows instructions[lang]).
    for st in steps:
        assert st["instructions"].get(lang), st["step_id"]


@pytest.mark.asyncio
async def test_open_settings_page_still_uses_shortcut_with_localized_instruction() -> None:
    out = await plan_node(
        SessionState(
            session_id="s_bt_open",
            install_id="i1",
            prefs=Preferences(language="hi"),
            transcript="open bluetooth settings",
            app="Settings",
            goal="open bluetooth settings",
        )
    )
    assert out["plan_layer"] == "device_shortcut"
    step = out["plan"]["steps"][0]
    assert step["instructions"]["hi"]
    assert step["instructions"]["hi"] != step["instructions"]["en"]
