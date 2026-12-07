"""Groq Whisper speech-to-text (OpenAI-compatible /audio/transcriptions)."""
from __future__ import annotations

import time
from dataclasses import dataclass

import httpx

from app.core.config import get_settings
from app.core.latency import record_stage_latency
from app.core.logging import get_logger

log = get_logger(__name__)

_LANG_HINT = {"en": "en", "ta": "ta", "hi": "hi"}
_STT_TIMEOUT_S = 20.0


@dataclass(frozen=True)
class Transcript:
    text: str
    language: str | None


class SttUnavailableError(RuntimeError):
    """Raised when Groq STT cannot be reached or rejects the request."""


async def transcribe_wav(audio: bytes, *, language: str | None = None) -> Transcript:
    """Transcribe a WAV clip with Groq Whisper. Language is a hint, auto-detect otherwise."""
    settings = get_settings()
    t0 = time.monotonic()
    hint = _LANG_HINT.get((language or "").lower()[:2])
    if settings.saarthi_mock:
        del audio
        record_stage_latency(
            "stt",
            (time.monotonic() - t0) * 1000.0,
            model="mock-stt-v1",
            provider="mock",
            outcome="ok",
        )
        return Transcript(text="Open Settings", language=hint or "en")

    if not settings.groq_api_key:
        raise SttUnavailableError("GROQ_API_KEY not configured")
    data: dict[str, str] = {
        "model": settings.groq_stt_model,
        "response_format": "verbose_json",
        "temperature": "0",
    }
    if hint:
        data["language"] = hint
    files = {"file": ("speech.wav", audio, "audio/wav")}
    outcome = "error"
    try:
        async with httpx.AsyncClient(timeout=_STT_TIMEOUT_S) as client:
            resp = await client.post(
                f"{settings.groq_base_url.rstrip('/')}/audio/transcriptions",
                headers={"Authorization": f"Bearer {settings.groq_api_key}"},
                data=data,
                files=files,
            )
    except httpx.HTTPError as exc:
        log.warning("groq_stt_network_error", error=type(exc).__name__)
        record_stage_latency(
            "stt",
            (time.monotonic() - t0) * 1000.0,
            model=settings.groq_stt_model,
            provider="groq",
            outcome="network_error",
        )
        raise SttUnavailableError("Groq STT unreachable") from exc
    if resp.status_code != 200:
        log.warning("groq_stt_http_error", status=resp.status_code)
        record_stage_latency(
            "stt",
            (time.monotonic() - t0) * 1000.0,
            model=settings.groq_stt_model,
            provider="groq",
            outcome=f"http_{resp.status_code}",
        )
        raise SttUnavailableError(f"Groq STT returned {resp.status_code}")
    outcome = "ok"
    record_stage_latency(
        "stt",
        (time.monotonic() - t0) * 1000.0,
        model=settings.groq_stt_model,
        provider="groq",
        outcome=outcome,
    )
    body = resp.json()
    return Transcript(
        text=str(body.get("text") or "").strip(),
        language=(str(body["language"]) if body.get("language") else None),
    )
