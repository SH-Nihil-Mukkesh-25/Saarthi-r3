"""CompanionEvent shape, ingest, history, live stream and purge-on-revoke."""

from __future__ import annotations

import asyncio
import json
import uuid
from typing import Any

import pytest
from fastapi.testclient import TestClient
from pydantic import ValidationError

from app.companion.events import CompanionEvent, EventBroker, sse_frames
from app.main import app


def _event(**over: Any) -> dict[str, Any]:
    body: dict[str, Any] = {
        "id": str(uuid.uuid4()),
        "ts": "2026-12-10T09:30:00Z",
        "kind": "scam_flagged",
        "severity": "warn",
        "summary_key": "scam.flagged.kyc",
        "params": {"scam_type": "kyc", "count": 1},
        "family_visible": True,
    }
    body.update(over)
    return body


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


def _pair(client: TestClient, headers: dict[str, str]) -> tuple[str, dict[str, str]]:
    created = client.post(
        "/v1/family/pair/create",
        headers=headers,
        json={"elder_name": "Meena", "consent_family_status": True},
    ).json()
    claimed = client.post(
        "/v1/family/pair/claim",
        json={
            "family_id": created["family_id"],
            "pairing_code": created["pairing_code"],
            "caregiver_name": "Karthik",
        },
    ).json()
    return created["family_id"], {"X-Caregiver-Token": claimed["caregiver_token"]}


# ---- shape -------------------------------------------------------------------------------


def test_valid_event_parses() -> None:
    ev = CompanionEvent.model_validate(_event())
    assert ev.kind == "scam_flagged"
    assert ev.params["scam_type"] == "kyc"


@pytest.mark.parametrize(
    "over",
    [
        {"kind": "free_text"},
        {"severity": "critical"},
        {"summary_key": "Your OTP is 1234"},
        {"params": {"message": "share your otp"}},
        {"params": {"label": "OTP 482913"}},
        {"params": {"label": "ABCDE1234F"}},
        {"params": {"scam_type": "something_else"}},
        {"params": {"count": "1"}},
        {"text": "raw message"},
        {"params": '{"scam_type": "kyc"}'},
    ],
)
def test_event_rejects_free_text_and_sensitive_values(over: dict[str, Any]) -> None:
    with pytest.raises(ValidationError):
        CompanionEvent.model_validate(_event(**over))


def test_family_label_allowed() -> None:
    ev = CompanionEvent.model_validate(
        _event(
            kind="dose_taken",
            severity="info",
            summary_key="dose.taken",
            params={"label": "small white tablet"},
        )
    )
    assert ev.params["label"] == "small white tablet"


# ---- API ---------------------------------------------------------------------------------


def test_ingest_history_and_purge_on_revoke() -> None:
    with TestClient(app) as client:
        headers = _register(client)
        fam, cg = _pair(client, headers)

        ev = _event()
        posted = client.post(f"/v1/family/{fam}/events", headers=headers, json=ev)
        assert posted.status_code == 201, posted.text
        assert posted.json()["stored"] is True

        dup = client.post(f"/v1/family/{fam}/events", headers=headers, json=ev)
        assert dup.status_code == 201
        assert dup.json()["stored"] is False

        hist = client.get(f"/v1/family/{fam}/events", headers=cg)
        assert hist.status_code == 200
        items = hist.json()["events"]
        assert len(items) == 1 and items[0]["id"] == ev["id"]
        assert items[0]["params"] == {"scam_type": "kyc", "count": 1}

        assert client.get(f"/v1/family/{fam}/events").status_code == 403
        bad = client.post(f"/v1/family/{fam}/events", headers=headers, json=_event(kind="nope"))
        assert bad.status_code == 400  # app maps RequestValidationError to 400

        assert client.post("/v1/family/pair/revoke", headers=headers).status_code == 200
        dropped = client.post(f"/v1/family/{fam}/events", headers=headers, json=_event())
        assert dropped.status_code == 202
        assert dropped.json()["stored"] is False

        # Re-pair: the purged events must not come back.
        fam2, cg2 = _pair(client, headers)
        assert fam2 == fam
        hist2 = client.get(f"/v1/family/{fam2}/events", headers=cg2)
        assert hist2.json()["events"] == []


def test_other_install_cannot_post_into_household() -> None:
    with TestClient(app) as client:
        owner = _register(client)
        fam, _ = _pair(client, owner)
        stranger = _register(client)
        res = client.post(f"/v1/family/{fam}/events", headers=stranger, json=_event())
        assert res.status_code == 403


