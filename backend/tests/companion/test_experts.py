"""Maga port M4: experts as lesson packs. Cards load from YAML, each card's own eval cases pass
against the runtime, the family turns a pack on per household (OFF by default), and the
Expert Maker only drafts."""

from __future__ import annotations

from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from app.companion.experts import catalog, runtime
from app.main import app
from tests.companion.test_family_link import _claim_by_code, _create, _register


def _paired(client: TestClient) -> tuple[dict[str, str], str, dict[str, str]]:
    device = _register(client)
    claimed = _claim_by_code(client, _create(client, device)["pairing_code"])
    return device, claimed["family_id"], {"X-Caregiver-Token": claimed["caregiver_token"]}


def test_packs_load_and_point_at_real_lessons() -> None:
    cards = catalog.load_cards()
    assert {"youtube", "ride"} <= set(cards)
    recipes = catalog.recipe_ids()
    for card in cards.values():
        assert card.tier == "A"
        for skill in card.skills:
            assert skill.recipe is None or skill.recipe in recipes, (card.name, skill.id)


@pytest.mark.parametrize("name", ["youtube", "ride"])
def test_each_pack_passes_its_own_eval_cases(name: str) -> None:
    card = catalog.load_cards()[name]
    assert len(card.eval) >= 6
    for case in card.eval:
        got = runtime.answer(card, case.ask, case.lang)
        assert got.kind == case.expect, (case.ask, got)
        if case.skill:
            assert got.skill == case.skill, (case.ask, got)


def test_never_rules_win_over_skills() -> None:
    ride = catalog.load_cards()["ride"]
    got = runtime.answer(ride, "press book for me and pay with my UPI", "en")
    assert got.kind == "refuse"


def test_tier_c_cards_load_only_in_maga_mode(tmp_path: Path, monkeypatch) -> None:
    src = catalog.CARDS_DIR / "youtube.yaml"
    (tmp_path / "a.yaml").write_text(src.read_text(encoding="utf-8"), encoding="utf-8")
    text = src.read_text(encoding="utf-8").replace("name: youtube", "name: healthc")
    (tmp_path / "c.yaml").write_text(text.replace("tier: A", "tier: C"), encoding="utf-8")
    monkeypatch.setattr(catalog, "maga_mode", lambda: False)
    assert set(catalog.load_cards(tmp_path)) == {"youtube"}
    monkeypatch.setattr(catalog, "maga_mode", lambda: True)
    assert set(catalog.load_cards(tmp_path)) == {"youtube", "healthc"}


def test_family_turns_a_pack_on_and_the_phone_sees_it() -> None:
    with TestClient(app) as client:
        device, fam, cg = _paired(client)
        listed = client.get(f"/v1/family/{fam}/experts", headers=cg).json()["experts"]
        assert {p["name"]: p["enabled"] for p in listed}["youtube"] is False
        assert client.get("/v1/family/phone/experts", headers=device).json()["experts"] == []
        resp = client.put(f"/v1/family/{fam}/experts/youtube", headers=cg, json={"enabled": True})
        assert resp.status_code == 200, resp.text
        [pack] = client.get("/v1/family/phone/experts", headers=device).json()["experts"]
        assert pack["name"] == "youtube"
        assert pack["skills"] and pack["never"]


def test_uses_are_counts_only_and_need_the_pack_on() -> None:
    with TestClient(app) as client:
        device, fam, cg = _paired(client)
        used = "/v1/family/phone/experts/youtube/used"
        assert client.post(used, headers=device).status_code == 409
        client.put(f"/v1/family/{fam}/experts/youtube", headers=cg, json={"enabled": True})
        assert client.post(used, headers=device).status_code == 200
        assert client.post(used, headers=device).status_code == 200
        body = client.get(f"/v1/family/{fam}/experts/youtube/uses", headers=cg).json()
        assert body == {"name": "youtube", "uses": 2}


def test_detail_and_unknown_names() -> None:
    with TestClient(app) as client:
        _, fam, cg = _paired(client)
        detail = client.get(f"/v1/family/{fam}/experts/ride", headers=cg).json()
        assert detail["title"]["en"] and detail["never"]
        assert client.get(f"/v1/family/{fam}/experts/nope", headers=cg).status_code == 404
        assert client.get(f"/v1/family/{fam}/experts/..%2Fx", headers=cg).status_code in (
            400,
            404,
            422,
        )


def test_wrong_household_gets_403_on_every_family_route() -> None:
    with TestClient(app) as client:
        _, fam, _ = _paired(client)
        _, _, other = _paired(client)
        base = f"/v1/family/{fam}/experts"
        assert client.get(base, headers=other).status_code == 403
        assert client.get(f"{base}/youtube", headers=other).status_code == 403
        assert client.get(f"{base}/youtube/uses", headers=other).status_code == 403
        put = client.put(f"{base}/youtube", headers=other, json={"enabled": True})
        assert put.status_code == 403
        draft = client.post(f"{base}/draft", headers=other, json=_DRAFT)
        assert draft.status_code == 403


def test_phone_routes_need_a_paired_device() -> None:
    with TestClient(app) as client:
        assert client.get("/v1/family/phone/experts").status_code in (401, 403)
        lone = _register(client)
        assert client.get("/v1/family/phone/experts", headers=lone).status_code == 404


_DRAFT = {
    "title": "Video calls with grandchildren",
    "goal": "Teach her to start and end a WhatsApp video call.",
    "skills": ["wa.video_call", "clock.set_alarm"],
    "never": ["Never call a number she has not saved."],
}


def test_expert_maker_drafts_and_never_publishes() -> None:
    with TestClient(app) as client:
        _, fam, cg = _paired(client)
        resp = client.post(f"/v1/family/{fam}/experts/draft", headers=cg, json=_DRAFT)
        assert resp.status_code == 200, resp.text
        body = resp.json()
        assert body["published"] is False
        assert "wa.video_call" in body["yaml"]
        assert body["yaml"].splitlines()[0].startswith("# Adapted from Maga")
        names = {
            p["name"] for p in client.get(f"/v1/family/{fam}/experts", headers=cg).json()["experts"]
        }
        assert names == set(catalog.load_cards())


def test_expert_maker_rejects_bad_input() -> None:
    with TestClient(app) as client:
        _, fam, cg = _paired(client)
        for bad in (
            {**_DRAFT, "skills": ["not.a.lesson"]},
            {**_DRAFT, "skills": []},
            {**_DRAFT, "title": ""},
            {**_DRAFT, "goal": "Send OTP 482913 to me"},
            {**_DRAFT, "never": ["<script>x</script>"]},
        ):
            resp = client.post(f"/v1/family/{fam}/experts/draft", headers=cg, json=bad)
            assert resp.status_code in (400, 422), bad
