"""Memory M1.3: the family sends their number once; the server only relays it to the phone."""

from __future__ import annotations

import asyncio

from fastapi.testclient import TestClient
from sqlalchemy import select

from app.db.database import get_session_factory
from app.db.models import FamilyHouseholdRow
from app.main import app
from tests.companion.test_family_link import _claim_by_code, _create, _register


def _paired(client: TestClient) -> tuple[dict[str, str], str, dict[str, str]]:
    device = _register(client)
    created = _create(client, device)
    claimed = _claim_by_code(client, created["pairing_code"])
    return device, claimed["family_id"], {"X-Caregiver-Token": claimed["caregiver_token"]}


def _stored_number(family_id: str) -> str | None:
    async def read() -> str | None:
        async with get_session_factory()() as db:
            row = (
                await db.execute(
                    select(FamilyHouseholdRow).where(FamilyHouseholdRow.family_id == family_id)
                )
            ).scalar_one()
            return row.pending_contact_number

    return asyncio.run(read())


def test_number_is_delivered_once_then_dropped_from_server() -> None:
    with TestClient(app) as client:
        device, fam, cg = _paired(client)
        resp = client.post(
            f"/v1/family/{fam}/contact-number", headers=cg, json={"phone": "+91 98765-43210"}
        )
        assert resp.status_code == 200, resp.text
        assert resp.json() == {"queued": True}

        first = client.get("/v1/family/poke/poll", headers=device).json()
        assert first["contact_number"] == "+919876543210"
        assert _stored_number(fam) is None

        second = client.get("/v1/family/poke/poll", headers=device).json()
        assert "contact_number" not in second


def test_number_needs_caregiver_token_and_a_real_number() -> None:
    with TestClient(app) as client:
        _, fam, cg = _paired(client)
        no_token = client.post(f"/v1/family/{fam}/contact-number", json={"phone": "9876543210"})
        assert no_token.status_code in (400, 403)
        for bad in ("call me", "12", "9876543210; drop", ""):
            resp = client.post(f"/v1/family/{fam}/contact-number", headers=cg, json={"phone": bad})
            assert resp.status_code in (400, 422), bad
        assert _stored_number(fam) is None


def test_revoke_drops_an_undelivered_number() -> None:
    with TestClient(app) as client:
        device, fam, cg = _paired(client)
        client.post(f"/v1/family/{fam}/contact-number", headers=cg, json={"phone": "9876543210"})
        assert _stored_number(fam) == "9876543210"
        assert client.post("/v1/family/pair/revoke", headers=device).status_code == 200
        assert _stored_number(fam) is None


def test_dashboard_offers_the_number_field_without_keeping_it() -> None:
    with TestClient(app) as client:
        page = client.get("/family").text
        assert 'id="contactNumber"' in page
        assert "/contact-number" in page
        assert "localStorage.setItem('saarthi.number" not in page
