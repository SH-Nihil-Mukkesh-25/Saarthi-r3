"""Voice API tests: neural TTS service, Wispr token URL, quick-reply fast path."""

from __future__ import annotations

from collections.abc import AsyncIterator
from pathlib import Path
from unittest.mock import AsyncMock, patch

import pytest
from httpx import ASGITransport, AsyncClient

from app.agent.nodes.intent import intent_node, match_quick_reply
from app.agent.state import SessionState
from app.db.database import init_db
from app.integrations.voice.cache import TtsDiskCache
from app.integrations.voice.providers import TtsProviderError
from app.integrations.voice.service import TtsService, set_tts_service
from app.main import app


class _FakeTtsProvider:
    name = "sarvam"
    uses_tone = False

    def __init__(self, payload: bytes = b"PCM_TEST_CLIP", *, fail: bool = False) -> None:
        self.payload = payload
        self.fail = fail
        self.calls: list[dict[str, object]] = []

    def settings_tag(self, locale: str, rate: float) -> str:
        return f"fake|{rate}"

    async def stream(
        self, text: str, locale: str, rate: float, tone: str | None = None
    ) -> AsyncIterator[bytes]:
        self.calls.append({"text": text, "locale": locale, "rate": rate})
        if self.fail:
            raise TtsProviderError(self.name, 503, "down")
        yield self.payload


@pytest.fixture
def fake_tts(tmp_path: Path):  # type: ignore[no-untyped-def]
    provider = _FakeTtsProvider()
    service = TtsService(
        [provider],
        TtsDiskCache(tmp_path, max_bytes=1_000_000),
        cdn_base="http://test/v1/voice/tts",
        default_rate=0.85,
    )
    set_tts_service(service)
    yield provider
    set_tts_service(None)


async def _auth(client: AsyncClient) -> dict[str, str]:
    await init_db()
    reg = await client.post(
        "/v1/devices/register",
        json={"app_version": "0.1.0", "android_sdk": 34, "device_model": "Pixel 7"},
    )
    assert reg.status_code == 201
    return {"Authorization": f"Bearer {reg.json()['device_token']}"}


@pytest.mark.asyncio
async def test_tts_caches_clip_and_serves_pcm_over_http(fake_tts: _FakeTtsProvider) -> None:
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
        headers = await _auth(client)

        r1 = await client.post(
            "/v1/voice/tts", json={"text": "Tap on Settings", "language": "en"}, headers=headers
        )
        assert r1.status_code == 200
        d1 = r1.json()
        assert d1["cached"] is False
        assert d1["provider"] == "sarvam"
        assert d1["speech_rate"] == 0.85
        assert d1["audio_url"] == f"http://test/v1/voice/tts/{d1['cache_key']}.pcm"
        assert len(fake_tts.calls) == 1

        r2 = await client.post(
            "/v1/voice/tts", json={"text": "Tap on Settings", "language": "en"}, headers=headers
        )
        assert r2.json()["cached"] is True
        assert r2.json()["cache_key"] == d1["cache_key"]
        assert len(fake_tts.calls) == 1

        audio = await client.get(f"/v1/voice/tts/{d1['cache_key']}.pcm")
        assert audio.status_code == 200
        assert audio.content == b"PCM_TEST_CLIP"
        assert audio.headers["content-type"].startswith("audio/L16")
        assert "immutable" in audio.headers["cache-control"]


@pytest.mark.asyncio
async def test_tts_stream_returns_pcm_with_cache_key_header(fake_tts: _FakeTtsProvider) -> None:
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
        headers = await _auth(client)
        resp = await client.post(
            "/v1/voice/tts/stream",
            json={"text": "நன்றி", "language": "ta", "speech_rate": 0.9},
            headers=headers,
        )
        assert resp.status_code == 200
        assert resp.content == b"PCM_TEST_CLIP"
        assert resp.headers["content-type"].startswith("audio/L16")
        assert len(resp.headers["x-tts-cache-key"]) == 64
        assert fake_tts.calls[0]["locale"] == "ta-IN"
        assert fake_tts.calls[0]["rate"] == 0.9


@pytest.mark.asyncio
async def test_tts_stream_is_503_when_every_provider_fails(fake_tts: _FakeTtsProvider) -> None:
    fake_tts.fail = True
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
        headers = await _auth(client)
        resp = await client.post(
            "/v1/voice/tts/stream", json={"text": "Tap", "language": "en"}, headers=headers
        )
        assert resp.status_code == 503


@pytest.mark.asyncio
async def test_ack_returns_short_pcm_clip(fake_tts: _FakeTtsProvider) -> None:
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
        headers = await _auth(client)
        resp = await client.post("/v1/voice/ack", json={"language": "hi"}, headers=headers)
        assert resp.status_code == 200
        assert resp.content == b"PCM_TEST_CLIP"
        assert fake_tts.calls[0]["locale"] == "hi-IN"


@pytest.mark.asyncio
async def test_tts_requires_auth(fake_tts: _FakeTtsProvider) -> None:
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
        resp = await client.post("/v1/voice/tts/stream", json={"text": "Tap", "language": "en"})
        assert resp.status_code in (401, 403)


@pytest.mark.asyncio
async def test_unknown_clip_is_404(fake_tts: _FakeTtsProvider) -> None:
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
        resp = await client.get(f"/v1/voice/tts/{'0' * 64}.pcm")
        assert resp.status_code == 404


@pytest.mark.asyncio
async def test_voice_token_returns_client_auth_wispr_ws_url() -> None:
    await init_db()
    with patch(
        "app.api.v1.voice.mint_client_token",
        new=AsyncMock(return_value={"token": "wispr_short_tok"}),
    ):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as client:
            reg = await client.post(
                "/v1/devices/register",
                json={"app_version": "0.1.0", "android_sdk": 34, "device_model": "Pixel 7"},
            )
            headers = {"Authorization": f"Bearer {reg.json()['device_token']}"}
            tok_resp = await client.post("/v1/voice/token", headers=headers)
            assert tok_resp.status_code == 200
            data = tok_resp.json()
            assert data["ws_url"] == "wss://platform-api.wisprflow.ai/api/v1/dash/ws"
            assert data["token"] == "wispr_short_tok"
            assert set(data["languages"]) >= {"ta", "hi", "en"}


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("utterance", "expected_cmd"),
    [
        ("aama", "YES"),
        ("haan", "YES"),
        ("yes", "YES"),
        ("illa", "NO"),
        ("nahin", "NO"),
        ("no", "NO"),
        ("repeat", "REPEAT"),
        ("stop", "STOP"),
    ],
)
async def test_quick_replies_skip_llm(utterance: str, expected_cmd: str) -> None:
    assert match_quick_reply(utterance) == expected_cmd
    llm_mock = AsyncMock()
    with patch("app.agent.nodes.intent.call_groq_structured", new=llm_mock):
        out = await intent_node(SessionState(session_id="s1", transcript=utterance))
    assert out["control_command"] == expected_cmd
    assert llm_mock.await_count == 0
    assert match_quick_reply("no, I meant Instagram") is None
