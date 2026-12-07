"""EN/TA/HI scam-text detection for user-pasted, shared, or visible screen messages."""
from __future__ import annotations

import re
from dataclasses import dataclass

from app.integrations.groq_client import call_groq_structured

_SCAM_CHECK_SCHEMA: dict[str, object] = {
    "type": "object",
    "properties": {
        "is_scam": {"type": "boolean"},
        "category": {
            "type": "string",
            "enum": [
                "digital_arrest",
                "fake_kyc",
                "apk_or_otp",
                "lottery_prize",
                "urgent_money",
                "none",
            ],
        },
        "reason": {"type": "string"},
    },
    "required": ["is_scam", "category", "reason"],
    "additionalProperties": False,
}


@dataclass(frozen=True)
class ScamHeuristicResult:
    level: str  # "high" | "weak" | "none"
    category: str
    signals: tuple[str, ...]


@dataclass(frozen=True)
class ScamVerdict:
    is_scam: bool
    category: str
    reason: str
    speech_text: str
    caption_text: str


_HIGH_RULES: tuple[tuple[str, tuple[re.Pattern[str], ...]], ...] = (
    (
        "digital_arrest",
        (
            re.compile(r"digital\s+arrest|cyber\s*(?:crime|police).{0,25}arrest", re.I),
            re.compile(
                r"(?:cbi|police|court|customs).{0,35}(?:warrant|video\s+call|stay\s+on\s+call)",
                re.I,
            ),
            re.compile(r"டிஜிட்டல்\s*கைது|சைபர்\s*(?:போலீஸ்|காவல்).{0,25}கைது"),
            re.compile(r"डिजिटल\s*अरेस्ट|सुप्रीम\s*कोर्ट\s*वारंट|गिरफ्तारी\s*होगी"),
        ),
    ),
    (
        "fake_kyc",
        (
            re.compile(
                r"(?:kyc|sim|bank\s*account|account).{0,35}(?:expired|blocked|suspended|deactivat|update\s+immediately)",
                re.I,
            ),
            re.compile(r"(?:http|https|bit\.ly|tinyurl).{0,40}(?:kyc|bank|verify|pan)", re.I),
            re.compile(r"(?:கேஒய்சி|வங்கி\s*கணக்கு|சிம்).{0,35}(?:முடக்க|புதுப்பிக்க|நிறுத்த)"),
            re.compile(r"(?:केवाईसी|बैंक\s*खाता|सिम).{0,35}(?:बंद|अपडेट|ब्लॉक)"),
        ),
    ),
    (
        "apk_or_otp",
        (
            re.compile(
                r"\.apk\b|(?:download|install).{0,20}\b(?:apk|anydesk|teamviewer|quicksupport)\b",
                re.I,
            ),
            re.compile(r"(?:share|send|tell|give|forward)\s+(?:your\s+|me\s+)?otp\b", re.I),
            re.compile(r"scan\s+qr\s+to\s+(?:receive|get)\s+(?:money|cash|refund)", re.I),
            re.compile(r"(?:ஏபிகே|ஓடிபி).{0,25}(?:பதிவிறக்க|பகிர|அனுப்ப)"),
            re.compile(r"(?:\.apk|एपीके|ओटीपी|otp).{0,25}(?:डाउनलोड|बताएं|भेजें|शेयर)", re.I),
        ),
    ),
    (
        "lottery_prize",
        (
            re.compile(
                r"(?:won|winner|congratulations).{0,35}(?:lottery|prize|lakh|crore|reward)",
                re.I,
            ),
            re.compile(r"(?:pay|fee|deposit).{0,25}claim.{0,20}(?:prize|lottery|reward)", re.I),
            re.compile(r"(?:பரிசு|லாட்டரி).{0,25}(?:வென்று|கட்டணம்)"),
            re.compile(r"(?:लॉटरी|इनाम).{0,25}(?:जीती|जीते|फीस|कलेम)"),
        ),
    ),
)

