"""S10: the /family page shows companion safety alerts from history and the live stream."""
from __future__ import annotations

import re

from fastapi.testclient import TestClient

from app.main import app


def _page() -> str:
    with TestClient(app) as client:
        resp = client.get("/family")
        assert resp.status_code == 200
        return resp.text


def test_family_page_has_safety_alerts_card_with_high_banner() -> None:
    html = _page()
    assert 'id="alerts"' in html
    assert 'id="highBanner"' in html
    assert 'role="alert"' in html


def test_family_page_reads_history_and_stream_with_header_auth() -> None:
    html = _page()
    assert "/events?limit=" in html
    assert "/stream" in html
    # EventSource cannot send headers; the page must use fetch with the caregiver header.
    assert "EventSource" not in html
    assert "X-Caregiver-Token" in html


def test_family_page_maps_every_scam_type_to_caregiver_text() -> None:
    html = _page()
    scam_types = ("otp", "kyc", "prize", "digital_arrest", "remote_access", "upi_collect",
                  "phishing_link")
    for t in scam_types:
        assert f"{t}:" in html


def test_alert_rows_are_rendered_as_text_not_html() -> None:
    html = _page()
    script = html.split("<script>", 1)[1]
    alerts_part = script.split("// --- timeline & alerts ---", 1)[1]
    assert "innerHTML" not in alerts_part
    assert re.search(r"textContent\s*=", alerts_part)


# ---- L5: live alerts with fallback, sound unlock, vibration ---------------------------------


def test_stream_falls_back_to_3s_polling_with_since() -> None:
    html = _page()
    assert "POLL_MS = 3000" in html
    assert "/events?since=" in html
    assert "seenIds" in html  # stream and poll never show an event twice


def test_sound_needs_one_tap_and_high_alerts_vibrate() -> None:
    html = _page()
    assert 'id="soundBtn"' in html
    assert "Turn on alert sound" in html
    assert "navigator.vibrate" in html
    for kind in ("scam_high", "missed_dose", "red_flag"):
        assert f"'{kind}'" in html.split("HIGH_KINDS", 1)[1].split(";", 1)[0]


def test_high_banner_can_be_dismissed() -> None:
    html = _page()
    assert 'id="bannerClose"' in html


# ---- Phase 5: medicine status from phone events ---------------------------------------------


def test_dose_lines_never_render_an_empty_label() -> None:
    html = _page()
    alerts = html.split("// --- timeline & alerts ---", 1)[1]
    # A phone-local reminder sends only dose_time; "Took ." must not happen.
    assert "Took {label}." not in alerts
    for kind in ("dose_taken", "dose_snoozed", "missed_dose"):
        assert re.search(kind + r": '[^']*\{dose\}", alerts), kind
    assert "p.dose_time" in alerts
    assert "med.dose.missed_unseen" in alerts


def test_medicine_card_lists_today_from_phone_events_as_text() -> None:
    html = _page()
    assert 'id="medToday"' in html
    alerts = html.split("// --- timeline & alerts ---", 1)[1]
    assert "function renderMedToday" in alerts
    med = alerts.split("function renderMedToday", 1)[1].split("\nfunction ", 1)[0]
    assert "innerHTML" not in med