"""Family Link L7: family-sent guided tasks (sent → accepted|declined → done, or expired)."""

from __future__ import annotations

import asyncio
from datetime import UTC, datetime, timedelta

from fastapi.testclient import TestClient

from app.db.database import get_session_factory
from app.db.models import FamilyTaskRow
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
    cg = {"X-Caregiver-Token": claimed["caregiver_token"]}
    client.post(
        f"/v1/family/{created['family_id']}/profile",
        headers=cg,
        json={"display_name": "Kavya", "relation": "daughter", "language": "en"},
    )
    client.get("/v1/family/poke/poll", headers=device)  # consume the connected notice
    return created["family_id"], device, cg


def _kinds(client: TestClient, fam: str, cg: dict[str, str]) -> list[str]:
    events = client.get(f"/v1/family/{fam}/events", headers=cg).json()["events"]
    return [e["kind"] for e in events]


def test_send_deliver_accept_done_round_trip() -> None:
    with TestClient(app) as client:
        fam, device, cg = _paired(client)
        sent = client.post(
            f"/v1/family/{fam}/tasks", headers=cg, json={"skill_id": "wa.video_call"}
        )
        assert sent.status_code == 201
        task_id = sent.json()["task_id"]
        assert sent.json()["status"] == "sent"

        poll = client.get("/v1/family/poke/poll", headers=device).json()
        assert poll["task"] == {
            "task_id": task_id,
            "skill_id": "wa.video_call",
            "caregiver_name": "Kavya",
        }
        # Delivered once; the next poll does not repeat it.
        assert client.get("/v1/family/poke/poll", headers=device).json().get("task") is None

        ans = f"/v1/family/phone/tasks/{task_id}/answer"
        assert client.post(ans, headers=device, json={"answer": "accepted"}).status_code == 200
        assert client.post(ans, headers=device, json={"answer": "done"}).status_code == 200

        tasks = client.get(f"/v1/family/{fam}/tasks", headers=cg).json()["tasks"]
        assert tasks[0]["status"] == "done"
        assert tasks[0]["answered_at"] is not None
        kinds = _kinds(client, fam, cg)
        for k in ("task_sent", "task_accepted", "task_done"):
            assert k in kinds


def test_decline_shows_not_now() -> None:
    with TestClient(app) as client:
        fam, device, cg = _paired(client)
        task_id = client.post(
            f"/v1/family/{fam}/tasks", headers=cg, json={"skill_id": "sys.font_size"}
        ).json()["task_id"]
        r = client.post(
            f"/v1/family/phone/tasks/{task_id}/answer",
            headers=device,
            json={"answer": "declined"},
        )
        assert r.status_code == 200
        assert client.get(f"/v1/family/{fam}/tasks", headers=cg).json()["tasks"][0]["status"] == (
            "declined"
        )
        assert "task_declined" in _kinds(client, fam, cg)


def test_stopped_lesson_shows_stopped_and_can_still_finish() -> None:
    # Real-user test 2026-12-11: after the senior stopped a lesson, the site still said
    # "Learning now".
    with TestClient(app) as client:
        fam, device, cg = _paired(client)
        task_id = client.post(
            f"/v1/family/{fam}/tasks", headers=cg, json={"skill_id": "sys.brightness"}
        ).json()["task_id"]
        ans = f"/v1/family/phone/tasks/{task_id}/answer"
        assert client.post(ans, headers=device, json={"answer": "stopped"}).status_code == 409
        assert client.post(ans, headers=device, json={"answer": "accepted"}).status_code == 200
        assert client.post(ans, headers=device, json={"answer": "stopped"}).status_code == 200

        tasks = client.get(f"/v1/family/{fam}/tasks", headers=cg).json()["tasks"]
        assert tasks[0]["status"] == "stopped"
        assert "task_stopped" in _kinds(client, fam, cg)
        assert client.post(ans, headers=device, json={"answer": "done"}).status_code == 200