_WEAK_SIGNALS: tuple[tuple[str, re.Pattern[str]], ...] = (
    ("customs_parcel", re.compile(r"\bcustoms\s+parcel\b|\bcourier\s+held\b", re.I)),
    ("police_threat", re.compile(r"\barrest\s+warrant\b|\bcyber\s+crime\s+department\b", re.I)),
    ("urgent_transfer", re.compile(r"\burgent\s+(?:money|transfer|fine|payment)\b", re.I)),
    ("unsolicited_prize", re.compile(r"\bclaim\s+your\s+prize\b|\bunclaimed\s+reward\b", re.I)),
    ("suspicious_link", re.compile(r"\bverify\s+your\s+account\b.{0,25}http", re.I)),
)


def classify_scam_text(text: str) -> ScamHeuristicResult:
    """Classify user-provided or visible screen text with zero network/LLM cost for clear cases."""
    stripped = (text or "").strip()
    if not stripped:
        return ScamHeuristicResult(level="none", category="none", signals=())

    matched_signals: list[str] = []
    first_cat = "none"
    for cat, patterns in _HIGH_RULES:
        for pat in patterns:
            if pat.search(stripped):
                if first_cat == "none":
                    first_cat = cat
                matched_signals.append(cat)
                break
    if matched_signals:
        return ScamHeuristicResult(
            level="high",
            category=first_cat,
            signals=tuple(dict.fromkeys(matched_signals)),
        )

    weak_hits = [name for name, pat in _WEAK_SIGNALS if pat.search(stripped)]
    if weak_hits:
        return ScamHeuristicResult(
            level="weak",
            category=weak_hits[0],
            signals=tuple(weak_hits),
        )
    return ScamHeuristicResult(level="none", category="none", signals=())


def _scam_warning_copy(language: str, category: str) -> tuple[str, str]:
    del category
    lang = (language or "en").lower()
    if lang in ("ta", "ta_mixed"):
        return (
            "Idhu scam pola theriyudhu. Panam anuppadheenga, OTP yaaridamum solladheenga.",
            "Caution: This looks like a scam. Do not pay, install APK apps, "
            "or share OTPs. Ask a trusted family member.",
        )
    if lang == "hi":
        return (
            "यह स्कैम लग रहा है। पैसे न भेजें और किसी को OTP न बताएं। परिवार से पूछें।",
            "Caution: This looks like a scam. Never pay, install APKs, "
            "or share OTPs. Ask a trusted family member.",
        )
    return (
        "Careful, this looks like a scam. Real banks and police never demand money, APKs, or OTPs.",
        "Possible scam warning: Do not pay, tap unknown links, or share OTPs. "
        "Ask a trusted family member.",
    )


async def assess_scam_text_with_llm(
    text: str,
    *,
    language: str = "en",
) -> ScamVerdict:
    """Run local rules first; escalate only ambiguous weak signals to 20B fast tier."""
    heur = classify_scam_text(text)
    if heur.level == "none":
        return ScamVerdict(
            is_scam=False,
            category="none",
            reason="",
            speech_text="",
            caption_text="",
        )
    if heur.level == "high":
        speech, caption = _scam_warning_copy(language, heur.category)
        return ScamVerdict(
            is_scam=True,
            category=heur.category,
            reason=",".join(heur.signals),
            speech_text=speech,
            caption_text=caption,
        )

    prompt = (
        "Check if this message the user shared or asked about is a scam attempt "
        "(digital arrest, fake KYC, .apk malware, prize fee, urgent money/OTP pressure). "
        "Do NOT flag innocent definitions, movie summaries, or genuine phone support questions.\n"
        f"Text: {text[:400]}"
    )
    raw = await call_groq_structured(
        prompt,
        _SCAM_CHECK_SCHEMA,
        tier="fast",
        reasoning_effort="low",
        timeout_seconds=4.0,
        schema_name="scam_check",
    )
    if isinstance(raw, dict) and raw.get("is_scam") is True:
        cat = str(raw.get("category") or heur.category)
        speech, caption = _scam_warning_copy(language, cat)
        return ScamVerdict(
            is_scam=True,
            category=cat,
            reason=str(raw.get("reason") or "suspicious_message"),
            speech_text=speech,
            caption_text=caption,
        )
    return ScamVerdict(
        is_scam=False,
        category="none",
        reason="",
        speech_text="",
        caption_text="",
    )
