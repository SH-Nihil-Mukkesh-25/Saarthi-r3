"""Tests for B3: keyless SAARTHI_MOCK mode, latency.jsonl, report script, and 800ms WS filler."""
from __future__ import annotations

import asyncio
import json
from pathlib import Path
from unittest.mock import patch

import pytest
from fastapi.testclient import TestClient

import app.core.config as app_config
from app.agent.prompts.messages import get_message
from app.core.latency import record_stage_latency
from app.integrations.voice.stt import transcribe_wav
from app.llm.factory import get_llm_client, set_llm_client
from app.llm.stub import StubGroqClient
from app.main import app


def _dummy_wav(seconds: float = 0.2) -> bytes:
    samples = int(16000 * seconds)
    data_len = samples * 2
    header = (
        b"RIFF"
        + (36 + data_len).to_bytes(4, "little")
        + b"WAVEfmt "
        + (16).to_bytes(4, "little")
        + (1).to_bytes(2, "little")
        + (1).to_bytes(2, "little")
        + (16000).to_bytes(4, "little")
        + (32000).to_bytes(4, "little")
        + (2).to_bytes(2, "little")
        + (16).to_bytes(2, "little")
        + b"data"
        + data_len.to_bytes(4, "little")
    )
    return header + b"\x00\x00" * samples


@pytest.mark.asyncio
async def test_b3_keyless_mock_mode_stt_and_llm(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:
    monkeypatch.setenv("GROQ_API_KEY", "")
    monkeypatch.setenv("SAARTHI_MOCK", "1")
    monkeypatch.setenv("LATENCY_LOG", str(tmp_path / "latency.jsonl"))
    app_config._settings = None
    set_llm_client(None)
    try:
        assert app_config.get_settings().slow_turn_filler_ms == 800
        client = get_llm_client()
        assert isinstance(client, StubGroqClient)
        health = client.health_state()
        assert health.status == "ok" and "mock" in (health.active_models.get("fast") or "")

        tr = await transcribe_wav(_dummy_wav(), language="en")
        assert tr.text

        screen_block = (
            "Goal: Open Settings\n<UNTRUSTED_SCREEN_UI_DATA>\n"
            "e2|button|Settings|C|[0.1,0.2,0.9,0.3]\n</UNTRUSTED_SCREEN_UI_DATA>"
        )
        res = await client.structured(
            screen_block,
            {"type": "object"},
            schema_name="live_agent_decision",
        )
        assert res is not None and res["element_id"] == "e2" and res["action"] == "tap"
    finally:
        set_llm_client(None)
        app_config._settings = None


def test_b3_latency_logger_is_text_free_and_summarizable(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    log_file = tmp_path / "latency.jsonl"
    monkeypatch.setenv("LATENCY_LOG", str(log_file))
    app_config._settings = None
    try:
        record_stage_latency(
            "stt",
            142.5,
            session_id="sess_1",
            model="whisper-large-v3-turbo",
            provider="groq",
        )
        record_stage_latency(
            "turn_total",
            510.2,
            session_id="sess_1",
            plan_layer="live_agent",
            outcome="ok",
        )
        lines = [json.loads(line) for line in log_file.read_text(encoding="utf-8").splitlines()]
        assert len(lines) == 2
        assert lines[0]["stage"] == "stt" and lines[0]["ms"] == 142.5
        raw_text = log_file.read_text(encoding="utf-8")
        assert "transcript" not in raw_text and "screen_text" not in raw_text

        import sys

        repo_root = str(Path(__file__).resolve().parents[3])
        if repo_root not in sys.path:
            sys.path.insert(0, repo_root)
        from scripts.latency_report import summarize_latency_log

        summary = summarize_latency_log(log_file)
        assert summary["stt"]["count"] == 1
        assert summary["stt"]["p50_ms"] == 142.5
        assert summary["turn_total"]["p95_ms"] == 510.2
    finally:
        app_config._settings = None


def test_b3_websocket_sends_filler_ack_when_slow_and_skips_when_fast(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:
    monkeypatch.setenv("GROQ_API_KEY", "")
    monkeypatch.setenv("SAARTHI_MOCK", "1")
    monkeypatch.setenv("SLOW_TURN_FILLER_MS", "40")
    monkeypatch.setenv("LATENCY_LOG", str(tmp_path / "latency.jsonl"))
    app_config._settings = None
    set_llm_client(None)
    try:
        with TestClient(app) as client:
            reg = client.post(
                "/v1/devices/register",
                json={
                    "app_version": "0.1.0",
                    "android_sdk": 34,
                    "device_model": "Pixel 7",
                    "locale": "en-IN",
                },
            )
            assert reg.status_code == 201
            jwt_tok = reg.json()["device_token"]
            sess = client.post(
                "/v1/sessions",
                headers={"Authorization": f"Bearer {jwt_tok}"},
                json={"entry_point": "home_mic", "ui_locale": "en-IN"},
            )
            assert sess.status_code == 201
            sid = sess.json()["session_id"]

            async def _slow_agent(*args, **kwargs):
                await asyncio.sleep(0.12)
                from app.agent.schemas import EventResponse, SpeakDirective

                return EventResponse(
                    event_seq=1,
                    directive=SpeakDirective(speech_text="Ready", caption_text="Ready"),
                )

            with (
                patch("app.api.v1.sessions._run_agent", side_effect=_slow_agent),
                client.websocket_connect(f"/v1/sessions/{sid}/stream?token={jwt_tok}") as ws,
            ):
                init_ack = ws.receive_json()
                assert init_ack["type"] == "ack" and init_ack["seq"] == 0
                ws.send_json({"type": "utterance", "seq": 1, "text": "Open settings"})
                msgs = [ws.receive_json(), ws.receive_json(), ws.receive_json()]

            types = [m["type"] for m in msgs]
            assert types == ["ack", "speak", "speak"]
            expected_filler = get_message("filler_slow_path", "ta_mixed")["caption"]
            assert msgs[1]["caption_text"] in (
                expected_filler,
                get_message("filler_slow_path", "en")["caption"],
            )
            assert msgs[-1]["caption_text"] == "Ready"

            async def _fast_agent(*args, **kwargs):
                from app.agent.schemas import EventResponse, SpeakDirective

                return EventResponse(
                    event_seq=2,
                    directive=SpeakDirective(speech_text="Fast", caption_text="Fast"),
                )

            with (
                patch("app.api.v1.sessions._run_agent", side_effect=_fast_agent),
                client.websocket_connect(f"/v1/sessions/{sid}/stream?token={jwt_tok}") as ws,
            ):
                _resume_ack = ws.receive_json()
                ws.send_json({"type": "utterance", "seq": 2, "text": "Open wifi"})
                fast_msgs = [ws.receive_json(), ws.receive_json()]

            assert [m["type"] for m in fast_msgs] == ["ack", "speak"]
            assert fast_msgs[-1]["caption_text"] == "Fast"
    finally:
        set_llm_client(None)
        app_config._settings = None