def test_family_invisible_event_not_in_history() -> None:
    with TestClient(app) as client:
        headers = _register(client)
        fam, cg = _pair(client, headers)
        client.post(f"/v1/family/{fam}/events", headers=headers, json=_event(family_visible=False))
        assert client.get(f"/v1/family/{fam}/events", headers=cg).json()["events"] == []


# ---- live stream ---------------------------------------------------------------------------


def test_broker_and_sse_frames_deliver_event_and_heartbeat() -> None:
    async def run() -> list[str]:
        broker = EventBroker()
        sub = broker.subscribe("fam1")
        frames: list[str] = []
        gen = sse_frames(sub, heartbeat_seconds=0.05)
        frames.append(await gen.__anext__())  # opening comment
        frames.append(await gen.__anext__())  # heartbeat (nothing published yet)
        broker.publish("fam1", {"id": "e1", "kind": "scam_high"})
        broker.publish("other", {"id": "x"})
        frames.append(await gen.__anext__())
        await gen.aclose()
        broker.unsubscribe("fam1", sub)
        assert broker.subscriber_count("fam1") == 0
        return frames

    frames = asyncio.run(run())
    assert frames[0].startswith(":")
    assert frames[1] == ": heartbeat\n\n"
    assert frames[2].startswith("event: companion\ndata: ")
    payload = json.loads(frames[2].split("data: ", 1)[1])
    assert payload == {"id": "e1", "kind": "scam_high"}


# ---- medicine and red-flag events (Phase 5/6) ------------------------------------------------


@pytest.mark.parametrize("value", ["08:00", "23:59", "00:00"])
def test_dose_time_param_accepts_hhmm(value: str) -> None:
    ev = CompanionEvent.model_validate(
        _event(
            kind="missed_dose",
            severity="high",
            summary_key="med.dose.missed",
            params={"dose_time": value},
        )
    )
    assert ev.params["dose_time"] == value


@pytest.mark.parametrize("value", ["8:00", "24:00", "08:60", "08:00 BP", 800, "", None])
def test_dose_time_param_rejects_anything_else(value: Any) -> None:
    with pytest.raises(ValidationError):
        CompanionEvent.model_validate(
            _event(
                kind="missed_dose",
                severity="high",
                summary_key="med.dose.missed",
                params={"dose_time": value},
            )
        )


def test_red_flag_and_dose_events_are_stored_once_on_a_live_household() -> None:
    # The phone gates red_flag on emergency_sharing, not share_with_family; the server
    # must keep it while the household is paired.
    with TestClient(app) as client:
        headers = _register(client)
        fam, cg = _pair(client, headers)
        red = _event(kind="red_flag", severity="high", summary_key="redflag.raised", params={})
        dose = _event(
            kind="missed_dose",
            severity="high",
            summary_key="med.dose.missed",
            params={"dose_time": "08:00", "label": "small white tablet"},
        )
        for ev in (red, dose):
            first = client.post(f"/v1/family/{fam}/events", headers=headers, json=ev)
            assert first.status_code == 201, first.text
            assert first.json()["stored"] is True
            again = client.post(f"/v1/family/{fam}/events", headers=headers, json=ev)
            assert again.status_code == 201
            assert again.json()["stored"] is False
        history = client.get(f"/v1/family/{fam}/events", headers=cg).json()["events"]
        kinds = sorted(e["kind"] for e in history)
        assert kinds == ["missed_dose", "red_flag"]


def test_history_pages_back_with_before() -> None:
    """Maga port M2 /history: `before` returns the next older page."""
    with TestClient(app) as client:
        headers = _register(client)
        fam, cg = _pair(client, headers)
        for hour in ("08", "09", "10"):
            ev = _event(ts=f"2026-12-10T{hour}:00:00Z")
            assert client.post(f"/v1/family/{fam}/events", headers=headers, json=ev).status_code == 201

        first = client.get(f"/v1/family/{fam}/events?limit=2", headers=cg).json()["events"]
        assert [e["ts"][11:13] for e in first] == ["10", "09"]
        older = client.get(
            f"/v1/family/{fam}/events", headers=cg, params={"limit": 2, "before": first[-1]["ts"]}
        ).json()["events"]
        assert [e["ts"][11:13] for e in older] == ["08"]
