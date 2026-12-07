"""Tests for B8a: passwordless pairing, local med outcomes, and privacy-first /family API."""
from __future__ import annotations

from fastapi.testclient import TestClient

from app.main import app


def _register_and_headers(client: TestClient) -> dict[str, str]:
    reg = client.post(
        "/v1/devices/register",
        json={
            "app_version": "0.1.0",
            "android_sdk": 34,
            "device_model": "Pixel 7",
            "locale": "en-IN",
        },
    )
    assert reg.status_code == 201
    return {"Authorization": f"Bearer {reg.json()['device_token']}"}


def test_b8a_seeded_demo_household_has_no_transcripts_or_screen_text() -> None:
    with TestClient(app) as client:
        day = client.get("/v1/family/demo_meena_sundar/day")
        assert day.status_code == 200
        body = day.json()
        assert body["caregiver_name"] == "Karthik"
        names = {m["name"] for m in body["members"]}
        assert {"Meena", "Sundar"} <= names
        raw_dump = day.text.lower()
        for forbidden in ("transcript", "screen_snapshot", "screen_text", "utterance"):
            assert forbidden not in raw_dump

        brief = client.get("/v1/family/demo_meena_sundar/brief")
        assert brief.status_code == 200
        assert "Meena" in brief.json()["summary"]


def test_b8a_pairing_requires_opt_in_consent_and_supports_claim_reminders_poke_revoke() -> None:
    with TestClient(app) as client:
        headers = _register_and_headers(client)

        denied = client.post(
            "/v1/family/pair/create",
            headers=headers,
            json={"elder_name": "Meena", "consent_family_status": False},
        )
        assert denied.status_code == 403

        created = client.post(
            "/v1/family/pair/create",
            headers=headers,
            json={"elder_name": "Meena", "consent_family_status": True},
        )
        assert created.status_code == 201
        pair_data = created.json()
        assert len(pair_data["pairing_code"]) == 6 and pair_data["pairing_code"].isdigit()
        assert pair_data["pair_uri"].startswith("saarthi://pair?")
        fam_id = pair_data["family_id"]

        bad_claim = client.post(
            "/v1/family/pair/claim",
            json={"family_id": fam_id, "pairing_code": "000000", "caregiver_name": "Karthik"},
        )
        assert bad_claim.status_code in (403, 404)

        claimed = client.post(
            "/v1/family/pair/claim",
            json={
                "family_id": fam_id,
                "pairing_code": pair_data["pairing_code"],
                "caregiver_name": "Karthik",
            },
        )
        assert claimed.status_code == 200
        cg_token = claimed.json()["caregiver_token"]
        cg_headers = {"X-Caregiver-Token": cg_token}

        rem = client.post(
            "/v1/family/reminders/outcome",
            headers=headers,
            json={"label": "Morning Medicine", "scheduled_hhmm": "08:00", "status": "taken"},
        )
        assert rem.status_code == 200

        day = client.get(f"/v1/family/{fam_id}/day", headers=cg_headers)
        assert day.status_code == 200
        d_json = day.json()
        assert d_json["dose_rings"][0]["status"] == "taken"

        poke = client.post(
            f"/v1/family/{fam_id}/remind-now",
            headers=cg_headers,
            json={"label": "Evening Medicine"},
        )
        assert poke.status_code == 200

        polled = client.get("/v1/family/poke/poll", headers=headers)
        assert polled.status_code == 200
        assert polled.json()["pending"] is True
        assert polled.json()["label"] == "Evening Medicine"

        polled_again = client.get("/v1/family/poke/poll", headers=headers)
        assert polled_again.status_code == 200
        assert polled_again.json()["pending"] is False

        revoked = client.post("/v1/family/pair/revoke", headers=headers)
        assert revoked.status_code == 200
        after_revoke = client.get(f"/v1/family/{fam_id}/day", headers=cg_headers)
        assert after_revoke.status_code in (403, 404)
