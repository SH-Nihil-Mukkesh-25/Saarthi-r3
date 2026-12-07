"""Failing tests first for B2b: T3 safe practice guard & T5 verified 15-task curriculum."""
from __future__ import annotations

import json
from pathlib import Path

from app.agent.prompts.teaching import is_safe_practice_task
from app.recipes.starter_curriculum import STARTER_CURRICULUM, curriculum_for_tier


def test_t5_starter_curriculum_has_15_tasks_verified_against_seed() -> None:
    seed_path = (
        Path(__file__).resolve().parents[2]
        / "app"
        / "recipes"
        / "seed"
        / "saarthi_kb_seed_v1.json"
    )
    seed = json.loads(seed_path.read_text(encoding="utf-8"))
    seed_ids = {t["id"] for t in seed["tasks"]}

    assert len(STARTER_CURRICULUM) == 15
    assert len({item["id"] for item in STARTER_CURRICULUM}) == 15

    tiers = {item["tier"] for item in STARTER_CURRICULUM}
    assert tiers == {"everyday_basics", "family_media", "staying_safe"}
    assert len(curriculum_for_tier("everyday_basics")) >= 5
    assert len(curriculum_for_tier("family_media")) >= 5
    assert len(curriculum_for_tier("staying_safe")) >= 2

    for item in STARTER_CURRICULUM:
        assert item["title"]["en"] and item["title"]["ta"] and item["title"]["hi"]
        assert item["prompt"]["en"] and item["prompt"]["ta"] and item["prompt"]["hi"]
        if item["id"] != "clock.set_alarm":
            assert item["id"] in seed_ids, f"{item['id']} missing from saarthi_kb_seed_v1.json"


def test_t3_safe_practice_excludes_external_and_irreversible_actions() -> None:
    assert is_safe_practice_task("com.android.settings", "Increase font size", "sys.font_size")
    assert is_safe_practice_task("com.google.android.youtube", "Turn on captions", "yt.captions")
    assert is_safe_practice_task("com.whatsapp", "Increase chat text size", "wa.font_size")

    assert not is_safe_practice_task("com.whatsapp", "Send a voice message", "wa.voice_message")
    assert not is_safe_practice_task("com.google.android.dialer", "Call Amma", "phone.call_contact")
    assert not is_safe_practice_task("com.whatsapp", "Block suspicious number", "wa.block_contact")
    assert not is_safe_practice_task(
        "com.google.android.apps.photos",
        "Share photo",
        "photos.share_to_whatsapp",
    )
