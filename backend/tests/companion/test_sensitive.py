"""Server-side companion redaction: no sensitive digit run survives into a request body."""

from __future__ import annotations

import random
import re

import pytest

from app.companion.sensitive import contains_sensitive, luhn_ok, redact_for_companion

_DIGIT_RUN = re.compile(r"\d{4,}")


@pytest.mark.parametrize(
    "raw",
    [
        "Your OTP is 482913. Do not share it.",
        "482913 is your one time password",
        "உங்கள் ஓடிபி 5521 யாருடனும் பகிர வேண்டாம்",
        "आपका ओटीपी 778812 है",
        "Aadhaar 2345 6789 0123 linked",
        "Aadhaar 234567890123",
        "PAN ABCDE1234F please verify",
        "card 4111 1111 1111 1111 blocked",
        "account no 123456789012 frozen",
        "enter UPI PIN 1234 to receive money",
    ],
)
def test_known_sensitive_values_are_masked(raw: str) -> None:
    out = redact_for_companion(raw)
    assert not _DIGIT_RUN.search(out), out
    assert "ABCDE1234F" not in out


def test_words_survive_redaction() -> None:
    out = redact_for_companion("KYC expired, account will be blocked today, share OTP 9911")
    assert "KYC expired" in out
    assert "blocked today" in out
    assert "9911" not in out


def test_property_no_sensitive_digit_run_survives() -> None:
    rng = random.Random(20261210)
    words = ["otp", "code", "pin", "account", "card", "aadhaar", "hello", "bank", "ओटीपी", "ஓடிபி"]
    for _ in range(500):
        parts: list[str] = []
        for _ in range(rng.randint(1, 8)):
            if rng.random() < 0.5:
                parts.append(rng.choice(words))
            else:
                n = rng.randint(4, 19)
                digits = "".join(rng.choice("0123456789") for _ in range(n))
                if rng.random() < 0.3 and n >= 8:
                    digits = " ".join(digits[i : i + 4] for i in range(0, n, 4))
                parts.append(digits)
        out = redact_for_companion(" ".join(parts))
        assert not _DIGIT_RUN.search(out), out
        assert not re.search(r"\d{4}[\s-]\d{4}", out), out


def test_luhn() -> None:
    assert luhn_ok("4111111111111111")
    assert not luhn_ok("4111111111111112")


@pytest.mark.parametrize(
    "value,expected",
    [
        ("small white tablet", False),
        ("wa_send_photo", False),
        ("482913", True),
        ("ABCDE1234F", True),
        ("2345 6789 0123", True),
        ("Morning dose 8", False),
    ],
)
def test_contains_sensitive(value: str, expected: bool) -> None:
    assert contains_sensitive(value) is expected
