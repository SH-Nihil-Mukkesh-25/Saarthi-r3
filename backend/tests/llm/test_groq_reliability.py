"""Failing-first tests for B0: Retry-After, token buckets, model failover, honest 429, metrics."""
from __future__ import annotations

from collections.abc import Iterator
from unittest.mock import AsyncMock, MagicMock, patch

import pytest
from httpx import ASGITransport, AsyncClient
from sqlalchemy import select

from app.core import config as app_config
from app.db.database import get_session_factory, init_db
from app.db.models import LangGraphCheckpoint
from app.integrations.embedder import GroqRateLimitedError
from app.llm.factory import get_llm_client, set_llm_client
from app.llm.groq import GroqLLMClient
from app.main import app


@pytest.fixture(autouse=True)
def _groq_key(monkeypatch: pytest.MonkeyPatch) -> Iterator[None]:
    monkeypatch.setenv("GROQ_API_KEY", "test-groq-b0-key")
    monkeypatch.setenv("APP_ENV", "test")
    monkeypatch.setenv("DATABASE_URL", "sqlite+aiosqlite:///:memory:")
    monkeypatch.setenv("JWT_SECRET", "test-b0-jwt-secret-that-is-32-bytes!!")
    old = app_config._settings
    app_config._settings = None
    set_llm_client(None)
    yield
    set_llm_client(None)
    app_config._settings = old


def _resp(status_code: int, body: dict | None = None, headers: dict | None = None) -> MagicMock:
    r = MagicMock(status_code=status_code)
    r.headers = headers or {}
    r.json = MagicMock(return_value=body or {})
    r.raise_for_status = MagicMock()
    return r


@pytest.mark.asyncio
async def test_groq_honors_retry_after_and_downgrades_model_on_429() -> None:
    r_429 = _resp(429, headers={"Retry-After": "15"})
    r_ok = _resp(
        200,
        body={
            "choices": [{"message": {"content": '{"action": "done", "confidence": 0.9}'}}],
            "usage": {"prompt_tokens": 120, "completion_tokens": 30, "total_tokens": 150},
        },
    )
    mock_client = MagicMock()
    mock_client.__aenter__ = AsyncMock(return_value=mock_client)
    mock_client.__aexit__ = AsyncMock(return_value=False)
    mock_client.post = AsyncMock(side_effect=[r_429, r_ok])

    llm = GroqLLMClient()
    with patch("app.llm.groq.httpx.AsyncClient", return_value=mock_client):
        out = await llm.structured("pick step", {"type": "object"}, tier="reasoning")

    assert out == {"action": "done", "confidence": 0.9}
    assert mock_client.post.call_count == 2
    first_model = mock_client.post.call_args_list[0].kwargs["json"]["model"]
    second_model = mock_client.post.call_args_list[1].kwargs["json"]["model"]
    assert first_model == "openai/gpt-oss-120b"
    assert second_model == "openai/gpt-oss-20b"

    metrics = llm.metrics_snapshot()
    assert metrics["rate_limit_hits"] == 1
    assert metrics["fallback_switches"] >= 1
    assert metrics["prompt_tokens"] == 120
    assert metrics["completion_tokens"] == 30
    assert metrics["total_tokens"] == 150
    assert metrics["buckets"]["openai/gpt-oss-120b"]["cooldown_remaining_s"] > 0


@pytest.mark.asyncio
async def test_groq_text_raises_rate_limited_instead_of_returning_empty() -> None:
    r_429_1 = _resp(429, headers={"Retry-After": "9"})
    r_429_2 = _resp(429, headers={"Retry-After": "9"})
    r_429_3 = _resp(429, headers={"Retry-After": "9"})
    mock_client = MagicMock()
    mock_client.__aenter__ = AsyncMock(return_value=mock_client)
    mock_client.__aexit__ = AsyncMock(return_value=False)
    mock_client.post = AsyncMock(side_effect=[r_429_1, r_429_2, r_429_3])

    llm = GroqLLMClient()
    with (
        patch("app.llm.groq.httpx.AsyncClient", return_value=mock_client),
        pytest.raises(GroqRateLimitedError) as exc_info,
    ):
        await llm.text("high level steps", tier="reasoning")

    assert getattr(exc_info.value, "retry_after", None) == 9.0


