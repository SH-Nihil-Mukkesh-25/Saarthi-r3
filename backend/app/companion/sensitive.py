"""Sensitive-number patterns for the companion layer (server side).

The phone redacts before sending; the server re-redacts as defence in depth, so an OTP, PIN,
Aadhaar, PAN, card or account number never reaches an LLM prompt, a log line or a stored row.
Mirror of `ai.saarthi.screen.Redactor.redactForCompanion` on Android.
"""

from __future__ import annotations

import re

_SENSITIVE_WORDS = (
    r"(?:otp|one[\s-]*time|code|passcode|password|pin|cvv"
    r"|ஓடிபி|ஒருமுறை|குறியீடு|கடவுச்சொல்|பின்"
    r"|ओटीपी|कोड|पासवर्ड|पिन)"
)
# 4-8 digit run within 30 characters of an OTP/PIN word, either side.
OTP_NEAR_WORD = re.compile(
    rf"{_SENSITIVE_WORDS}[^\d]{{0,30}}(?<!\d)\d{{4,8}}(?!\d)"
    rf"|(?<!\d)\d{{4,8}}(?!\d)[^\d]{{0,30}}{_SENSITIVE_WORDS}",
    re.IGNORECASE,
)
AADHAAR = re.compile(r"(?<!\d)\d{4}[\s-]?\d{4}[\s-]?\d{4}(?!\d)")
PAN = re.compile(r"\b[A-Za-z]{5}\d{4}[A-Za-z]\b")
CARD_CANDIDATE = re.compile(r"(?<!\d)\d(?:[\s-]?\d){12,18}(?!\d)")
ACCOUNT = re.compile(r"(?<!\d)\d{9,18}(?!\d)")
# Catch-all for companion bodies: any run of 4+ digits, spaced or dashed groups included.
ANY_DIGIT_RUN = re.compile(r"(?<!\d)\d(?:[\s-]?\d){3,}(?!\d)")
_DIGITS_ONLY = re.compile(r"\D")


def luhn_ok(number: str) -> bool:
    digits = _DIGITS_ONLY.sub("", number)
    if not 13 <= len(digits) <= 19:
        return False
    total = 0
    for i, ch in enumerate(reversed(digits)):
        d = int(ch)
        if i % 2 == 1:
            d *= 2
            if d > 9:
                d -= 9
        total += d
    return total % 10 == 0


def _mask_otp(match: re.Match[str]) -> str:
    return re.sub(r"\d{4,8}", "[otp]", match.group(0))


def _mask_card(match: re.Match[str]) -> str:
    return "[card]" if luhn_ok(match.group(0)) else match.group(0)


def redact_for_companion(raw: str) -> str:
    """Mask every sensitive number. Ends with a catch-all so no 4+ digit run survives."""
    text = OTP_NEAR_WORD.sub(_mask_otp, raw)
    text = PAN.sub("[pan]", text)
    text = CARD_CANDIDATE.sub(_mask_card, text)
    text = AADHAAR.sub("[aadhaar]", text)
    text = ACCOUNT.sub("[account]", text)
    return ANY_DIGIT_RUN.sub("[num]", text)


def contains_sensitive(value: str) -> bool:
    """True when a value looks like an OTP, PIN, ID, card or account number (any 4+ digit run)."""
    return bool(ANY_DIGIT_RUN.search(value) or PAN.search(value))
