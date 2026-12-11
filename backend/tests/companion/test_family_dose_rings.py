"""Dose events from the phone drive the family dashboard rings (real-user test 2026-12-11)."""

from __future__ import annotations

import uuid
from datetime import UTC, date, datetime, timedelta

from fastapi.testclient import TestClient

from app.api.v1.family import _ring_status_today
from app.db.models import FamilyReminderRow
from app.main import app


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
    return created["family_id"], device, {"X-Caregiver-Token": claimed["caregiver_token"]}


def _send(client: TestClient, fam: str, device: dict[str, str], kind: str, key: str) -> None:
    r = client.post(
        f"/v1/family/{fam}/events",
        headers=device,
        json={
            "id": str(uuid.uuid4()),
            "ts": datetime.now(UTC).isoformat(),
            "kind": kind,
            "severity": "info",
            "summary_key": key,
            "params": {"dose_time": "08:00"},
        },
    )
    assert r.status_code == 201


def test_taken_dose_fills_its_ring_and_overview_status() -> None:
    with TestClient(app) as client:
        fam, device, cg = _paired(client)
        assert client.get(f"/v1/family/{fam}/day", headers=cg).json()["dose_rings"] == []

        _send(client, fam, device, "dose_snoozed", "med.dose.snoozed")
        _send(client, fam, device, "dose_taken", "med.dose.taken")

        day = client.get(f"/v1/family/{fam}/day", headers=cg).json()
        assert day["dose_rings"] == [
            {"label": "Medicine", "scheduled_hhmm": "08:00", "status": "taken"}
        ]
        assert day["members"][0]["dose_status"] == "taken"


def test_ring_from_an_earlier_day_is_due_again() -> None:
    today = date(2026, 12, 11)
    row = FamilyReminderRow(family_id="f", label="Medicine", scheduled_hhmm="08:00", status="taken")
    row.updated_at = datetime(2026, 12, 11, 3, 0, tzinfo=UTC)  # 08:30 IST, today
    assert _ring_status_today(row, today) == "taken"
    row.updated_at = row.updated_at - timedelta(days=1)
    assert _ring_status_today(row, today) == "due"
