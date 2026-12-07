"""Zero-LLM 'why this step' teaching helpers and completion encouragement (T1 / T4)."""
from __future__ import annotations

import re

_CONTROL_REASONS: tuple[tuple[tuple[str, ...], str, str, str], ...] = (
    (
        ("more options", "three dots", "overflow", "menu"),
        "This opens hidden menu options.",
        "இது கூடுதல் விருப்பங்கள் உள்ள மெனுவைத் திறக்கும்.",
        "यह अतिरिक्त विकल्पों वाला मेनू खोलता है।",
    ),
    (
        ("settings", "preferences", "gear"),
        "This opens settings to change options.",
        "இது விருப்பங்களை மாற்ற அமைப்புகளைத் திறக்கும்.",
        "यह बदलाव करने के लिए सेटिंग्स खोलता है।",
    ),
    (
        ("search", "find", "magnifying"),
        "This lets you search without scrolling.",
        "இது ஸ்க்ரோல் செய்யாமல் தேட உதவும்.",
        "यह बिना स्क्रॉल किए खोजने में मदद करता है।",
    ),
    (
        ("captions", "subtitles", "cc"),
        "This turns video text captions on.",
        "இது வீடியோவில் எழுத்து விளக்கத்தை இயக்கும்.",
        "यह वीडियो में कैप्शन चालू करता है।",
    ),
    (
        ("back", "navigate up", "close"),
        "This takes you back safely one screen.",
        "இது உங்களை பாதுகாப்பாக முந்தைய திரைக்கு அழைத்துச் செல்லும்.",
        "यह आपको सुरक्षित रूप से पिछली स्क्रीन पर ले जाता है।",
    ),
    (
        ("font size", "display size", "text size"),
        "This lets you make text bigger.",
        "இது எழுத்துக்களைப் பெரிதாக்க உதவும்.",
        "यह अक्षरों को बड़ा करने में मदद करता है।",
    ),
)


def _cap_words(text: str, max_words: int = 12) -> str:
    cleaned = re.sub(r"\s+", " ", (text or "").strip())
    words = cleaned.split(" ")
    if len(words) <= max_words:
        return cleaned
    return " ".join(words[:max_words]).rstrip(",;:") + "."


def synthesize_why_text(
    *,
    action: str = "tap",
    target_label: str | None = None,
    language: str = "en",
    existing_why: str | None = None,
) -> str:
    """Return a concise <=12-word teaching rationale in EN / TA / HI / ta_mixed."""
    if existing_why and existing_why.strip():
        return _cap_words(existing_why)

    lang = (language or "en").strip().lower()
    lbl = (target_label or "").strip()
    low = lbl.lower()

    if action in ("scroll_down", "scroll_up"):
        if lang == "ta":
            return "கீழே மறைந்திருக்கும் விருப்பங்களைப் பார்க்க ஸ்க்ரோல் செய்கிறோம்."
        if lang == "hi":
            return "नीचे छिपे विकल्प देखने के लिए स्क्रॉल कर रहे हैं।"
        return "This brings hidden options into view on screen."

    for keywords, en_msg, ta_msg, hi_msg in _CONTROL_REASONS:
        if any(kw in low for kw in keywords):
            if lang == "ta":
                return ta_msg
            if lang == "hi":
                return hi_msg
            return en_msg

    short_lbl = lbl[:28].strip() if lbl else "this button"
    if lang == "ta":
        return f"அடுத்த படிக்குச் செல்ல '{short_lbl}' உதவுகிறது."
    if lang == "hi":
        return f"आगे बढ़ने के लिए '{short_lbl}' विकल्प मदद करता है।"
    return _cap_words(f"This opens {short_lbl} so we can do the next step.")


_UNSAFE_PRACTICE_IDS = frozenset(
    {
        "wa.send_photo",
        "wa.voice_message",
        "wa.video_call",
        "wa.voice_call",
        "wa.block_contact",
        "phone.call_contact",
        "photos.share_to_whatsapp",
        "contacts.save_number",
    }
)
_UNSAFE_PRACTICE_WORDS = (
    "call ",
    "send ",
    "voice message",
    "share ",
    "block ",
    "delete",
    "pay",
    "transfer",
    "otp",
    "password",
)
_SAFE_PRACTICE_PACKAGES = frozenset(
    {"com.android.settings", "com.google.android.youtube"}
)
_SAFE_PRACTICE_WORDS = (
    "font",
    "text size",
    "brightness",
    "torch",
    "flashlight",
    "wi-fi",
    "wifi",
    "volume",
    "ringtone",
    "captions",
    "notification",
    "dark mode",
    "display size",
)


def is_safe_practice_task(
    package: str | None,
    goal: str | None,
    recipe_id: str | None = None,
) -> bool:
    """Return True only when a guided task is safe and reversible for self-replay (T3)."""
    rid = (recipe_id or "").strip().lower()
    if rid in _UNSAFE_PRACTICE_IDS:
        return False
    low_goal = f" {(goal or '').strip().lower()} "
    if any(w in low_goal for w in _UNSAFE_PRACTICE_WORDS):
        return False
    pkg = (package or "").strip().lower()
    if pkg in _SAFE_PRACTICE_PACKAGES:
        return True
    return any(w in low_goal for w in _SAFE_PRACTICE_WORDS)

