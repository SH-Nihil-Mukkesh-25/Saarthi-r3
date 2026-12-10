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
