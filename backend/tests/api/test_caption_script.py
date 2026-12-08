"""B-22: each language's default caption script is its own script (owner decision 2026-12-09)."""

from app.agent.schemas import Preferences
from app.api.v1.sessions import caption_script_for


def test_default_script_per_language():
    assert caption_script_for("en") == "english"
    assert caption_script_for("ta") == "tamil"
    assert caption_script_for("ta_mixed") == "tamil"
    assert caption_script_for("hi") == "devanagari"


def test_preferences_accept_devanagari():
    prefs = Preferences(language="hi", caption_script="devanagari")
    assert prefs.caption_script == "devanagari"


def test_romanized_still_allowed():
    assert Preferences(language="hi", caption_script="latin").caption_script == "latin"
