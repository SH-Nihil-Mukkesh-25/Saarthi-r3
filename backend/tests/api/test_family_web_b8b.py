"""Failing-first test for B8b: privacy-first /family HTML dashboard page."""
from __future__ import annotations

from fastapi.testclient import TestClient

from app.main import app


def test_b8b_family_html_dashboard_renders_seeded_household_and_privacy_banner() -> None:
    with TestClient(app) as client:
        resp = client.get("/family")
        assert resp.status_code == 200
        assert "text/html" in resp.headers.get("content-type", "")
        html = resp.text
        assert "Meena" in html and "Sundar" in html and "Karthik" in html
        assert "Remind now" in html
        assert "no transcripts" in html.lower() or "never shared" in html.lower()