def test_done_needs_accepted_first_and_answers_are_final() -> None:
    with TestClient(app) as client:
        fam, device, cg = _paired(client)
        task_id = client.post(
            f"/v1/family/{fam}/tasks", headers=cg, json={"skill_id": "sys.torch"}
        ).json()["task_id"]
        ans = f"/v1/family/phone/tasks/{task_id}/answer"
        assert client.post(ans, headers=device, json={"answer": "done"}).status_code == 409
        assert client.post(ans, headers=device, json={"answer": "declined"}).status_code == 200
        assert client.post(ans, headers=device, json={"answer": "accepted"}).status_code == 409


def test_unknown_skill_and_too_many_open_tasks_are_refused() -> None:
    with TestClient(app) as client:
        fam, _, cg = _paired(client)
        bad = client.post(f"/v1/family/{fam}/tasks", headers=cg, json={"skill_id": "bank.transfer"})
        assert bad.status_code in (400, 422)
        for sid in ("sys.torch", "sys.brightness", "sys.font_size"):
            ok = client.post(f"/v1/family/{fam}/tasks", headers=cg, json={"skill_id": sid})
            assert ok.status_code == 201
        fourth = client.post(
            f"/v1/family/{fam}/tasks", headers=cg, json={"skill_id": "yt.captions"}
        )
        assert fourth.status_code == 429


def test_other_phone_cannot_answer_and_caregiver_token_needed() -> None:
    with TestClient(app) as client:
        fam, _, cg = _paired(client)
        _, other_device, _ = _paired(client)
        task_id = client.post(
            f"/v1/family/{fam}/tasks", headers=cg, json={"skill_id": "sys.torch"}
        ).json()["task_id"]
        r = client.post(
            f"/v1/family/phone/tasks/{task_id}/answer",
            headers=other_device,
            json={"answer": "accepted"},
        )
        assert r.status_code == 404
        no_token = client.post(f"/v1/family/{fam}/tasks", json={"skill_id": "sys.torch"})
        assert no_token.status_code == 403


def test_unanswered_task_expires_after_two_hours() -> None:
    with TestClient(app) as client:
        fam, device, cg = _paired(client)
        task_id = client.post(
            f"/v1/family/{fam}/tasks", headers=cg, json={"skill_id": "sys.torch"}
        ).json()["task_id"]

        async def age() -> None:
            async with get_session_factory()() as db:
                row = await db.get(FamilyTaskRow, task_id)
                assert row is not None
                row.created_at = datetime.now(UTC) - timedelta(hours=2, minutes=1)
                await db.commit()

        asyncio.run(age())
        assert client.get("/v1/family/poke/poll", headers=device).json().get("task") is None
        assert client.get(f"/v1/family/{fam}/tasks", headers=cg).json()["tasks"][0]["status"] == (
            "expired"
        )
        r = client.post(
            f"/v1/family/phone/tasks/{task_id}/answer",
            headers=device,
            json={"answer": "accepted"},
        )
        assert r.status_code == 409


def test_revoke_deletes_family_tasks() -> None:
    with TestClient(app) as client:
        fam, device, cg = _paired(client)
        task_id = client.post(
            f"/v1/family/{fam}/tasks", headers=cg, json={"skill_id": "sys.torch"}
        ).json()["task_id"]
        client.post("/v1/family/pair/revoke", headers=device)

        async def gone() -> bool:
            async with get_session_factory()() as db:
                return await db.get(FamilyTaskRow, task_id) is None

        assert asyncio.run(gone())


def test_dashboard_has_task_picker_and_status_list() -> None:
    with TestClient(app) as client:
        html = client.get("/family").text
    assert 'id="taskCard"' in html
    assert 'id="taskSkill"' in html
    assert 'id="taskList"' in html
    assert "/tasks" in html
    start = html.index("const TASK_STATUS = {")
    block = html[start : html.index("};", start)]
    for st in ("sent:", "accepted:", "declined:", "done:", "expired:"):
        assert block.count(st) == 3, st
    assert "Not now" in block
