"""Family Link L4: template brief and timeline from derived events only (EN/TA/HI)."""

from __future__ import annotations

import uuid
from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from fastapi.testclient import TestClient

from app.companion.family.brief import build_brief, skill_title
from app.main import app

NOW = datetime(2026, 12, 10, 18, 0, tzinfo=UTC)
SENTINEL = "SENTINEL_RAW_TEXT_7f3a"


def _ev(kind: str, hours_ago: float = 1, **params: Any) -> dict[str, Any]:
    return {"kind": kind, "ts": NOW - timedelta(hours=hours_ago), "params": params}


def test_brief_counts_doses_scams_and_learned_in_english() -> None:
    events = [
        _ev("dose_taken", label="BP tablet"),
        _ev("dose_taken", label="Sugar tablet"),
        _ev("missed_dose", label="Night tablet"),
        _ev("scam_flagged", scam_type="kyc"),
        _ev("task_done", skill_id="photos.share_to_whatsapp"),
    ]
    b = build_brief(events, lang="en", elder_name="Meera", now=NOW)
    assert b.summary == "Took 2 of 3 doses · 1 scam flagged · learned: Share photo to WhatsApp"
    assert b.learned_week == "What Meera learned this week: Share photo to WhatsApp"


@pytest.mark.parametrize("lang", ["ta", "hi"])
def test_brief_is_localised(lang: str) -> None:
    events = [_ev("dose_taken", label="x"), _ev("skill_learned", skill_id="wa.video_call")]
    b = build_brief(events, lang=lang, elder_name="M", now=NOW)
    assert "Took" not in b.summary
    assert skill_title("wa.video_call", lang) in b.summary


def test_brief_without_events_says_so_plainly() -> None:
    b = build_brief([], lang="en", elder_name="M", now=NOW)
    assert b.summary == "No doses logged yet"
    assert b.learned_week == "Nothing new learned this week yet"


def test_day_brief_only_counts_last_24h_and_week_learning_7_days() -> None:
    events = [
        _ev("dose_taken", hours_ago=30, label="old"),
        _ev("task_done", hours_ago=24 * 6, skill_id="sys.torch"),
        _ev("task_done", hours_ago=24 * 9, skill_id="sys.brightness"),
    ]
    b = build_brief(events, lang="en", elder_name="M", now=NOW)
    assert b.summary == "No doses logged yet"
    assert skill_title("sys.torch", "en") in b.learned_week
    assert skill_title("sys.brightness", "en") not in b.learned_week


def test_unknown_skill_id_never_renders_raw() -> None:
    b = build_brief([_ev("task_done", skill_id="zz.unknown")], lang="en", elder_name="M", now=NOW)
    assert "zz.unknown" not in b.summary


# ---- API -------------------------------------------------------------------------------


def _paired(client: TestClient) -> tuple[str, dict[str, str], dict[str, str]]:
    reg = client.post(
        "/v1/devices/register",
        json={"app_version": "0.1.0", "android_sdk": 31, "device_model": "R", "locale": "en-IN"},
    ).json()
    device = {"Authorization": f"Bearer {reg['device_token']}"}
    created = client.post(
        "/v1/family/pair/create",
        headers=device,
        json={"elder_name": "Meera", "consent_family_status": True},
    ).json()
    claimed = client.post(
        "/v1/family/pair/claim", json={"pairing_code": created["pairing_code"]}
    ).json()
    cg = {"X-Caregiver-Token": claimed["caregiver_token"]}
    client.post(
        f"/v1/family/{created['family_id']}/profile",
        headers=cg,
        json={"display_name": "Kavya", "relation": "daughter", "language": "ta"},
    )
    return created["family_id"], device, cg


def _phone_event(kind: str, **params: Any) -> dict[str, Any]:
    return {
        "id": str(uuid.uuid4()),
        "ts": datetime.now(UTC).isoformat(),
        "kind": kind,
        "severity": "info",
        "summary_key": f"family.{kind}",
        "params": params,
    }


def test_brief_endpoint_uses_caregiver_language_and_lists_skills() -> None:
    with TestClient(app) as client:
        fam, device, cg = _paired(client)
        client.post(f"/v1/family/{fam}/events", headers=device, json=_phone_event("dose_taken"))
        r = client.get(f"/v1/family/{fam}/brief", headers=cg).json()
        assert r["lang"] == "ta"
        assert "learned_week" in r
        skills = client.get(f"/v1/family/{fam}/skills", headers=cg).json()["skills"]
        assert len(skills) == 15
        assert all(set(s) == {"id", "title"} for s in skills)


def test_no_raw_text_reaches_any_family_read() -> None:
    with TestClient(app) as client:
        fam, device, cg = _paired(client)
        for params in (
            {"message": SENTINEL},
            {"text": SENTINEL},
            {"skill_id": SENTINEL},
            {"scam_type": SENTINEL},
        ):
            resp = client.post(
                f"/v1/family/{fam}/events",
                headers=device,
                json=_phone_event("scam_flagged", **params),
            )
            assert resp.status_code in (400, 422)
        for path in ("day", "brief", "events", "skills"):
            body = client.get(f"/v1/family/{fam}/{path}", headers=cg).text
            assert SENTINEL not in body, path


# ---- dashboard page (L4) -----------------------------------------------------------------

EVENT_KINDS = (
    "scam_flagged", "scam_high", "dose_taken", "dose_snoozed", "missed_dose", "red_flag",
    "task_sent", "task_accepted", "task_declined", "task_done", "read_done", "skill_learned",
    "pairing_connected", "consent_changed",
)


def _page() -> str:
    with TestClient(app) as client:
        return client.get("/family").text


def test_page_shows_brief_and_week_learning() -> None:
    html = _page()
    assert 'id="brief"' in html
    assert 'id="learnedWeek"' in html
    assert "/brief" in html
    assert "/skills" in html


def test_page_has_timeline_text_for_every_event_kind_in_three_languages() -> None:
    html = _page()
    start = html.index("const TL = {")
    block = html[start : html.index("};", start)]
    for lang in ("en:", "ta:", "hi:"):
        assert lang in block
    for kind in EVENT_KINDS:
        assert block.count(f"{kind}:") == 3, kind


def test_page_never_renders_server_values_as_html() -> None:
    html = _page()
    assert "innerHTML" not in html
    assert "insertAdjacentHTML" not in html
