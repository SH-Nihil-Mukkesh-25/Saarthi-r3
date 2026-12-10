"""A02: reply in the language she spoke this turn, decided by the transcript's script."""
from __future__ import annotations

from app.agent.schemas import Preferences
from app.agent.spoken_language import prefs_for_turn, spoken_script_language


def test_tamil_script_is_tamil() -> None:
    assert spoken_script_language("வாட்ஸ்அப் திற") == "ta"


def test_devanagari_is_hindi() -> None:
    assert spoken_script_language("व्हाट्सएप खोलो") == "hi"


def test_latin_text_decides_nothing() -> None:
    assert spoken_script_language("open whatsapp") is None
    assert spoken_script_language("ok") is None
    assert spoken_script_language("") is None


def test_mixed_scripts_decide_nothing() -> None:
    assert spoken_script_language("வாட்ஸ்அப் खोलो") is None


def test_a_single_stray_letter_decides_nothing() -> None:
    assert spoken_script_language("WhatsApp க") is None


def test_code_mixed_tamil_with_english_words_is_tamil() -> None:
    assert spoken_script_language("WhatsApp-ல font பெரிசா") == "ta"


def test_english_user_speaking_hindi_gets_hindi_this_turn() -> None:
    saved = Preferences(language="en", caption_script="english")
    turn = prefs_for_turn(saved, "दवाई का समय कब है")
    assert turn.language == "hi"
    assert turn.caption_script == "devanagari"
    assert saved.language == "en"  # the saved setting is untouched


def test_hindi_user_speaking_tamil_gets_tamil() -> None:
    turn = prefs_for_turn(Preferences(language="hi", caption_script="devanagari"), "மருந்து நேரம்")
    assert (turn.language, turn.caption_script) == ("ta", "tamil")


def test_latin_turn_keeps_saved_language() -> None:
    saved = Preferences(language="hi", caption_script="devanagari")
    assert prefs_for_turn(saved, "ok yes") is saved


def test_ta_mixed_user_speaking_tamil_script_stays_ta_mixed() -> None:
    saved = Preferences(language="ta_mixed", caption_script="latin")
    assert prefs_for_turn(saved, "வாட்ஸ்அப் திற") is saved


def test_other_settings_carry_over() -> None:
    saved = Preferences(language="en", caption_script="english", speech_rate=0.7)
    assert prefs_for_turn(saved, "मदद करो").speech_rate == 0.7
