"""Family Link (prompt 02): pair by QR URL, caregiver profile, connected notice on the phone."""

from __future__ import annotations

from fastapi.testclient import TestClient

from app.companion.family.core import claim_limiter
from app.main import app


def _register(client: TestClient) -> dict[str, str]:
    reg = client.post(
        "/v1/devices/register",
        json={
            "app_version": "0.1.0",
            "android_sdk": 31,
            "device_model": "Redmi",
            "locale": "en-IN",
        },
    )
    assert reg.status_code == 201
    return {"Authorization": f"Bearer {reg.json()['device_token']}"}


def _create(client: TestClient, headers: dict[str, str]) -> dict[str, str]:
    resp = client.post(
        "/v1/family/pair/create",
        headers=headers,
        json={"elder_name": "Meena", "consent_family_status": True},
    )
    assert resp.status_code == 201
    return resp.json()


def _claim_by_code(client: TestClient, code: str) -> dict[str, str]:
    resp = client.post("/v1/family/pair/claim", json={"pairing_code": code})
    assert resp.status_code == 200, resp.text
    return resp.json()


def test_pair_page_is_served_for_qr_url() -> None:
    with TestClient(app) as client:
        resp = client.get("/family/pair?code=123456")
        assert resp.status_code == 200
        assert "pair/claim" in resp.text


def test_claim_with_code_only_returns_token_for_that_household() -> None:
    with TestClient(app) as client:
        created = _create(client, _register(client))
        claimed = _claim_by_code(client, created["pairing_code"])
        assert claimed["family_id"] == created["family_id"]
        assert claimed["caregiver_token"].startswith("cg_")
        # The code works once.
        again = client.post("/v1/family/pair/claim", json={"pairing_code": created["pairing_code"]})
        assert again.status_code == 403


def test_wrong_code_is_rejected_and_attempts_are_limited() -> None:
    with TestClient(app) as client:
        statuses = [
            client.post(
                "/v1/family/pair/claim",
                json={"pairing_code": "000000"},
            ).status_code
            for _ in range(12)
        ]
        claim_limiter.reset()
        assert statuses[0] == 403
        assert statuses[-1] == 429


def test_profile_sets_name_relation_language_and_notifies_phone_once() -> None:
    with TestClient(app) as client:
        device = _register(client)
        created = _create(client, device)
        claimed = _claim_by_code(client, created["pairing_code"])
        fam = claimed["family_id"]
        cg = {"X-Caregiver-Token": claimed["caregiver_token"]}

        resp = client.post(
            f"/v1/family/{fam}/profile",
            headers=cg,
            json={"display_name": "Kavya", "relation": "daughter", "language": "ta"},
        )
        assert resp.status_code == 200
        assert resp.json() == {"display_name": "Kavya", "relation": "daughter", "language": "ta"}

        poll = client.get("/v1/family/poke/poll", headers=device).json()
        assert poll["connected"] == {"name": "Kavya", "relation": "daughter"}
        assert client.get("/v1/family/poke/poll", headers=device).json().get("connected") is None

        events = client.get(f"/v1/family/{fam}/events", headers=cg).json()["events"]
        kinds = [e["kind"] for e in events]
        assert "pairing_connected" in kinds


def test_profile_rejects_unknown_relation_and_language() -> None:
    with TestClient(app) as client:
        created = _create(client, _register(client))
        claimed = _claim_by_code(client, created["pairing_code"])
        cg = {"X-Caregiver-Token": claimed["caregiver_token"]}
        for body in (
            {"display_name": "Kavya", "relation": "boss", "language": "ta"},
            {"display_name": "Kavya", "relation": "son", "language": "fr"},
            {"display_name": "OTP 482913", "relation": "son", "language": "en"},
        ):
            resp = client.post(f"/v1/family/{claimed['family_id']}/profile", headers=cg, json=body)
            assert resp.status_code in (400, 422), body


def test_profile_needs_caregiver_token() -> None:
    with TestClient(app) as client:
        created = _create(client, _register(client))
        resp = client.post(
            f"/v1/family/{created['family_id']}/profile",
            json={"display_name": "Kavya", "relation": "son", "language": "en"},
        )
        assert resp.status_code == 403


# ---- dashboard page (L3) -----------------------------------------------------------------


def _page() -> str:
    with TestClient(app) as client:
        return client.get("/family").text


def test_page_claims_code_from_url_and_keeps_token_in_local_storage() -> None:
    html = _page()
    assert "URLSearchParams(location.search)" in html
    assert "localStorage" in html
    assert "history.replaceState" in html  # the one-time code leaves the address bar


def test_page_asks_name_relation_and_language_after_claim() -> None:
    html = _page()
    assert 'id="profileForm"' in html
    for rel in ("son", "daughter", "grandson", "granddaughter"):
        assert f'value="{rel}"' in html
    for lang in ("en", "ta", "hi"):
        assert f'<option value="{lang}"' in html
    assert "/profile" in html


def test_page_has_no_hardcoded_people_names() -> None:
    html = _page()
    for name in ("Karthik", "Meena", "Sundar", "Ravi", "Amma"):
        assert name not in html, name


# ---- L6: revoke purges and ends access -------------------------------------------------


def test_revoke_purges_household_rows_and_invalidates_token() -> None:
    import asyncio
    import uuid
    from datetime import UTC, datetime

    from sqlalchemy import func, select

    from app.db.database import get_session_factory
    from app.db.models import FamilyHouseholdRow, FamilyReminderRow, SafetyEventRow

    with TestClient(app) as client:
        device = _register(client)
        created = _create(client, device)
        claimed = _claim_by_code(client, created["pairing_code"])
        fam = claimed["family_id"]
        cg = {"X-Caregiver-Token": claimed["caregiver_token"]}
        client.post(
            f"/v1/family/{fam}/profile",
            headers=cg,
            json={"display_name": "Kavya", "relation": "daughter", "language": "en"},
        )
        client.post(
            "/v1/family/reminders/outcome",
            headers=device,
            json={"label": "BP tablet", "scheduled_hhmm": "08:00", "status": "taken"},
        )
        client.post(
            f"/v1/family/{fam}/events",
            headers=device,
            json={
                "id": str(uuid.uuid4()),
                "ts": datetime.now(UTC).isoformat(),
                "kind": "dose_taken",
                "severity": "info",
                "summary_key": "medicine.dose.taken",
                "params": {"label": "BP tablet"},
            },
        )
        assert client.post("/v1/family/pair/revoke", headers=device).status_code == 200

        for path in ("day", "brief", "events", "skills", "stream"):
            assert client.get(f"/v1/family/{fam}/{path}", headers=cg).status_code == 403, path

        async def counts() -> tuple[int, int, FamilyHouseholdRow | None]:
            async with get_session_factory()() as db:
                ev = (
                    await db.execute(
                        select(func.count()).where(SafetyEventRow.household_id == fam)
                    )
                ).scalar_one()
                rem = (
                    await db.execute(
                        select(func.count()).where(FamilyReminderRow.family_id == fam)
                    )
                ).scalar_one()
                row = await db.get(FamilyHouseholdRow, fam)
                return ev, rem, row

        ev, rem, row = asyncio.run(counts())
        assert (ev, rem) == (0, 0)
        assert row is not None
        assert row.caregiver_token_hash is None
        assert row.caregiver_name is None
        assert row.caregiver_relation is None
        assert row.caregiver_lang is None
