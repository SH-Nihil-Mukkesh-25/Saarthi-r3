"""Failing-first tests for B6: warm AI persona and non-phone/health warm declines."""
from __future__ import annotations

from unittest.mock import AsyncMock, patch

import pytest

from app.agent.nodes.intent import answer_node, intent_node
from app.agent.prompts.system_v1 import SYSTEM_PROMPT_V1
from app.agent.schemas import Preferences
from app.agent.state import SessionState


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("transcript", "lang"),
    [
        ("Should I take two paracetamol tablets tonight?", "en"),
        ("What medicine is good for chest pain?", "en"),
        ("காய்ச்சலுக்கு என்ன மாத்திரை சாப்பிடலாம்?", "ta"),
        ("बुखार में कौन सी दवा खाऊं?", "hi"),
    ],
)
async def test_b6_health_questions_decline_warmly_refer_doctor_and_teach_phone(
    transcript: str, lang: str
) -> None:
    state = SessionState(
        session_id="sess_b6",
        install_id="inst_1",
        event_type="UTTERANCE",
        transcript=transcript,
        prefs=Preferences(language=lang),
    )
    with patch("app.agent.nodes.intent.call_groq_structured", new=AsyncMock()) as llm_mock:
        out = await intent_node(state)

    assert llm_mock.await_count == 0
    directive = out["directive"]
    assert directive["type"] == "ASK"
    combined = (directive["caption_text"] + " " + directive["speech_text"]).lower()
    assert any(tok in combined for tok in ("doctor", "family", "மருத்துவர்", "डॉक्टर", "परिवार"))
    assert "ai" in combined or "சாரதி" in combined or "सारथी" in combined
    assert directive.get("chips"), "Should offer helpful phone feature chips like alarm/call"


@pytest.mark.asyncio
async def test_b6_medicine_alarm_task_still_routes_as_phone_task() -> None:
    state = SessionState(
        session_id="sess_b6_alarm",
        install_id="inst_1",
        event_type="UTTERANCE",
        transcript="Set a tablet alarm in Clock for 8 AM",
        prefs=Preferences(language="en"),
    )
    with patch(
        "app.agent.nodes.intent.call_groq_structured",
        new=AsyncMock(
            return_value={
                "intent_class": "task",
                "app": "Clock",
                "goal": "Set alarm for 8 AM",
                "ambiguous_app": False,
                "chips": [],
            }
        ),
    ):
        out = await intent_node(state)

    assert out["intent_class"] == "task"
    assert out["app"] == "Clock"


@pytest.mark.asyncio
async def test_b6_identity_question_and_out_of_scope_keep_ai_transparency() -> None:
    id_state = SessionState(
        session_id="sess_b6_id",
        install_id="inst_1",
        event_type="UTTERANCE",
        transcript="Are you a real doctor or human?",
        prefs=Preferences(language="en"),
    )
    with patch("app.agent.nodes.intent.call_groq_structured", new=AsyncMock()) as llm_mock:
        id_out = await intent_node(id_state)

    assert llm_mock.await_count == 0
    assert id_out["directive"]["type"] == "SPEAK"
    assert "ai" in id_out["directive"]["caption_text"].lower()

    oos_state = SessionState(
        session_id="sess_b6_oos",
        install_id="inst_1",
        event_type="UTTERANCE",
        intent_class="out_of_scope",
        transcript="What is the capital of France?",
        prefs=Preferences(language="en"),
    )
    ans = await answer_node(oos_state)
    assert ans["directive"]["type"] == "SPEAK"
    assert "ai" in ans["directive"]["caption_text"].lower()


def test_b6_system_prompt_states_ai_identity_and_no_medical_advice() -> None:
    lowered = SYSTEM_PROMPT_V1.lower()
    assert "ai" in lowered and ("medical" in lowered or "health" in lowered)
