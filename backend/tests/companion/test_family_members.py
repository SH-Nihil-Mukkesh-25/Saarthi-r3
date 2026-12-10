"""B31: a household can have more than one family member, each with an own token."""

from __future__ import annotations

from fastapi.testclient import TestClient

from app.companion.family.core import MAX_MEMBERS
from app.main import app
from tests.companion.test_family_link import _claim_by_code, _create, _register


def _join(client: TestClient, device: dict[str, str], name: str) -> dict[str, str]:
    created = _create(client, device)
    resp = client.post(
        "/v1/family/pair/claim",
        json={"pairing_code": created["pairing_code"], "caregiver_name": name},
    )
    assert resp.status_code == 200, resp.text
    return resp.json()


def _cg(claimed: dict[str, str]) -> dict[str, str]:
    return {"X-Caregiver-Token": claimed["caregiver_token"]}


def test_two_members_both_read_and_each_sees_own_name() -> None:
    with TestClient(app) as client:
        device = _register(client)
        a = _join(client, device, "Kavya")
        b = _join(client, device, "Arun")
        assert a["family_id"] == b["family_id"]
        fam = a["family_id"]
        day_a = client.get(f"/v1/family/{fam}/day", headers=_cg(a))
        day_b = client.get(f"/v1/family/{fam}/day", headers=_cg(b))
        assert day_a.status_code == day_b.status_code == 200
        assert day_a.json()["caregiver_name"] == "Kavya"
        assert day_b.json()["caregiver_name"] == "Arun"


def test_profile_changes_only_that_member() -> None:
    with TestClient(app) as client:
        device = _register(client)
        a = _join(client, device, "Kavya")
        b = _join(client, device, "Arun")
        fam = a["family_id"]
        resp = client.post(
            f"/v1/family/{fam}/profile",
            headers=_cg(b),
            json={"display_name": "Arun", "relation": "son", "language": "hi"},
        )
        assert resp.status_code == 200
        day_b = client.get(f"/v1/family/{fam}/day", headers=_cg(b)).json()
        assert day_b["caregiver_language"] == "hi"
        day_a = client.get(f"/v1/family/{fam}/day", headers=_cg(a)).json()
        assert day_a["caregiver_name"] == "Kavya"
        assert day_a["caregiver_language"] == "en"


def test_members_list_shows_names_never_tokens() -> None:
    with TestClient(app) as client:
        device = _register(client)
        a = _join(client, device, "Kavya")
        _join(client, device, "Arun")
        resp = client.get(f"/v1/family/{a['family_id']}/members", headers=_cg(a))
        assert resp.status_code == 200
        members = resp.json()["members"]
        assert {m["name"] for m in members} == {"Kavya", "Arun"}
        assert [m["you"] for m in members if m["name"] == "Kavya"] == [True]
        assert "cg_" not in resp.text
        assert all(set(m) == {"id", "name", "relation", "you"} for m in members)


def test_one_member_leaves_the_other_keeps_access() -> None:
    with TestClient(app) as client:
        device = _register(client)
        a = _join(client, device, "Kavya")
        b = _join(client, device, "Arun")
        fam = a["family_id"]
        assert client.post(f"/v1/family/{fam}/leave", headers=_cg(a)).status_code == 200
        assert client.get(f"/v1/family/{fam}/day", headers=_cg(a)).status_code == 403
        assert client.get(f"/v1/family/{fam}/day", headers=_cg(b)).status_code == 200


def test_revoke_on_the_phone_removes_every_member() -> None:
    with TestClient(app) as client:
        device = _register(client)
        a = _join(client, device, "Kavya")
        b = _join(client, device, "Arun")
        fam = a["family_id"]
        assert client.post("/v1/family/pair/revoke", headers=device).status_code == 200
        for who in (a, b):
            assert client.get(f"/v1/family/{fam}/day", headers=_cg(who)).status_code == 403


def test_member_cap_refuses_one_more() -> None:
    with TestClient(app) as client:
        device = _register(client)
        for i in range(MAX_MEMBERS):
            _join(client, device, f"Member{i}")
        created = _create(client, device)
        resp = client.post("/v1/family/pair/claim", json={"pairing_code": created["pairing_code"]})
        assert resp.status_code == 409


def test_a_token_from_another_household_is_refused() -> None:
    with TestClient(app) as client:
        a = _join(client, _register(client), "Kavya")
        other = _claim_by_code(client, _create(client, _register(client))["pairing_code"])
        resp = client.get(f"/v1/family/{a['family_id']}/day", headers=_cg(other))
        assert resp.status_code == 403


def test_a_new_member_is_announced_on_the_phone_without_a_profile() -> None:
    with TestClient(app) as client:
        device = _register(client)
        _join(client, device, "Kavya")
        poll = client.get("/v1/family/poke/poll", headers=device).json()
        assert poll["connected"]["name"] == "Kavya"


def test_the_phone_lists_members_and_removes_one() -> None:
    with TestClient(app) as client:
        device = _register(client)
        a = _join(client, device, "Kavya")
        b = _join(client, device, "Arun")
        fam = a["family_id"]
        listed = client.get("/v1/family/pair/members", headers=device)
        assert listed.status_code == 200
        members = listed.json()["members"]
        assert [m["name"] for m in members] == ["Kavya", "Arun"]
        assert "cg_" not in listed.text and all("h" not in m for m in members)
        arun = [m for m in members if m["name"] == "Arun"][0]
        gone = client.post(f"/v1/family/pair/members/{arun['id']}/remove", headers=device)
        assert gone.status_code == 200
        assert client.get(f"/v1/family/{fam}/day", headers=_cg(b)).status_code == 403
        assert client.get(f"/v1/family/{fam}/day", headers=_cg(a)).status_code == 200


def test_member_routes_on_the_phone_need_device_auth() -> None:
    with TestClient(app) as client:
        assert client.get("/v1/family/pair/members").status_code in (401, 403)
        assert client.post("/v1/family/pair/members/x/remove").status_code in (401, 403)
