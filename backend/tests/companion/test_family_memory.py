"""Maga port M1: memory shared with the family (Tier B, consent memory_family_share, default OFF).

The phone is the source of truth: it syncs saved facts while the consent is on; forget on the phone
deletes on the server; consent off or pairing revoke wipes the server copy.
"""

from __future__ import annotations

from collections.abc import Iterator
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from app.companion.context_engine.engine import Engine
from app.companion.family import memory as family_memory
from app.main import app
from tests.companion.test_family_link import _claim_by_code, _create, _register

RAVI = {"id": "p1", "kind": "person", "text": "", "meta": {"name": "Ravi", "relation": "son"}}
MET = {
    "id": "m1",
    "kind": "medication",
    "text": "",
    "meta": {"name": "Metformin", "dose": "500 mg", "times": ["21:00"]},
}


@pytest.fixture
def engine(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> Iterator[Engine]:
    eng = Engine(tmp_path)
    eng.extract = False
    eng.log = False
    monkeypatch.setattr(family_memory, "get_engine", lambda: eng)
    yield eng


def _household(client: TestClient) -> tuple[str, dict[str, str], dict[str, str]]:
    device = _register(client)
    claimed = _claim_by_code(client, _create(client, device)["pairing_code"])
    return claimed["family_id"], device, {"X-Caregiver-Token": claimed["caregiver_token"]}


def _consent(client: TestClient, device: dict[str, str], on: bool) -> None:
    resp = client.post("/v1/family/phone/memory/consent", headers=device, json={"on": on})
    assert resp.status_code == 200, resp.text


def _sync(client: TestClient, device: dict[str, str], **body: object) -> int:
    payload = {"upserts": [], "deletes": [], **body}
    return client.post("/v1/family/phone/memory/sync", headers=device, json=payload).status_code


def test_sync_refused_while_consent_is_off(engine: Engine) -> None:
    with TestClient(app) as client:
        _, device, _ = _household(client)
        assert _sync(client, device, upserts=[RAVI]) == 403


def test_family_reads_refused_while_consent_is_off(engine: Engine) -> None:
    with TestClient(app) as client:
        fam, _, cg = _household(client)
        for path in ("memory", "memory/graph", "context-traces"):
            assert client.get(f"/v1/family/{fam}/{path}", headers=cg).status_code == 403, path


def test_synced_fact_appears_and_phone_forget_deletes_it(engine: Engine) -> None:
    with TestClient(app) as client:
        fam, device, cg = _household(client)
        _consent(client, device, True)
        assert _sync(client, device, upserts=[RAVI, MET]) == 200
        facts = client.get(f"/v1/family/{fam}/memory", headers=cg).json()["facts"]
        assert any("Metformin" in f["text"] for f in facts)
        graph = client.get(f"/v1/family/{fam}/memory/graph", headers=cg).json()
        assert any(n["label"] == "Ravi" for n in graph["nodes"])
        assert _sync(client, device, deletes=[{"id": "m1", "kind": "medication"}]) == 200
        facts = client.get(f"/v1/family/{fam}/memory", headers=cg).json()["facts"]
        assert not any("Metformin" in f["text"] for f in facts)


def test_family_can_hide_a_fact(engine: Engine) -> None:
    with TestClient(app) as client:
        fam, device, cg = _household(client)
        _consent(client, device, True)
        _sync(client, device, upserts=[MET])
        fid = client.get(f"/v1/family/{fam}/memory", headers=cg).json()["facts"][0]["id"]
        assert client.delete(f"/v1/family/{fam}/memory/{fid}", headers=cg).status_code == 200
        assert client.get(f"/v1/family/{fam}/memory", headers=cg).json()["facts"] == []
        assert client.delete(f"/v1/family/{fam}/memory/bad:x", headers=cg).status_code in (400, 422)
        assert client.delete(f"/v1/family/{fam}/memory/personal:999", headers=cg).status_code == 404


def test_wrong_household_and_missing_token_are_refused(engine: Engine) -> None:
    with TestClient(app) as client:
        fam, device, _ = _household(client)
        _, _, other_cg = _household(client)
        _consent(client, device, True)
        for path in ("memory", "memory/graph", "context-traces"):
            assert client.get(f"/v1/family/{fam}/{path}", headers=other_cg).status_code == 403
            assert client.get(f"/v1/family/{fam}/{path}").status_code in (401, 403)
        resp = client.delete(f"/v1/family/{fam}/memory/personal:1", headers=other_cg)
        assert resp.status_code == 403


def test_phone_routes_need_a_device_token(engine: Engine) -> None:
    with TestClient(app) as client:
        for path, body in (("consent", {"on": True}), ("sync", {"upserts": []})):
            resp = client.post(f"/v1/family/phone/memory/{path}", json=body)
            assert resp.status_code in (401, 403), path


def test_consent_off_wipes_the_server_copy(engine: Engine) -> None:
    with TestClient(app) as client:
        fam, device, cg = _household(client)
        _consent(client, device, True)
        _sync(client, device, upserts=[MET])
        _consent(client, device, False)
        _consent(client, device, True)
        assert client.get(f"/v1/family/{fam}/memory", headers=cg).json()["facts"] == []


def test_revoke_wipes_the_server_copy(engine: Engine) -> None:
    with TestClient(app) as client:
        fam, device, _ = _household(client)
        _consent(client, device, True)
        _sync(client, device, upserts=[MET])
        files = list((engine.root / fam).glob("*.db"))
        assert files
        assert client.post("/v1/family/pair/revoke", headers=device).status_code == 200
        assert not any(f.exists() for f in files)


def test_sync_rejects_unknown_kinds_and_secrets(engine: Engine) -> None:
    with TestClient(app) as client:
        _, device, _ = _household(client)
        _consent(client, device, True)
        bad_kind = {"id": "e1", "kind": "turn", "text": "she said hello", "meta": {}}
        assert _sync(client, device, upserts=[bad_kind]) in (400, 422)
        otp = {"id": "f1", "kind": "fact", "text": "My OTP is 482913", "meta": {}}
        assert _sync(client, device, upserts=[otp]) in (400, 422)


def test_snapshot_sync_drops_what_the_phone_no_longer_has(engine: Engine) -> None:
    with TestClient(app) as client:
        fam, device, cg = _household(client)
        _consent(client, device, True)
        assert _sync(client, device, upserts=[RAVI, MET], replace=True) == 200
        assert _sync(client, device, upserts=[RAVI], replace=True) == 200  # Metformin forgotten
        facts = client.get(f"/v1/family/{fam}/memory", headers=cg).json()["facts"]
        texts = [f["text"] for f in facts]
        assert any("Ravi" in t for t in texts) and not any("Metformin" in t for t in texts)
        assert len([t for t in texts if "Ravi" in t]) == 1  # resent unchanged: not written twice


def test_sync_rejects_engine_internal_meta(engine: Engine) -> None:
    with TestClient(app) as client:
        _, device, _ = _household(client)
        _consent(client, device, True)
        for meta in ({"_emb": [0.1] * 8}, {"name": "x", "supersedes": 1}, {"name": {"a": 1}}):
            item = {"id": "x1", "kind": "fact", "text": "a fact", "meta": meta}
            assert _sync(client, device, upserts=[item]) in (400, 422), meta


def test_fact_text_names_her_not_the_install_id(engine: Engine) -> None:
    with TestClient(app) as client:
        fam, device, cg = _household(client)
        _consent(client, device, True)
        assert _sync(client, device, upserts=[RAVI, MET]) == 200
        texts = [
            f["text"] for f in client.get(f"/v1/family/{fam}/memory", headers=cg).json()["facts"]
        ]
        assert texts and not any("inst_" in t for t in texts), texts
        assert any("Meena" in t for t in texts), texts


def test_phone_numbers_are_not_accepted_in_meta(engine: Engine) -> None:
    with TestClient(app) as client:
        _, device, _ = _household(client)
        _consent(client, device, True)
        item = {**RAVI, "meta": {"name": "Ravi", "phone": "+91 98450 11111"}}
        assert _sync(client, device, upserts=[item]) in (400, 422)
