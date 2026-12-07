"""Warm AI-transparent persona and non-phone/health warm decline helpers."""
from __future__ import annotations

import re
from typing import Any

from app.agent.intent_fidelity import resolve_literal_package
from app.agent.schemas import AskDirective, SpeakDirective

_IDENTITY_RE = re.compile(
    r"(?:"
    r"are\s+you\s+(?:a\s+)?(?:real\s+)?(?:person|human|doctor|robot|bot|ai)"
    r"|who\s+are\s+you"
    r"|நீங்கள்\s+யார்"
    r"|நீ\s+மனிதனா"
    r"|आप\s+कौन\s+हैं"
    r"|क्या\s+आप\s+(?:इंसान|डॉक्टर)"
    r")",
    re.I,
)

_PHONE_TASK_ALLOW_RE = re.compile(
    r"\b(?:alarm|timer|clock|dialer|call|phone\s+app|set\s+reminder|open\s+[a-z]+)\b"
    r"|அலாரம்|கால்|திற"
    r"|अलार्म|कॉल|खोलें",
    re.I,
)

_HEALTH_MEDICAL_RE = re.compile(
    r"(?:"
    r"\b(?:medicine|medicines|tablet|tablets|pill|pills|dosage|dose|paracetamol|dolo"
    r"|ibuprofen|antibiotic|fever|headache|chest\s+pain|stomach\s+pain|blood\s+pressure"
    r"|diabetes|insulin|symptom|symptoms|prescription|diagnosed|take\s+this\s+drug)\b"
    r"|மாத்திரை|மருந்து|காய்ச்சல்|தலைவலி|நெஞ்சு\s*வலி|சர்க்கரை\s*நோய்"
    r"|दवा|दवाई|गोली|बुखार|सिरदर्द|सीने\s*में\s*दर्द|शुगर|ब्लड\s*प्रेशर"
    r")",
    re.I,
)


def _health_refusal_chips(language: str) -> list[str]:
    lang = (language or "en").lower()
    if lang in ("ta", "ta_mixed"):
        return ["Clock-la alarm veikka", "Doctor alladhu family-ku call"]
    if lang == "hi":
        return ["Clock में अलार्म लगाएँ", "डॉक्टर या परिवार को कॉल करें"]
    return ["Set medicine alarm in Clock", "Call a family member"]


def build_health_refusal_directive(language: str = "en") -> dict[str, Any]:
    """Decline medical Q&A warmly, refer to doctor/family, and offer safe phone teaching."""
    lang = (language or "en").lower()
    chips = _health_refusal_chips(lang)
    if lang in ("ta", "ta_mixed"):
        return AskDirective(
            speech_text="Naan AI phone guide, maruthuvar illai. Doctor alladhu family-a kelunga.",
            caption_text=(
                "I am Saarthi AI, not a doctor. Please ask your doctor or family about "
                "medicines. I can teach you to set a medicine alarm or call them."
            ),
            chips=chips,
        ).model_dump()
    if lang == "hi":
        return AskDirective(
            speech_text="मैं सारथी AI हूँ, डॉक्टर नहीं। दवा के लिए डॉक्टर या परिवार से पूछें।",
            caption_text=(
                "मैं सारथी AI हूँ, डॉक्टर नहीं। दवा की सलाह के लिए कृपया डॉक्टर या परिवार से बात करें। "
                "मैं आपको फ़ोन पर अलार्म लगाना या कॉल करना सिखा सकता हूँ।"
            ),
            chips=chips,
        ).model_dump()
    return AskDirective(
        speech_text="I am an AI phone guide, not a doctor. Ask your doctor or family.",
        caption_text=(
            "I am Saarthi AI, not a doctor or pharmacist, so I cannot give medical advice. "
            "Please ask your doctor or family — and I can teach you how to set an alarm "
            "or call them."
        ),
        chips=chips,
    ).model_dump()


def build_identity_directive(language: str = "en") -> dict[str, Any]:
    """Identify transparently as Saarthi AI phone teacher."""
    lang = (language or "en").lower()
    if lang in ("ta", "ta_mixed"):
        return SpeakDirective(
            speech_text="Naan Saarthi AI, ungal phone guide. Enna app-la udhavi venum?",
            caption_text=(
                "Vanakkam! I am Saarthi AI, an automated phone guide — not a human or doctor. "
                "Tell me what you want to do on your phone, and I will show each tap."
            ),
        ).model_dump()
    if lang == "hi":
        return SpeakDirective(
            speech_text="नमस्ते! मैं सारथी AI हूँ, आपका फ़ोन गाइड। बताइए क्या मदद करूँ?",
            caption_text=(
                "नमस्ते! मैं सारथी AI हूँ (इंसान या डॉक्टर नहीं)। "
                "बताइए फ़ोन में क्या करना है, मैं हर कदम दिखाऊँगा।"
            ),
        ).model_dump()
    return SpeakDirective(
        speech_text="Hi! I am Saarthi AI, your phone teacher. Ask me any phone task.",
        caption_text=(
            "Hi! I am Saarthi AI, an automated phone teacher (not a human or doctor). "
            "Tell me what you want to do on your phone, and I will highlight where to tap."
        ),
    ).model_dump()


def build_out_of_scope_directive(transcript: str, language: str = "en") -> dict[str, Any]:
    """Redirect general non-phone Q&A warmly while keeping AI identity transparent."""
    if _HEALTH_MEDICAL_RE.search(transcript or ""):
        return build_health_refusal_directive(language)
    lang = (language or "en").lower()
    if lang in ("ta", "ta_mixed"):
        return SpeakDirective(
            speech_text="Naan AI phone guide. Phone apps matrum settings pathi mattum solluven.",
            caption_text=(
                "I am Saarthi AI — I only teach how to use your phone step by step. "
                "For other topics, please ask a trusted family member."
            ),
        ).model_dump()
    if lang == "hi":
        return SpeakDirective(
            speech_text="मैं सारथी AI हूँ। मैं केवल फ़ोन चलाना सिखाता हूँ।",
            caption_text=(
                "मैं सारथी AI हूँ और सिर्फ़ फ़ोन के ऐप व सेटिंग्स सिखाता हूँ। "
                "अन्य सवालों के लिए कृपया परिवार के किसी सदस्य से पूछें।"
            ),
        ).model_dump()
    return SpeakDirective(
        speech_text="I am Saarthi AI, a phone teacher. Ask me about any phone app.",
        caption_text=(
            "I am Saarthi AI, a phone-teaching guide rather than a general assistant. "
            "Ask a family member about outside topics, or ask me how to use any app."
        ),
    ).model_dump()


def build_non_phone_response(
    transcript: str, *, language: str = "en"
) -> tuple[str, dict[str, Any]] | None:
    """Handle explicit identity and non-phone medical queries before task routing."""
    cleaned = (transcript or "").strip()
    if not cleaned:
        return None
    if _IDENTITY_RE.search(cleaned):
        return ("chitchat", build_identity_directive(language))

    # Do not block genuine phone tasks like "Set medicine alarm in Clock".
    if _HEALTH_MEDICAL_RE.search(cleaned):
        if _PHONE_TASK_ALLOW_RE.search(cleaned) or resolve_literal_package(cleaned) is not None:
            return None
        return ("out_of_scope", build_health_refusal_directive(language))
    return None