@pytest.mark.asyncio
async def test_per_model_token_bucket_skips_exhausted_model() -> None:
    r_ok = _resp(
        200,
        body={
            "choices": [{"message": {"content": '{"intent_class":"task","app":"Spotify"}'}}],
            "usage": {"prompt_tokens": 40, "completion_tokens": 10, "total_tokens": 50},
        },
    )
    mock_client = MagicMock()
    mock_client.__aenter__ = AsyncMock(return_value=mock_client)
    mock_client.__aexit__ = AsyncMock(return_value=False)
    mock_client.post = AsyncMock(return_value=r_ok)

    llm = GroqLLMClient()
    llm.consume_tokens("openai/gpt-oss-20b", 999_999)
    with patch("app.llm.groq.httpx.AsyncClient", return_value=mock_client):
        out = await llm.structured("play music on spotify", {"type": "object"}, tier="fast")

    assert out == {"intent_class": "task", "app": "Spotify"}
    used_model = mock_client.post.call_args.kwargs["json"]["model"]
    assert used_model == "openai/gpt-oss-120b"


@pytest.mark.asyncio
async def test_429_never_falls_back_to_whatsapp_and_tells_user_honestly() -> None:
    await init_db(drop_first=True)
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
        reg = await client.post("/v1/devices/register", json={"app_version": "0.1.0"})
        headers = {"Authorization": f"Bearer {reg.json()['device_token']}"}
        sess = await client.post("/v1/sessions", headers=headers)
        sid = sess.json()["session_id"]

        with patch(
            "app.agent.nodes.intent.call_groq_structured",
            new=AsyncMock(side_effect=GroqRateLimitedError("Groq 429", retry_after=12.0)),
        ):
            resp = await client.post(
                f"/v1/sessions/{sid}/events",
                headers=headers,
                json={
                    "event_seq": 1,
                    "type": "UTTERANCE",
                    "utterance": {
                        "text": "Play devotional songs on Spotify",
                        "device_apps": [
                            {"label": "WhatsApp", "package_name": "com.whatsapp"},
                            {"label": "Settings", "package_name": "com.android.settings"},
                            {"label": "Spotify", "package_name": "com.spotify.music"},
                        ],
                    },
                },
            )

        assert resp.status_code == 200
        body = resp.json()
        assert body["plan"] is None
        assert body["app_package"] is None
        assert body["rate_limited"] is True
        assert body["retry_after_s"] == 12
        assert body["directive"]["type"] == "SPEAK"
        cap = body["directive"]["caption_text"].lower()
        assert "quick guide mode" not in cap
        assert "whatsapp" not in cap
        assert "busy" in cap or "wait" in cap or "try again" in cap


@pytest.mark.asyncio
async def test_session_cost_counter_and_health_metrics_exposed() -> None:
    await init_db(drop_first=True)
    llm = GroqLLMClient(clock=lambda: 1000.0)
    set_llm_client(llm)

    r_ok = _resp(
        200,
        body={
            "choices": [
                {
                    "message": {
                        "content": (
                            '{"intent_class":"task","app":"Uber",'
                            '"goal":"book cab","ambiguous_app":false,'
                            '"chips":[],"answer_speech":null,"answer_caption":null}'
                        )
                    }
                }
            ],
            "usage": {"prompt_tokens": 80, "completion_tokens": 20, "total_tokens": 100},
        },
    )
    r_plan = _resp(
        200,
        body={
            "choices": [{"message": {"content": "1. Open Uber\n2. Tap Where to"}}],
            "usage": {"prompt_tokens": 50, "completion_tokens": 15, "total_tokens": 65},
        },
    )
    mock_client = MagicMock()
    mock_client.__aenter__ = AsyncMock(return_value=mock_client)
    mock_client.__aexit__ = AsyncMock(return_value=False)
    mock_client.post = AsyncMock(side_effect=[r_ok, r_plan])

    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
        reg = await client.post("/v1/devices/register", json={"app_version": "0.1.0"})
        headers = {"Authorization": f"Bearer {reg.json()['device_token']}"}
        sess = await client.post("/v1/sessions", headers=headers)
        sid = sess.json()["session_id"]

        with patch("app.llm.groq.httpx.AsyncClient", return_value=mock_client):
            ev = await client.post(
                f"/v1/sessions/{sid}/events",
                headers=headers,
                json={
                    "event_seq": 1,
                    "type": "UTTERANCE",
                    "utterance": {
                        "text": "Book an auto on Uber",
                        "device_apps": [{"label": "Uber", "package_name": "com.ubercab"}],
                    },
                },
            )
            assert ev.status_code == 200

        async with get_session_factory()() as db:
            cp = (
                await db.execute(
                    select(LangGraphCheckpoint).where(LangGraphCheckpoint.session_id == sid)
                )
            ).scalar_one()
            assert (
                '"total_tokens": 165' in cp.checkpoint_json
                or '"total_tokens":165' in cp.checkpoint_json
            )

        h_ready = await client.get("/v1/health/ready")
        h_alias = await client.get("/v1/health")
        assert h_ready.status_code == 200
        h_body = h_ready.json()
        assert h_alias.json() == h_body
        assert h_body["llm_metrics"]["total_tokens"] == 165
        assert h_body["llm_metrics"]["calls_total"] == 2
        assert get_llm_client() is llm
