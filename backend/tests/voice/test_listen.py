"""Streaming listen: live partial captions, final reuse, caps, and the /v1/voice/listen socket."""

from __future__ import annotations

import asyncio
from typing import Any
from unittest.mock import patch

import pytest
from fastapi.testclient import TestClient

from app.integrations.voice.listen import BYTES_PER_SECOND, ListenSession, wav_from_pcm
from app.integrations.voice.stt import SttUnavailableError, Transcript
from app.main import app

ONE_SECOND = b"\x01\x00" * (BYTES_PER_SECOND // 2)


class FakeStt:
    def __init__(self, *, delay: float = 0.0, fail: bool = False) -> None:
        self.calls: list[int] = []  # PCM bytes in each clip
        self.delay = delay
        self.fail = fail

    async def __call__(self, wav: bytes, language: str | None) -> Transcript:
        pcm_len = len(wav) - 44
        self.calls.append(pcm_len)
        if self.delay:
            await asyncio.sleep(self.delay)
        if self.fail:
            raise SttUnavailableError("down")
        return Transcript(text=f"heard {pcm_len // BYTES_PER_SECOND}s", language=language)


def _session(stt: FakeStt, sent: list[dict[str, Any]], **kw: Any) -> ListenSession:
    async def send(msg: dict[str, Any]) -> None:
        sent.append(msg)

    return ListenSession(stt, "ta", send=send, partial_every_s=1.0, **kw)


def test_wav_header_wraps_pcm() -> None:
    wav = wav_from_pcm(b"\x00\x01" * 10)
    assert wav[:4] == b"RIFF" and wav[8:12] == b"WAVE"
    assert len(wav) == 44 + 20
    assert int.from_bytes(wav[24:28], "little") == 16000


async def test_partials_are_sent_as_audio_arrives() -> None:
    stt, sent = FakeStt(), []
    session = _session(stt, sent)
    for _ in range(3):
        await session.feed(ONE_SECOND)
        await session.settle()
    assert [m["text"] for m in sent] == ["heard 1s", "heard 2s", "heard 3s"]
    assert all(m["type"] == "partial" for m in sent)


async def test_final_reuses_a_partial_that_covered_all_audio() -> None:
    stt, sent = FakeStt(), []
    session = _session(stt, sent)
    await session.feed(ONE_SECOND)
    await session.settle()
    final = await session.finish()
    assert final is not None and final.text == "heard 1s"
    assert stt.calls == [BYTES_PER_SECOND]  # no second request


async def test_final_transcribes_audio_after_the_last_partial() -> None:
    stt, sent = FakeStt(), []
    session = _session(stt, sent)
    await session.feed(ONE_SECOND)
    await session.settle()
    await session.feed(ONE_SECOND[: BYTES_PER_SECOND // 2])
    final = await session.finish()
    assert final is not None and final.text == "heard 1s"  # 1.5 s rounds down in the fake
    assert stt.calls[-1] == BYTES_PER_SECOND + BYTES_PER_SECOND // 2


async def test_only_one_partial_in_flight() -> None:
    stt, sent = FakeStt(delay=0.05), []
    session = _session(stt, sent)
    for _ in range(4):
        await session.feed(ONE_SECOND)
    await session.settle()
    assert len(stt.calls) == 1


async def test_partial_failures_are_quiet_but_final_failure_raises() -> None:
    stt, sent = FakeStt(fail=True), []
    session = _session(stt, sent)
    await session.feed(ONE_SECOND)
    await session.settle()
    assert sent == []
    with pytest.raises(SttUnavailableError):
        await session.finish()


async def test_too_little_audio_is_no_speech() -> None:
    stt, sent = FakeStt(), []
    session = _session(stt, sent)
    await session.feed(b"\x00\x00" * 100)
    assert await session.finish() is None
    assert stt.calls == []


async def test_audio_past_the_cap_is_dropped() -> None:
    stt, sent = FakeStt(), []
    session = _session(stt, sent, max_seconds=2.0)
    for _ in range(5):
        await session.feed(ONE_SECOND)
        await session.settle()
    assert session.full
    final = await session.finish()
    assert final is not None and final.text == "heard 2s"


def _token(client: TestClient) -> str:
    reg = client.post(
        "/v1/devices/register",
        json={"app_version": "0.1.0", "android_sdk": 34, "device_model": "Pixel 7"},
    )
    assert reg.status_code == 201
    token: str = reg.json()["device_token"]
    return token


def test_listen_socket_streams_partials_and_final() -> None:
    stt = FakeStt()
    with TestClient(app) as client, patch("app.api.v1.voice.transcribe_wav", _as_transcribe(stt)):
        token = _token(client)
        url = f"/v1/voice/listen?language=hi&turn_id=t-7&token={token}"
        with client.websocket_connect(url) as ws:
            ws.send_bytes(ONE_SECOND)
            ws.send_bytes(ONE_SECOND)
            ws.send_json({"type": "end"})
            msgs = []
            while True:
                msg = ws.receive_json()
                msgs.append(msg)
                if msg["type"] in ("final", "error"):
                    break
    final = msgs[-1]
    assert final["type"] == "final"
    assert final["text"].startswith("heard")
    assert final["language"] == "hi"
    assert all(m["turn_id"] == "t-7" for m in msgs)


def test_listen_socket_reports_stt_failure() -> None:
    stt = FakeStt(fail=True)
    with TestClient(app) as client, patch("app.api.v1.voice.transcribe_wav", _as_transcribe(stt)):
        token = _token(client)
        with client.websocket_connect(f"/v1/voice/listen?token={token}") as ws:
            ws.send_bytes(ONE_SECOND)
            ws.send_json({"type": "end"})
            msgs = [ws.receive_json()]
            while msgs[-1]["type"] == "partial":
                msgs.append(ws.receive_json())
    assert msgs[-1] == {"type": "error", "code": "stt_unavailable", "turn_id": ""}


def test_listen_socket_rejects_missing_token() -> None:
    from starlette.websockets import WebSocketDisconnect

    with (
        TestClient(app) as client, pytest.raises(WebSocketDisconnect) as err,
        client.websocket_connect("/v1/voice/listen"),
    ):
        pass
    assert err.value.code == 4401


def _as_transcribe(stt: FakeStt):  # type: ignore[no-untyped-def]
    async def transcribe(audio: bytes, *, language: str | None = None) -> Transcript:
        return await stt(audio, language)

    return transcribe


async def test_final_does_not_wait_for_a_stale_partial() -> None:
    stt, sent = FakeStt(delay=0.5), []
    session = _session(stt, sent)
    await session.feed(ONE_SECOND)  # partial for 1 s starts (slow)
    await session.feed(ONE_SECOND)  # more audio the partial will not cover
    stt.delay = 0.0
    loop = asyncio.get_running_loop()
    t0 = loop.time()
    final = await session.finish()
    assert loop.time() - t0 < 0.3
    assert final is not None and final.text == "heard 2s"
    assert sent == []  # the stale partial was cancelled, never sent
