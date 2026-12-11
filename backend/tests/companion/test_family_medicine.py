"""Maga port E04/B23: the family adds a medicine reminder; the server only relays it to the phone.

The phone saves it as a FAMILY reminder, which rings only while medicine_from_family is ON there.
"""

from __future__ import annotations

from fastapi.testclient import TestClient

from app.main import app
from tests.companion.test_family_link import _claim_by_code, _create, _register

MET = {"label": "Metformin", "times": ["08:00", "21:00"], "purpose": "sugar"}


def _paired(client: TestClient) -> tuple[dict[str, str], str, dict[str, str]]:
    device = _register(client)
    claimed = _claim_by_code(client, _create(client, device)["pairing_code"])
    return device, claimed["family_id"], {"X-Caregiver-Token": claimed["caregiver_token"]}


def test_reminder_is_delivered_once_then_dropped_from_server() -> None:
    with TestClient(app) as client:
        device, fam, cg = _paired(client)
        resp = client.post(f"/v1/family/{fam}/medicine", headers=cg, json=MET)
        assert resp.status_code == 200, resp.text
        assert resp.json() == {"queued": True}
        first = client.get("/v1/family/poke/poll", headers=device).json()
        [med] = first["medicines"]
        assert med["label"] == "Metformin"
        assert med["times"] == ["08:00", "21:00"]
        assert med["purpose"] == "sugar"
        assert med["id"].startswith("fam_")
        assert "medicines" not in client.get("/v1/family/poke/poll", headers=device).json()


def test_edit_keeps_the_id_the_family_gives() -> None:
    with TestClient(app) as client:
        device, fam, cg = _paired(client)
        body = {**MET, "id": "fam_abc123", "times": ["09:00"]}
        assert client.post(f"/v1/family/{fam}/medicine", headers=cg, json=body).status_code == 200
        [med] = client.get("/v1/family/poke/poll", headers=device).json()["medicines"]
        assert med["id"] == "fam_abc123"


def test_needs_the_caregiver_token_of_this_household() -> None:
    with TestClient(app) as client:
        _, fam, _ = _paired(client)
        _, _, other_cg = _paired(client)
        assert client.post(f"/v1/family/{fam}/medicine", json=MET).status_code in (400, 403)
        assert (
            client.post(f"/v1/family/{fam}/medicine", headers=other_cg, json=MET).status_code == 403
        )


def test_rejects_bad_labels_and_times() -> None:
    with TestClient(app) as client:
        _, fam, cg = _paired(client)
        for bad in (
            {**MET, "label": "OTP 482913"},
            {**MET, "label": ""},
            {**MET, "times": []},
            {**MET, "times": ["25:00"]},
            {**MET, "times": ["08:00"] * 7},
            {**MET, "purpose": "poison"},
            {**MET, "id": "../x"},
            {**MET, "days": [0]},
        ):
            resp = client.post(f"/v1/family/{fam}/medicine", headers=cg, json=bad)
            assert resp.status_code in (400, 422), bad


def test_queue_is_capped_until_the_phone_collects() -> None:
    with TestClient(app) as client:
        device, fam, cg = _paired(client)
        for _ in range(10):
            assert (
                client.post(f"/v1/family/{fam}/medicine", headers=cg, json=MET).status_code == 200
            )
        assert client.post(f"/v1/family/{fam}/medicine", headers=cg, json=MET).status_code == 429
        assert len(client.get("/v1/family/poke/poll", headers=device).json()["medicines"]) == 10
        assert client.post(f"/v1/family/{fam}/medicine", headers=cg, json=MET).status_code == 200
