"""Voice endpoints: neural TTS and batch / streaming speech-to-text (Sarvam, ElevenLabs)."""

from __future__ import annotations

import asyncio
import json
from collections.abc import AsyncIterator
from typing import Annotated, Any, Literal

from fastapi import (
    APIRouter,
    Depends,
    HTTPException,
    Request,
    Response,
    WebSocket,
    WebSocketDisconnect,
)
from fastapi.responses import StreamingResponse
from pydantic import BaseModel, Field
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.auth import get_current_install_id, verify_ws_install_id
from app.core.config import get_settings
from app.core.errors import ApiError, upstream_unavailable
from app.core.logging import get_logger
from app.db.database import get_db
from app.integrations.voice.listen import ListenSession
from app.integrations.voice.providers import SAMPLE_RATE, TtsProviderError
from app.integrations.voice.service import (
    TtsMeta,
    TtsUnavailableError,
    ack_text,
    get_tts_service,
)
from app.integrations.voice.stt import SttUnavailableError, transcribe_wav
from app.integrations.voice.usage import charge_stt, charge_tts, ensure_stt_allowed

router = APIRouter(prefix="/voice", tags=["voice"])
log = get_logger(__name__)


class TtsSynthesizeRequest(BaseModel):
    text: str = Field(min_length=1, max_length=300)
    language: str = "en"
    speech_rate: float | None = Field(default=None, ge=0.5, le=1.5)
    # A09: the elder's choice. Old phones send nothing and keep the daughter voice.
    voice: Literal["daughter", "son"] = "daughter"


class TtsSynthesizeResponse(BaseModel):
    cache_key: str
    audio_url: str
    cached: bool
    language: str
    provider: str
    speech_rate: float


class AckRequest(BaseModel):
    language: str = "en"


_PCM_MEDIA_TYPE = f"audio/L16;rate={SAMPLE_RATE};channels=1"
_IMMUTABLE = "public, max-age=31536000, immutable"


