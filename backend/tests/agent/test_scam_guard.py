"""Tests for B5: EN/TA/HI scam guard on pasted/shared/visible text (zero SMS perms)."""
from __future__ import annotations

from pathlib import Path
from unittest.mock import AsyncMock, patch

import pytest

from app.agent.nodes.intent import intent_node
from app.agent.prompts.scam_guard import assess_scam_text_with_llm, classify_scam_text
from app.agent.schemas import Preferences
from app.agent.state import SessionState


def test_b5_high_confidence_en_ta_hi_scam_rules_skip_llm() -> None:
    high_samples = [
        ("URGENT: Your KYC expired. Account blocked today. Click http://bit.ly/x", "fake_kyc"),
        (
            "Police digital arrest warrant issued for customs parcel. Stay on video call",
            "digital_arrest",
        ),
        ("You won Rs 25 lakh lottery! Pay fee to claim your prize", "lottery_prize"),
        ("Download support_app.apk now and share your OTP", "apk_or_otp"),
        ("உங்கள் வங்கி கணக்கு முடக்கப்படும், உடனே கேஒய்சி புதுப்பிக்கவும்", "fake_kyc"),
        ("आप पर डिजिटल अरेस्ट वारंट है, तुरंत पैसे भेजें वरना गिरफ्तारी होगी", "digital_arrest"),
    ]
    for sample, _expected_hint in high_samples:
        res = classify_scam_text(sample)
        assert res.level == "high", f"Expected high risk for: {sample}"
        assert res.signals


def test_b5_safe_tasks_never_trigger_scam_guard() -> None:
    safe_samples = [
        "Open WhatsApp and increase font size",
        "Turn on Wi-Fi in Settings",
        "YouTube-la Tamil songs podunga",
        "बच्चों को कॉल करना है",
    ]
    for sample in safe_samples:
        res = classify_scam_text(sample)
        assert res.level == "none"


@pytest.mark.asyncio
async def test_b5_weak_signal_escalates_to_20b_fast_tier_and_warns_user() -> None:
    state = SessionState(
        session_id="sess_scam_1",
        install_id="inst_1",
        event_type="UTTERANCE",
        transcript="Someone called from customs parcel office asking me to transfer urgent money?",
        prefs=Preferences(language="en"),
    )
    with patch(
        "app.agent.prompts.scam_guard.call_groq_structured",
        new=AsyncMock(
            return_value={
                "is_scam": True,
                "category": "digital_arrest",
                "reason": "Parcel arrest payment pressure",
            }
        ),
    ) as llm_mock:
        out = await intent_node(state)

    assert llm_mock.await_count == 1
    assert llm_mock.await_args is not None
    assert llm_mock.await_args.kwargs.get("tier") == "fast"
    assert out["directive"]["type"] == "SPEAK"
    assert "scam" in out["directive"]["caption_text"].lower()
    assert out["intent_class"] == "scam_warning"


@pytest.mark.asyncio
async def test_b5_assess_weak_benign_context_allows_safe_20b_override() -> None:
    with patch(
        "app.agent.prompts.scam_guard.call_groq_structured",
        new=AsyncMock(return_value={"is_scam": False, "category": "none", "reason": "Movie plot"}),
    ):
        assessment = await assess_scam_text_with_llm(
            "Explain what a customs parcel fee means in normal courier delivery",
            language="en",
        )
    assert not assessment.is_scam


def test_b5_manifest_has_zero_sms_or_notification_listener_permissions() -> None:
    manifest = (
        Path(__file__).resolve().parents[3]
        / "mobile"
        / "android"
        / "app"
        / "src"
        / "main"
        / "AndroidManifest.xml"
    ).read_text(encoding="utf-8")
    for forbidden in (
        "RECEIVE_SMS",
        "READ_SMS",
        "BIND_NOTIFICATION_LISTENER_SERVICE",
        "NotificationListenerService",
    ):
        assert forbidden not in manifest
