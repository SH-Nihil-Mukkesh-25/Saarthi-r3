"""Text preparation before TTS: language reconcile, locale, number/currency reading, tone tags."""

from __future__ import annotations

import pytest

from app.integrations.voice.text import (
    DEFAULT_TONE,
    locale_for,
    normalize_for_tts,
    reconcile_tts_language,
    tone_for,
)


def test_reconcile_tts_language_prevents_script_mismatch() -> None:
    assert reconcile_tts_language("amount यहाँ भरिए", "hi") == "hi"
    assert reconcile_tts_language("WhatsApp திறக்கவும்", "ta_mixed") == "ta"
    assert reconcile_tts_language("settings open pannunga", "ta_mixed") == "en"
    assert reconcile_tts_language("வணக்கம்", "en") == "ta"


@pytest.mark.parametrize(
    ("lang", "locale"),
    [("en", "en-IN"), ("ta", "ta-IN"), ("ta_mixed", "ta-IN"), ("hi", "hi-IN"), ("xx", "en-IN")],
)
def test_locale_for_maps_saarthi_codes(lang: str, locale: str) -> None:
    assert locale_for(lang) == locale


def test_long_number_is_read_digit_by_digit_in_english() -> None:
    assert normalize_for_tts("Your OTP is 482913.", "en-IN") == "Your OTP is 4 8 2 9 1 3."


def test_long_number_becomes_hindi_digit_words() -> None:
    assert normalize_for_tts("आपका ओटीपी 482913 है", "hi-IN") == "आपका ओटीपी चार आठ दो नौ एक तीन है"


def test_long_number_becomes_tamil_digit_words() -> None:
    assert normalize_for_tts("எண் 98409", "ta-IN") == "எண் ஒன்பது எட்டு நான்கு பூஜ்ஜியம் ஒன்பது"


@pytest.mark.parametrize("text", ["Step 3 of 4", "Enter 1234", "Version 2.5.1"])
def test_short_numbers_are_left_to_the_provider(text: str) -> None:
    assert normalize_for_tts(text, "en-IN") == text


@pytest.mark.parametrize(
    ("text", "locale", "expected"),
    [
        ("Pay ₹500 now", "en-IN", "Pay 500 rupees now"),
        ("Pay Rs. 1,500 now", "en-IN", "Pay 1500 rupees now"),
        ("₹500 भेजिए", "hi-IN", "500 रुपये भेजिए"),
        ("₹500 அனுப்புங்கள்", "ta-IN", "500 ரூபாய் அனுப்புங்கள்"),
        ("Costs ₹140-190", "en-IN", "Costs 140 to 190 rupees"),
        ("₹140-190", "hi-IN", "140 से 190 रुपये"),
    ],
)
def test_rupee_amounts_are_spoken_as_amounts(text: str, locale: str, expected: str) -> None:
    assert normalize_for_tts(text, locale) == expected


def test_large_rupee_amount_is_not_read_digit_by_digit() -> None:
    assert normalize_for_tts("Send ₹1,00,000", "en-IN") == "Send 100000 rupees"


@pytest.mark.parametrize(
    "text",
    [
        "This looks like a scam. Do not share your OTP.",
        "यह धोखा है, OTP शेयर मत कीजिए",
        "இது மோசடி, OTP பகிர வேண்டாம்",
    ],
)
def test_scam_warnings_get_a_firm_tone(text: str) -> None:
    assert tone_for(text) == "[serious, firm but kind]"


def test_success_gets_a_happy_tone() -> None:
    assert tone_for("Well done! The message is sent.") == "[warmly, happy]"


def test_plain_step_gets_the_default_tone() -> None:
    assert tone_for("Tap the green button.") == DEFAULT_TONE
