"""Maga port E19: the phone reports which setup steps are done; the family sees ticks."""

from __future__ import annotations

import asyncio

from fastapi.testclient import TestClient

from app.db.database import get_session_factory
from app.db.models import FamilyHouseholdRow
from app.main import app

ALL_OFF = {
    "accessibility": False,
    "overlay": False,
    "mic": False,
    "notifications": False,
    "voice_test": False,
}


def _device(client: TestClient) -> dict[str, str]:
    reg = client.post(
        "/v1/devices/register",
        json={"app_version": "0.1.0", "android_sdk": 31, "device_model": "R", "locale": "en-IN"},
    ).json()
    return {"Authorization": f"Bearer {reg['device_token']}"}


def _paired(client: TestClient) -> tuple[str, dict[str, str], dict[str, str]]:
    device = _device(client)
    created = client.post(
        "/v1/family/pair/create",
        headers=device,
        json={"elder_name": "Meera", "consent_family_status": True},
    ).json()
    claimed = client.post(
        "/v1/family/pair/claim", json={"pairing_code": created["pairing_code"]}
    ).json()
    return created["family_id"], device, {"X-Caregiver-Token": claimed["caregiver_token"]}


def test_report_then_family_sees_ticks() -> None:
    with TestClient(app) as client:
        fam, device, cg = _paired(client)
        empty = client.get(f"/v1/family/{fam}/setup", headers=cg)
        assert empty.status_code == 200
        assert empty.json() == {"steps": ALL_OFF, "updated_at": None}

        steps = {**ALL_OFF, "accessibility": True, "mic": True}
        sent = client.post("/v1/family/phone/setup", headers=device, json={"steps": steps})
        assert sent.status_code == 200

        got = client.get(f"/v1/family/{fam}/setup", headers=cg).json()
        assert got["steps"] == steps
        assert got["updated_at"] is not None


def test_wrong_household_is_403() -> None:
    with TestClient(app) as client:
        fam_a, _, _ = _paired(client)
        _, _, cg_b = _paired(client)
        assert client.get(f"/v1/family/{fam_a}/setup", headers=cg_b).status_code == 403
        assert client.get(f"/v1/family/{fam_a}/setup").status_code == 403


def test_phone_without_household_is_404() -> None:
    with TestClient(app) as client:
        device = _device(client)
        r = client.post("/v1/family/phone/setup", headers=device, json={"steps": ALL_OFF})
        assert r.status_code == 404


def test_phone_needs_device_token() -> None:
    with TestClient(app) as client:
        assert client.post("/v1/family/phone/setup", json={"steps": ALL_OFF}).status_code in (
            401,
            403,
        )


def test_unknown_or_missing_step_is_rejected() -> None:
    with TestClient(app) as client:
        _, device, _ = _paired(client)
        extra = {**ALL_OFF, "sms": True}
        assert (
            client.post("/v1/family/phone/setup", headers=device, json={"steps": extra}).status_code
            == 400
        )
        missing = {k: v for k, v in ALL_OFF.items() if k != "mic"}
        assert (
            client.post(
                "/v1/family/phone/setup", headers=device, json={"steps": missing}
            ).status_code
            == 400
        )
        text = {**ALL_OFF, "mic": "yes please"}
        assert (
            client.post("/v1/family/phone/setup", headers=device, json={"steps": text}).status_code
            == 400
        )


def test_revoke_clears_steps() -> None:
    with TestClient(app) as client:
        fam, device, cg = _paired(client)
        client.post(
            "/v1/family/phone/setup", headers=device, json={"steps": {**ALL_OFF, "mic": True}}
        )
        assert client.post("/v1/family/pair/revoke", headers=device).status_code == 200

        async def _steps() -> object:
            async with get_session_factory()() as db:
                return (await db.get(FamilyHouseholdRow, fam)).setup_steps

        assert asyncio.run(_steps()) is None
