"""E12: daily letters, one stored per household per finished day, rendered from templates."""

from __future__ import annotations

import asyncio
import uuid
from datetime import UTC, date, datetime, timedelta

from fastapi.testclient import TestClient
from sqlalchemy import func, select

from app.companion.family.letters import IST, letter_day_ready
from app.db.database import get_session_factory
from app.db.models import FamilyLetterRow
from app.main import app
from tests.companion.test_family_link import _claim_by_code, _create, _register


def _event(kind: str, ts: datetime, **params: object) -> dict[str, object]:
    keys = {
        "dose_taken": "medicine.dose.taken",
        "missed_dose": "medicine.dose.missed",
        "scam_flagged": "scam.flagged",
    }
    return {
        "id": str(uuid.uuid4()),
        "ts": ts.isoformat(),
        "kind": kind,
        "severity": "info" if kind == "dose_taken" else "warn",
        "summary_key": keys[kind],
        "params": params,
    }


def _noon_ist(days_ago: int) -> datetime:
    d = datetime.now(IST).date() - timedelta(days=days_ago)
    return datetime(d.year, d.month, d.day, 12, 0, tzinfo=IST).astimezone(UTC)


def _household(client: TestClient) -> tuple[str, dict[str, str], dict[str, str]]:
    device = _register(client)
    claimed = _claim_by_code(client, _create(client, device)["pairing_code"])
    return claimed["family_id"], device, {"X-Caregiver-Token": claimed["caregiver_token"]}


def _post(client: TestClient, fam: str, device: dict[str, str], ev: dict[str, object]) -> None:
    resp = client.post(f"/v1/family/{fam}/events", headers=device, json=ev)
    assert resp.status_code == 201, resp.text


def _letter_rows(fam: str) -> int:
    async def count() -> int:
        async with get_session_factory()() as db:
            q = select(func.count()).select_from(FamilyLetterRow)
            return int((await db.execute(q.where(FamilyLetterRow.family_id == fam))).scalar_one())

    return asyncio.run(count())


def test_a_day_is_stored_only_once_it_is_a_full_day_old() -> None:
    now = datetime(2026, 12, 11, 10, 0, tzinfo=IST)
    assert letter_day_ready(date(2026, 12, 9), now)
    assert not letter_day_ready(date(2026, 12, 10), now)  # yesterday: late events may still come
    assert not letter_day_ready(date(2026, 12, 11), now)


def test_letters_list_finished_days_newest_first_with_counts() -> None:
    with TestClient(app) as client:
        fam, device, cg = _household(client)
        _post(client, fam, device, _event("dose_taken", _noon_ist(3), label="BP"))
        _post(client, fam, device, _event("missed_dose", _noon_ist(3), label="BP"))
        _post(client, fam, device, _event("dose_taken", _noon_ist(2), label="BP"))
        _post(client, fam, device, _event("scam_flagged", _noon_ist(2), source="sms"))
        resp = client.get(f"/v1/family/{fam}/letters", headers=cg)
        assert resp.status_code == 200, resp.text
        letters = resp.json()["letters"]
        assert [le["day"] for le in letters] == [
            (datetime.now(IST).date() - timedelta(days=n)).isoformat() for n in (2, 3)
        ]
        assert letters[0]["summary"] == "Took 1 of 1 doses · 1 scam flagged"
        assert letters[1]["summary"] == "Took 1 of 2 doses"


def test_letters_are_stored_once_and_render_in_the_asked_language() -> None:
    with TestClient(app) as client:
        fam, device, cg = _household(client)
        _post(client, fam, device, _event("dose_taken", _noon_ist(4), label="BP"))
        client.get(f"/v1/family/{fam}/letters", headers=cg)
        client.get(f"/v1/family/{fam}/letters", headers=cg)
        assert _letter_rows(fam) == 1
        ta = client.get(f"/v1/family/{fam}/letters?lang=ta", headers=cg).json()["letters"]
        assert ta[0]["summary"] == "1 மருந்துகளில் 1 எடுத்தார்"


def test_letters_never_carry_labels_or_free_text() -> None:
    with TestClient(app) as client:
        fam, device, cg = _household(client)
        _post(client, fam, device, _event("dose_taken", _noon_ist(3), label="Metformin"))
        resp = client.get(f"/v1/family/{fam}/letters", headers=cg)
        assert "Metformin" not in resp.text


def test_letters_need_a_caregiver_token_and_revoke_deletes_them() -> None:
    with TestClient(app) as client:
        fam, device, cg = _household(client)
        _post(client, fam, device, _event("dose_taken", _noon_ist(3), label="BP"))
        assert client.get(f"/v1/family/{fam}/letters").status_code == 403
        client.get(f"/v1/family/{fam}/letters", headers=cg)
        assert _letter_rows(fam) == 1
        assert client.post("/v1/family/pair/revoke", headers=device).status_code == 200
        assert _letter_rows(fam) == 0
