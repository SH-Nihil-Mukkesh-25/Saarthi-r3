"""POST /v1/scam/check: closed schema, cap, timeout/429 fallback, redaction, no text in logs."""

from __future__ import annotations

import asyncio
import logging
from typing import Any

import pytest
from fastapi.testclient import TestClient

from app.companion.scam import router as scam_router
from app.core.config import get_settings
from app.main import app


def _register(client: TestClient) -> dict[str, str]:
    reg = client.post(
        "/v1/devices/register",
        json={
            "app_version": "0.1.0",
            "android_sdk": 31,
            "device_model": "Redmi",
            "locale": "en-IN",
        },
    )
    assert reg.status_code == 201
    return {"Authorization": f"Bearer {reg.json()['device_token']}"}


def _body(text: str = "Dear customer your account needs attention, reply soon") -> dict[str, Any]:
    return {"redacted_text": text, "source": "sms", "tier1_score": 0.4, "lang": "en"}


def test_llm_verdict_is_returned(monkeypatch: pytest.MonkeyPatch) -> None:
    async def fake(prompt: str) -> dict[str, Any] | None:
        return {"scam_type": "kyc", "confidence": 0.91}

    monkeypatch.setattr(scam_router, "classify_with_llm", fake)
    with TestClient(app) as client:
        res = client.post("/v1/scam/check", headers=_register(client), json=_body())
    assert res.status_code == 200
    assert res.json() == {"scam_type": "kyc", "confidence": 0.91, "tier": "llm", "fallback": None}


@pytest.mark.parametrize(
    "llm_out",
    [
        {"scam_type": "you should not reply to this", "confidence": 0.9},
        {"scam_type": "kyc", "confidence": 3},
        {"scam_type": "kyc"},
        None,
    ],
)
def test_invalid_or_missing_llm_output_falls_back(
    monkeypatch: pytest.MonkeyPatch, llm_out: dict[str, Any] | None
) -> None:
    async def fake(prompt: str) -> dict[str, Any] | None:
        return llm_out

    monkeypatch.setattr(scam_router, "classify_with_llm", fake)
    with TestClient(app) as client:
        res = client.post("/v1/scam/check", headers=_register(client), json=_body())
    assert res.status_code == 200
    body = res.json()
    assert body["tier"] == "fallback"
    assert body["scam_type"] is None
    assert body["fallback"] in {"invalid", "unavailable"}


def test_timeout_falls_back(monkeypatch: pytest.MonkeyPatch) -> None:
    async def slow(prompt: str) -> dict[str, Any] | None:
        await asyncio.sleep(5)
        return {"scam_type": "kyc", "confidence": 0.9}

    monkeypatch.setattr(scam_router, "classify_with_llm", slow)
    monkeypatch.setattr(scam_router, "TIER2_TIMEOUT_SECONDS", 0.05)
    with TestClient(app) as client:
        res = client.post("/v1/scam/check", headers=_register(client), json=_body())
    assert res.json()["fallback"] == "timeout"


def test_rate_limited_falls_back(monkeypatch: pytest.MonkeyPatch) -> None:
    class RateLimitedError(Exception):
        status_code = 429

    async def limited(prompt: str) -> dict[str, Any] | None:
        raise RateLimitedError("429 Too Many Requests")

    monkeypatch.setattr(scam_router, "classify_with_llm", limited)
    with TestClient(app) as client:
        res = client.post("/v1/scam/check", headers=_register(client), json=_body())
    assert res.status_code == 200
    assert res.json()["fallback"] == "unavailable"


def test_daily_cap_per_install(monkeypatch: pytest.MonkeyPatch) -> None:
    calls = 0

    async def fake(prompt: str) -> dict[str, Any] | None:
        nonlocal calls
        calls += 1
        return {"scam_type": "none", "confidence": 0.8}

    monkeypatch.setattr(scam_router, "classify_with_llm", fake)
    monkeypatch.setattr(get_settings(), "scam_tier2_daily_per_install", 2)
    with TestClient(app) as client:
        headers = _register(client)
        results = [
            client.post("/v1/scam/check", headers=headers, json=_body()).json() for _ in range(3)
        ]
    assert calls == 2
    assert results[0]["tier"] == "llm"
    assert results[2] == {
        "scam_type": None,
        "confidence": 0.0,
        "tier": "fallback",
        "fallback": "cap",
    }


def test_no_sensitive_digits_reach_llm_and_no_text_is_logged(
    monkeypatch: pytest.MonkeyPatch, caplog: pytest.LogCaptureFixture
) -> None:
    seen: list[str] = []

    async def fake(prompt: str) -> dict[str, Any] | None:
        seen.append(prompt)
        return {"scam_type": "otp", "confidence": 0.7}

    monkeypatch.setattr(scam_router, "classify_with_llm", fake)
    sentinel = "SENTINELWORDXYZ"
    text = f"{sentinel} send OTP 482913 and card 4111 1111 1111 1111 to agent"
    with caplog.at_level(logging.DEBUG), TestClient(app) as client:
        res = client.post("/v1/scam/check", headers=_register(client), json=_body(text))
    assert res.status_code == 200
    assert seen and "482913" not in seen[0] and "4111" not in seen[0]
    assert sentinel not in caplog.text


def test_requires_device_auth_and_validates_source() -> None:
    with TestClient(app) as client:
        assert client.post("/v1/scam/check", json=_body()).status_code == 401
        bad = client.post(
            "/v1/scam/check", headers=_register(client), json={**_body(), "source": "email"}
        )
        assert bad.status_code == 400