@router.post("/tts", response_model=TtsSynthesizeResponse)
async def synthesize_tts(
    body: TtsSynthesizeRequest,
    install_id: Annotated[str, Depends(get_current_install_id)],
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> TtsSynthesizeResponse:
    """Synthesize (or reuse) a whole clip and return its URL. Used for prefetch."""
    service = get_tts_service()
    await _charge_uncached(db, install_id, body)
    try:
        clip = await service.synthesize(
            body.text, body.language, body.speech_rate, voice=body.voice
        )
    except (TtsUnavailableError, TtsProviderError) as exc:
        log.error("tts_synthesis_failed", error_type=type(exc).__name__)
        raise upstream_unavailable("TTS synthesis failed") from exc
    return TtsSynthesizeResponse(
        cache_key=clip.key,
        audio_url=service.audio_url(clip.key),
        cached=clip.cached,
        language=clip.language,
        provider=clip.provider,
        speech_rate=clip.speech_rate,
    )


async def _pcm_response(
    text: str, language: str, rate: float | None, voice: str | None = None
) -> StreamingResponse:
    """Stream raw 16 kHz mono s16le. The first chunk is pulled before responding so a total
    provider failure is a 503, not a 200 with an empty body."""
    meta = TtsMeta()
    audio = get_tts_service().stream(text, language, rate, meta, voice=voice)
    try:
        first = await anext(audio)
    except StopAsyncIteration:
        raise upstream_unavailable("TTS synthesis returned no audio") from None
    except (TtsUnavailableError, TtsProviderError) as exc:
        log.error("tts_stream_failed", error_type=type(exc).__name__)
        raise upstream_unavailable("TTS synthesis failed") from exc

    async def body() -> AsyncIterator[bytes]:
        yield first
        try:
            async for chunk in audio:
                yield chunk
        except TtsProviderError as exc:  # headers are already sent: end the stream early
            log.warning("tts_stream_cut", provider=exc.provider, status=exc.status)

    return StreamingResponse(
        body(),
        media_type=_PCM_MEDIA_TYPE,
        headers={
            "X-Tts-Cache-Key": meta.key,
            "X-Tts-Provider": meta.provider,
            "X-Tts-Cached": str(meta.cached).lower(),
        },
    )


@router.post("/tts/stream")
async def stream_tts(
    body: TtsSynthesizeRequest,
    install_id: Annotated[str, Depends(get_current_install_id)],
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> StreamingResponse:
    """Neural TTS as streamed PCM: playback can start on the first chunk (~200 ms from Sarvam)."""
    await _charge_uncached(db, install_id, body)
    return await _pcm_response(body.text, body.language, body.speech_rate, body.voice)


async def _charge_uncached(db: AsyncSession, install_id: str, body: TtsSynthesizeRequest) -> None:
    """Count characters against the daily cap unless the clip is already cached (free)."""
    if not await get_tts_service().is_cached(
        body.text, body.language, body.speech_rate, voice=body.voice
    ):
        await charge_tts(db, install_id, len(body.text))


@router.post("/ack")
async def acknowledgement(
    body: AckRequest,
    _install_id: Annotated[str, Depends(get_current_install_id)],
) -> StreamingResponse:
    """A short 'okay, one moment' clip in the user's language, played while a request is planned."""
    return await _pcm_response(ack_text(body.language), body.language, None)


@router.get("/tts/{cache_key}.pcm")
async def get_cached_tts_audio(cache_key: str) -> Response:
    """Serve a cached clip (raw 16 kHz mono s16le) with immutable cache headers."""
    audio = await get_tts_service().cached_clip(cache_key)
    if audio is None:
        raise HTTPException(status_code=404, detail="TTS clip not found")
    return Response(
        content=audio, media_type=_PCM_MEDIA_TYPE, headers={"Cache-Control": _IMMUTABLE}
    )


class TranscribeResponse(BaseModel):
    text: str
    language: str | None = None


_WAV_HEADER_BYTES = 44
_PCM16_MONO_16K_BYTES_PER_S = 32_000


@router.post("/transcribe", response_model=TranscribeResponse)
async def transcribe_voice(
    request: Request,
    install_id: Annotated[str, Depends(get_current_install_id)],
    language: str | None = None,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> TranscribeResponse:
    """
    Speech-to-text via Sarvam (ElevenLabs fallback). Body: raw WAV bytes (16 kHz mono PCM16).
    Audio is forwarded to the provider and never stored by Saarthi.
    """
    settings = get_settings()
    audio = await request.body()
    if len(audio) <= _WAV_HEADER_BYTES or audio[:4] != b"RIFF":
        raise HTTPException(status_code=400, detail="Body must be a WAV clip")
    if len(audio) > settings.stt_max_audio_bytes:
        raise HTTPException(status_code=413, detail="Audio clip too long")
    await ensure_stt_allowed(db, install_id)
    try:
        result = await transcribe_wav(audio, language=language)
    except SttUnavailableError as exc:
        raise upstream_unavailable("Speech-to-text unavailable") from exc
    seconds = (len(audio) - _WAV_HEADER_BYTES) / _PCM16_MONO_16K_BYTES_PER_S
    await charge_stt(db, install_id, seconds)
    log.info(
        "voice_transcribed",
        install_id=install_id,
        seconds=round(seconds, 1),
        chars=len(result.text),
    )
    return TranscribeResponse(text=result.text, language=result.language)


_LISTEN_IDLE_S = 10.0  # no audio or end message for this long: finish the turn


@router.websocket("/listen")
async def voice_listen(
    websocket: WebSocket,
    db: AsyncSession = Depends(get_db),  # noqa: B008
) -> None:
    """Streaming speech-to-text for one turn.

    Client: binary frames of 16 kHz mono PCM16, then text `{"type": "end"}`.
    Server: `{"type": "partial", "text"}` while audio arrives, then one
    `{"type": "final", "text", "language"}` or `{"type": "error", "code"}`. Every message
    echoes the `turn_id` query parameter so the phone can drop answers to an old turn.
    """
    install_id = await verify_ws_install_id(
        websocket.headers.get("authorization"), websocket.query_params.get("token"), db
    )
    if install_id is None:
        await websocket.close(code=4401)
        return
    await websocket.accept()
    language = websocket.query_params.get("language") or None
    turn_id = websocket.query_params.get("turn_id", "")

    async def send(msg: dict[str, Any]) -> None:
        await websocket.send_json({**msg, "turn_id": turn_id})

    try:
        await ensure_stt_allowed(db, install_id)
    except ApiError:
        await send({"type": "error", "code": "rate_limited"})
        await websocket.close()
        return

    async def transcribe(wav: bytes, lang: str | None) -> Any:
        return await transcribe_wav(wav, language=lang)

    session = ListenSession(transcribe, language, send=send)
    try:
        await _receive_turn(websocket, session)
        result = await session.finish()
        if session.duration_s > 0:
            await charge_stt(db, install_id, session.duration_s)
        await send(
            {
                "type": "final",
                "text": result.text if result else "",
                "language": (result.language if result else None) or language,
            }
        )
        log.info(
            "voice_listen_final", install_id=install_id, chars=len(result.text if result else "")
        )
    except SttUnavailableError:
        await send({"type": "error", "code": "stt_unavailable"})
    except WebSocketDisconnect:
        session.cancel()
        return
    await websocket.close()


async def _receive_turn(websocket: WebSocket, session: ListenSession) -> None:
    while True:
        try:
            msg = await asyncio.wait_for(websocket.receive(), timeout=_LISTEN_IDLE_S)
        except TimeoutError:
            return
        if msg.get("type") == "websocket.disconnect":
            raise WebSocketDisconnect(code=msg.get("code", 1000))
        data = msg.get("bytes")
        if data:
            await session.feed(data)
            continue
        text = msg.get("text")
        if text:
            try:
                if json.loads(text).get("type") == "end":
                    return
            except (ValueError, AttributeError):
                continue
