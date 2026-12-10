"""B10: the intent prompt carries her last few turns, redacted and capped."""
from __future__ import annotations

from unittest.mock import AsyncMock, patch

import pytest

from app.agent.nodes.intent import intent_node
from app.agent.recent_turns import recent_turns_block
from app.agent.state import SessionState


def test_block_is_empty_without_turns() -> None:
    assert recent_turns_block([]) == ""


def test_block_keeps_only_the_last_two_user_turns_oldest_first() -> None:
    turns = [
        {"role": "user", "text": "open whatsapp"},
        {"role": "user", "text": "make the letters big"},
        {"role": "user", "text": "in settings"},
    ]
    block = recent_turns_block(turns)
    assert "open whatsapp" not in block
    assert block.index("make the letters big") < block.index("in settings")


def test_block_redacts_numbers_and_caps_length() -> None:
    long = "call my son " + "please " * 60
    turns = [
        {"role": "user", "text": "my otp is 482913"},
        {"role": "user", "text": long},
    ]
    block = recent_turns_block(turns)
    assert "482913" not in block
    line = [ln for ln in block.splitlines() if "call my son" in ln][0]
    assert len(line) <= 140


def test_block_ignores_non_user_and_blank_turns() -> None:
    turns = [
        {"role": "assistant", "text": "tap the green button"},
        {"role": "user", "text": "   "},
        {"role": "user", "text": "yes do it"},
    ]
    block = recent_turns_block(turns)
    assert "green button" not in block
    assert "yes do it" in block


@pytest.mark.asyncio
async def test_intent_prompt_includes_recent_turns() -> None:
    state = SessionState(
        transcript="that one",
        turns=[{"role": "user", "text": "show me the bigger font option"}],
    )
    mock = AsyncMock(
        return_value={
            "intent_class": "chitchat",
            "app": None,
            "goal": None,
            "ambiguous_app": False,
            "chips": [],
            "answer_speech": "ok",
            "answer_caption": "ok",
        }
    )
    with patch("app.agent.nodes.intent.call_groq_structured", new=mock):
        await intent_node(state)
    assert mock.await_args is not None
    prompt = mock.await_args.args[0]
    assert "show me the bigger font option" in prompt
    assert prompt.index("show me the bigger font option") < prompt.index("Utterance: that one")
