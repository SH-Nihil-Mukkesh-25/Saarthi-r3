""""phone" in a senior's request usually means the device, not the dialer (real-user test, 2026-12-11).

The Learn lesson "Turn on phone flashlight" was routed to the Phone app's overflow menu.
"""
from __future__ import annotations

import pytest

from app.agent.intent_fidelity import phone_means_dialer, resolve_literal_package
from app.agent.nodes.intent import _match_installed_app_label

_APPS = [{"label": "Phone", "package": "com.samsung.android.dialer"}, {"label": "Clock"}]


@pytest.mark.parametrize(
    "text",
    ["Turn on phone flashlight", "Make my phone text bigger", "Make phone ringtone louder"],
)
def test_phone_as_device_does_not_pick_the_dialer(text: str) -> None:
    assert not phone_means_dialer(text.lower())
    assert resolve_literal_package(text) != "com.google.android.dialer"
    assert _match_installed_app_label(text, _APPS) is None


@pytest.mark.parametrize("text", ["open phone", "Open the Phone app", "phone", "in the dialer"])
def test_phone_as_app_still_picks_the_dialer(text: str) -> None:
    assert phone_means_dialer(text.lower())
