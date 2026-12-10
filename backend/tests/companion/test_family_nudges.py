"""E22: nudges, each built by a fixed rule and citing the event rows it came from."""

from __future__ import annotations

import uuid
from datetime import UTC, datetime, timedelta

from fastapi.testclient import TestClient

from app.companion.family.nudges import build_nudges
from app.main import app
from tests.companion.test_family_letters import _household, _post

NOW = datetime(2026, 12, 11, 9, 0, tzinfo=UTC)


def _row(kind: str, hours_ago: float, **params: object) -> dict[str, object]:
    return {
        "id": str(uuid.uuid4()),
        "kind": kind,
        "ts": NOW - timedelta(hours=hours_ago),
        "params": params,
    }


def _kinds(nudges: list[dict[str, object]]) -> list[object]:
    return [n["kind"] for n in nudges]


def test_no_events_no_nudges() -> None:
    assert build_nudges([], lang="en", now=NOW) == []


def test_same_medicine_missed_twice_in_a_week() -> None:
    rows = [_row("missed_dose", 30, label="BP"), _row("missed_dose", 80, label="BP")]
    nudges = build_nudges(rows, lang="en", now=NOW)
    assert _kinds(nudges) == ["missed_repeat"]
    assert nudges[0]["text"] == "BP was missed 2 times this week."
    assert sorted(e["id"] for e in nudges[0]["evidence"]) == sorted(r["id"] for r in rows)


def test_one_miss_or_misses_of_different_medicines_do_not_nudge() -> None:
    rows = [_row("missed_dose", 30, label="BP"), _row("missed_dose", 40, label="Sugar")]
    assert build_nudges(rows, lang="en", now=NOW) == []


def test_old_events_are_ignored() -> None:
    rows = [_row("missed_dose", 24 * 8, label="BP"), _row("missed_dose", 24 * 9, label="BP")]
    assert build_nudges(rows, lang="en", now=NOW) == []


def test_red_flag_comes_first() -> None:
    rows = [
        _row("scam_flagged", 5, source="sms"),
        _row("scam_flagged", 6, source="sms"),
        _row("red_flag", 10),
    ]
    assert _kinds(build_nudges(rows, lang="en", now=NOW)) == ["red_flag", "scams_week"]


def test_quiet_phone_after_activity() -> None:
    rows = [_row("dose_taken", 80, label="BP")]
    nudges = build_nudges(rows, lang="en", now=NOW)
    assert _kinds(nudges) == ["quiet"]
    assert nudges[0]["evidence"][0]["id"] == rows[0]["id"]


def test_declined_lessons_twice() -> None:
    rows = [_row("task_declined", 3, task_id="t1"), _row("task_declined", 5, task_id="t2")]
    assert _kinds(build_nudges(rows, lang="en", now=NOW)) == ["lessons_declined"]


def test_every_language_has_every_nudge_text() -> None:
    rows = [
        _row("missed_dose", 30, label="BP"),
        _row("missed_dose", 31, label="BP"),
        _row("red_flag", 2),
        _row("scam_flagged", 3, source="sms"),
        _row("scam_flagged", 4, source="sms"),
        _row("task_declined", 3, task_id="t1"),
        _row("task_declined", 5, task_id="t2"),
    ]
    for lang in ("en", "ta", "hi"):
        nudges = build_nudges(rows, lang=lang, now=NOW)
        assert len(nudges) == 4
        assert all(n["text"] and "{" not in str(n["text"]) for n in nudges)


def test_route_needs_token_and_cites_rows() -> None:
    from tests.companion.test_family_letters import _event, _noon_ist

    with TestClient(app) as client:
        fam, device, cg = _household(client)
        assert client.get(f"/v1/family/{fam}/nudges").status_code == 403
        for days in (1, 2):
            _post(client, fam, device, _event("missed_dose", _noon_ist(days), label="BP"))
        resp = client.get(f"/v1/family/{fam}/nudges", headers=cg)
        assert resp.status_code == 200, resp.text
        nudges = resp.json()["nudges"]
        assert [n["kind"] for n in nudges] == ["missed_repeat"]
        assert len(nudges[0]["evidence"]) == 2
        assert set(nudges[0]["evidence"][0]) == {"id", "kind", "ts"}
