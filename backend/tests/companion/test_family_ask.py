"""Family Link L9: ask about the day, answered from derived events only, never guessed."""

from __future__ import annotations

import uuid
from datetime import UTC, datetime
from typing import Any

import pytest
from fastapi.testclient import TestClient

from app.companion.family import ask as ask_mod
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


def _dose(client: TestClient, fam: str, device: dict[str, str]) -> str:
    ev_id = str(uuid.uuid4())
    client.post(
        f"/v1/family/{fam}/events",
        headers=device,
        json={
            "id": ev_id,
            "ts": datetime.now(UTC).isoformat(),
            "kind": "dose_taken",
            "severity": "info",
            "summary_key": "medicine.dose.taken",
            "params": {"label": "BP tablet"},
        },
    )
    return ev_id


def test_no_rows_means_plain_no_record_and_no_llm_call(monkeypatch: pytest.MonkeyPatch) -> None:
    called = False

    async def fake(*_: Any, **__: Any) -> dict[str, Any]:
        nonlocal called
        called = True
        return {}

    monkeypatch.setattr(ask_mod, "call_groq_structured", fake)
    with TestClient(app) as client:
        fam, _, cg = _paired(client)
        r = client.post(f"/v1/family/{fam}/ask", headers=cg, json={"question": "Did she take BP?"})
        assert r.status_code == 200
        body = r.json()
        assert body["verdict"] == "not_in_records"
        assert body["rows"] == []
        assert "no record" in body["answer"].lower()
    assert called is False


def test_answer_is_a_template_and_shows_only_cited_existing_rows(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    seen_prompt: list[str] = []

    async def fake(prompt: str, schema: dict[str, Any], **kw: Any) -> dict[str, Any]:
        seen_prompt.append(prompt)
        assert kw.get("tier") == "fast"
        return {"verdict": "yes", "row_ids": [ev_id, "made-up-id"], "free": "ignored"}

    monkeypatch.setattr(ask_mod, "call_groq_structured", fake)
    with TestClient(app) as client:
        fam, device, cg = _paired(client)
        ev_id = _dose(client, fam, device)
        r = client.post(
            f"/v1/family/{fam}/ask", headers=cg, json={"question": "Did she take her BP tablet?"}
        ).json()
        assert r["verdict"] == "yes"
        assert r["answer"].startswith("Yes")
        assert [row["id"] for row in r["rows"]] == [ev_id]
        assert "BP tablet" in r["rows"][0]["text"]
    assert "dose_taken" in seen_prompt[0]


def test_llm_failure_or_bad_shape_never_guesses(monkeypatch: pytest.MonkeyPatch) -> None:
    async def broken(*_: Any, **__: Any) -> dict[str, Any] | None:
        return {"verdict": "probably", "row_ids": []}

    monkeypatch.setattr(ask_mod, "call_groq_structured", broken)
    with TestClient(app) as client:
        fam, device, cg = _paired(client)
        _dose(client, fam, device)
        r = client.post(f"/v1/family/{fam}/ask", headers=cg, json={"question": "Did she?"}).json()
        assert r["verdict"] == "unavailable"
        assert r["rows"] == []


def test_yes_without_any_valid_cited_row_is_downgraded(monkeypatch: pytest.MonkeyPatch) -> None:
    async def fake(*_: Any, **__: Any) -> dict[str, Any]:
        return {"verdict": "yes", "row_ids": ["nope"]}

    monkeypatch.setattr(ask_mod, "call_groq_structured", fake)
    with TestClient(app) as client:
        fam, device, cg = _paired(client)
        _dose(client, fam, device)
        r = client.post(f"/v1/family/{fam}/ask", headers=cg, json={"question": "x?"}).json()
        assert r["verdict"] == "not_in_records"


def test_ask_needs_caregiver_and_bounded_question() -> None:
    with TestClient(app) as client:
        fam, _, cg = _paired(client)
        no_token = client.post(f"/v1/family/{fam}/ask", json={"question": "Did she?"})
        assert no_token.status_code == 403
        long_q = client.post(f"/v1/family/{fam}/ask", headers=cg, json={"question": "x" * 400})
        assert long_q.status_code in (400, 422)


def test_dashboard_has_ask_box_that_lists_rows_used() -> None:
    with TestClient(app) as client:
        html = client.get("/family").text
    assert 'id="askForm"' in html
    assert 'id="askRows"' in html
    assert "/ask" in html
