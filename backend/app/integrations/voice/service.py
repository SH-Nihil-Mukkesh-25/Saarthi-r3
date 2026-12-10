"""Neural TTS service: text prep -> cache -> providers in order (Sarvam, then ElevenLabs).

A provider that fails before its first audio byte hands the line to the next one.
A failure after audio started is raised (switching voice mid-sentence is worse
than stopping), and nothing partial is cached.
"""

from __future__ import annotations

import asyncio
import random
import time
from collections.abc import AsyncIterator, Iterable
from dataclasses import dataclass
from pathlib import Path

import httpx

from app.core.config import Settings, get_settings
from app.core.latency import record_stage_latency
from app.core.logging import get_logger
from app.integrations.voice.cache import TtsDiskCache, clip_key
from app.integrations.voice.persona import (
    DEFAULT_VOICE,
    Voice,
    match_self_gender_hi,
    voice_or_default,
)
from app.integrations.voice.providers import (
    ElevenTts,
    NoCache,
    SarvamTts,
    TtsProvider,
    TtsProviderError,
)
from app.integrations.voice.text import (
    locale_for,
    normalize_for_tts,
    reconcile_tts_language,
    split_clauses,
    tone_for,
)

log = get_logger(__name__)

# Short, gender-neutral acknowledgements played while a request is being planned.
_ACKS = {
    "en": ["Okay, let me check.", "One moment."],
    "ta": ["சரி, பார்க்கிறேன்.", "ஒரு நிமிடம்."],
    "hi": ["ठीक है, एक मिनट।", "अच्छा, अभी देखते हैं।"],
}


# Phase 1b B2: the celebration lines the phone speaks at the end of a guide. Must match
# mobile/.../overlay/CelebrationText.kt (test_celebration_lines_match_device).
# ta/hi: NEEDS NATIVE REVIEW.
_CELEBRATION = {
    "en": [
        "It's already done. Nothing to change!",
        "Good news: this is already on.",
        "You're all set already!",
        "You did it! Well done!",
        "Done! You did that yourself.",
        "Great job. That worked!",
    ],
    "ta": [
        "இது ஏற்கனவே முடிந்துவிட்டது. எதையும் மாற்ற வேண்டாம்!",
        "நல்ல செய்தி: இது ஏற்கனவே இயக்கத்தில் உள்ளது.",
        "எல்லாம் ஏற்கனவே தயார்!",
        "நீங்கள் செய்துவிட்டீர்கள்! அருமை!",
        "முடிந்தது! நீங்களே செய்தீர்கள்.",
        "சூப்பர். சரியாக வேலை செய்தது!",
    ],
    "hi": [
        "यह पहले से हो चुका है। कुछ बदलने की ज़रूरत नहीं!",
        "अच्छी ख़बर: यह पहले से चालू है।",
        "सब पहले से तैयार है!",
        "आपने कर दिखाया! शाबाश!",
        "हो गया! आपने ख़ुद किया।",
        "बहुत बढ़िया। काम हो गया!",
    ],
}

_STARTUP_LANGUAGES = ("en", "ta", "hi")
# Lines spoken while the user waits: they must play from cache, never wait on a provider.
_STARTUP_MESSAGE_KEYS = ("filler_slow_path",)


def startup_lines(language: str) -> list[str]:
    """Ack and filler lines for one language, warmed at startup so they play instantly."""
    from app.agent.prompts.messages import get_message

    lines = list(_ACKS.get(language, []))
    lines += [get_message(key, language)["speech"] for key in _STARTUP_MESSAGE_KEYS]
    lines += _CELEBRATION.get(language, [])
    return lines


def warm_startup_lines(service: TtsService) -> list[asyncio.Task[None]]:
    tasks = [service.schedule_warm(startup_lines(lang), lang) for lang in _STARTUP_LANGUAGES]
    return [t for t in tasks if t is not None]


def ack_text(language: str) -> str:
    lang = "ta" if language.startswith("ta") else language if language in _ACKS else "en"
    return random.choice(_ACKS[lang])


class TtsUnavailableError(RuntimeError):
    """No provider could synthesize the line (none configured, or all failed before any audio)."""


@dataclass
class TtsMeta:
    """Filled in by TtsService.stream once audio starts: which clip and provider served it."""

    key: str = ""
    provider: str = ""
    cached: bool = False


@dataclass(frozen=True)
class TtsClip:
    key: str
    provider: str
    pcm: bytes
    cached: bool
    language: str
    speech_rate: float


@dataclass(frozen=True)
class _Prepared:
    language: str
    locale: str
    spoken: str
    tone: str
    rate: float


class TtsService:
    def __init__(
        self,
        providers: list[TtsProvider],
        cache: TtsDiskCache,
        *,
        cdn_base: str,
        default_rate: float,
        voices: dict[str, list[TtsProvider]] | None = None,
    ) -> None:
        self._providers = providers
        # A09: providers per non-default voice ("son"). The default voice uses `providers`.
        self._voices = {k: v for k, v in (voices or {}).items() if v}
        self._cache = cache
        self._cdn_base = cdn_base.rstrip("/")
        self._default_rate = default_rate
        self._tasks: set[asyncio.Task[None]] = set()

    @property
    def configured(self) -> bool:
        return bool(self._providers)

    def _voice(self, voice: str | None) -> Voice:
        """The voice that will really speak: an unconfigured son voice falls back to daughter."""
        chosen = voice_or_default(voice)
        return chosen if chosen == DEFAULT_VOICE or chosen in self._voices else DEFAULT_VOICE

    def _providers_for(self, voice: Voice) -> list[TtsProvider]:
        return self._voices.get(voice, self._providers)

    def _prepare(
        self, text: str, language: str, rate: float | None, voice: Voice = DEFAULT_VOICE
    ) -> _Prepared:
        lang = reconcile_tts_language(text, language)
        locale = locale_for(lang)
        spoken = normalize_for_tts(text.strip(), locale)
        if locale == "hi-IN":
            spoken = match_self_gender_hi(spoken, voice)
        chosen_rate = round(rate if rate is not None else self._default_rate, 2)
        return _Prepared(lang, locale, spoken, tone_for(spoken), chosen_rate)

    @staticmethod
    def _key(provider: TtsProvider, prep: _Prepared) -> str:
        tone = prep.tone if provider.uses_tone else ""
        return clip_key(
            provider.name,
            provider.settings_tag(prep.locale, prep.rate),
            prep.locale,
            tone,
            prep.spoken,
        )

    def key_for(
        self, text: str, language: str, rate: float | None = None, *, voice: str | None = None
    ) -> str:
        """Key of the clip the primary provider would produce (used for precomputed step URLs)."""
        spoken_by = self._voice(voice)
        prep = self._prepare(text, language, rate, spoken_by)
        providers = self._providers_for(spoken_by)
        if not providers:
            return clip_key("unconfigured", prep.locale, str(prep.rate), prep.spoken)
        return self._key(providers[0], prep)

    def audio_url(self, key: str) -> str:
        return f"{self._cdn_base}/{key}.pcm"

    async def cached_clip(self, key: str) -> bytes | None:
        return await self._cache.get(key)

    async def is_cached(
        self, text: str, language: str, rate: float | None = None, *, voice: str | None = None
    ) -> bool:
        """True when the first provider's clip for this line is already on disk (costs nothing)."""
        if not self._providers_for(self._voice(voice)):
            return False
        return await self._cache.get(self.key_for(text, language, rate, voice=voice)) is not None

    async def stream(
        self,
        text: str,
        language: str,
        rate: float | None = None,
        meta: TtsMeta | None = None,
        *,
        voice: str | None = None,
    ) -> AsyncIterator[bytes]:
        meta = meta if meta is not None else TtsMeta()
        spoken_by = self._voice(voice)
        prep = self._prepare(text, language, rate, spoken_by)
        providers = self._providers_for(spoken_by)
        if not providers:
            raise TtsUnavailableError("no TTS provider configured")
        errors: list[str] = []
        for provider in providers:
            key = self._key(provider, prep)
            cached = await self._cache.get(key)
            if cached is not None:
                meta.key, meta.provider, meta.cached = key, provider.name, True
                yield cached
                return
            started = False
            async for chunk in self._synth(provider, prep, key, meta, errors):
                started = True
                yield chunk
            if started:
                return
        raise TtsUnavailableError("; ".join(errors) or "no audio")

    async def _synth(
        self, provider: TtsProvider, prep: _Prepared, key: str, meta: TtsMeta, errors: list[str]
    ) -> AsyncIterator[bytes]:
        """One provider attempt. Swallows a failure before the first byte (recorded in `errors`)."""
        t0 = time.monotonic()
        out, keep, started = bytearray(), True, False
        tone = prep.tone if provider.uses_tone else None
        try:
            async for chunk in self._clauses(provider, prep, tone):
                if not started:
                    started = True
                    meta.key, meta.provider, meta.cached = key, provider.name, False
                    record_stage_latency(
                        "tts_first_byte",
                        (time.monotonic() - t0) * 1000.0,
                        provider=provider.name,
                        outcome="ok",
                    )
                keep = keep and not isinstance(chunk, NoCache)
                out += chunk
                yield bytes(chunk)
        except TtsProviderError as exc:
            if started:
                raise
            log.warning("tts_provider_failed", provider=provider.name, status=exc.status)
            record_stage_latency(
                "tts_first_byte",
                (time.monotonic() - t0) * 1000.0,
                provider=provider.name,
                outcome=f"error_{exc.status}",
            )
            errors.append(str(exc))
            return
        if not started:
            errors.append(f"{provider.name}: empty audio")
            return
        if keep:
            await self._cache.put(key, bytes(out))

    @staticmethod
    async def _clauses(
        provider: TtsProvider, prep: _Prepared, tone: str | None
    ) -> AsyncIterator[bytes]:
        """B03: one provider request per clause, in order, so first audio waits on clause one.

        A failure in a later clause ends the line like any failure after first audio.
        """
        for clause in split_clauses(prep.spoken):
            async for chunk in provider.stream(clause, prep.locale, prep.rate, tone):
                yield chunk

    async def synthesize(
        self, text: str, language: str, rate: float | None = None, *, voice: str | None = None
    ) -> TtsClip:
        meta = TtsMeta()
        pcm = b"".join(
            [chunk async for chunk in self.stream(text, language, rate, meta, voice=voice)]
        )
        prep = self._prepare(text, language, rate, self._voice(voice))
        return TtsClip(meta.key, meta.provider, pcm, meta.cached, prep.language, prep.rate)

    def schedule_warm(
        self, texts: Iterable[str], language: str, rate: float | None = None
    ) -> asyncio.Task[None] | None:
        """Synthesize lines in the background so they play from cache.

        No-op without providers or a running loop.
        """
        if not self._providers:
            return None
        unique = list(dict.fromkeys(t for t in texts if t and t.strip()))
        try:
            loop = asyncio.get_running_loop()
        except RuntimeError:
            return None
        task = loop.create_task(self._warm(unique, language, rate))
        self._tasks.add(task)  # keep a reference until done
        task.add_done_callback(self._tasks.discard)
        return task

    async def _warm(self, texts: list[str], language: str, rate: float | None) -> None:
        for text in texts:
            try:
                async for _ in self.stream(text, language, rate):
                    pass
            except (TtsUnavailableError, TtsProviderError) as exc:
                log.warning("tts_warm_failed", error=type(exc).__name__)


def _sarvam_voice(settings: Settings, voice: Voice) -> tuple[str, dict[str, str], dict[str, str]]:
    """(model, per-locale models, per-locale speakers) for a voice."""
    if voice == "son":
        speakers = {
            "en-IN": settings.sarvam_tts_speaker_en_son,
            "ta-IN": settings.sarvam_tts_speaker_ta_son,
            "hi-IN": settings.sarvam_tts_speaker_hi_son,
        }
        return settings.sarvam_tts_son_model, {}, speakers
    models = {
        "en-IN": settings.sarvam_tts_model_en,
        "ta-IN": settings.sarvam_tts_model_ta,
        "hi-IN": settings.sarvam_tts_model_hi,
    }
    speakers = {
        "en-IN": settings.sarvam_tts_speaker_en,
        "ta-IN": settings.sarvam_tts_speaker_ta,
        "hi-IN": settings.sarvam_tts_speaker_hi,
    }
    return settings.sarvam_tts_model, models, speakers


def _eleven_voices(settings: Settings, voice: Voice) -> dict[str, str]:
    if voice == "son":
        son = settings.elevenlabs_voice_son
        return {"en-IN": son, "ta-IN": son, "hi-IN": son}
    return {
        "en-IN": settings.elevenlabs_voice_en,
        "ta-IN": settings.elevenlabs_voice_ta,
        "hi-IN": settings.elevenlabs_voice_hi,
    }


def _build_providers(
    settings: Settings, client: httpx.AsyncClient, voice: Voice = DEFAULT_VOICE
) -> list[TtsProvider]:
    available: dict[str, TtsProvider] = {}
    if settings.sarvam_api_key:
        model, models, speakers = _sarvam_voice(settings, voice)
        available["sarvam"] = SarvamTts(
            client,
            api_key=settings.sarvam_api_key,
            model=model,
            models=models,
            speakers=speakers,
            base_url=settings.sarvam_base_url,
        )
    if settings.elevenlabs_api_key:
        available["elevenlabs"] = ElevenTts(
            client,
            api_key=settings.elevenlabs_api_key,
            model=settings.elevenlabs_tts_model,
            fallback_model=settings.elevenlabs_tts_fallback_model,
            voices=_eleven_voices(settings, voice),
            base_url=settings.elevenlabs_base_url,
            first_byte_s=settings.elevenlabs_v3_first_byte_s,
        )
    providers: list[TtsProvider] = []
    for name in (n.strip() for n in settings.tts_provider_order.split(",") if n.strip()):
        if name in available:
            providers.append(available[name])
        else:
            log.warning("tts_provider_skipped", provider=name, reason="no API key or unknown name")
    return providers


_override_tts_service: TtsService | None = None
_default_tts_service: TtsService | None = None


def set_tts_service(service: TtsService | None) -> None:
    """Override the process-wide TTS service (tests)."""
    global _override_tts_service
    _override_tts_service = service


def get_tts_service() -> TtsService:
    global _default_tts_service
    if _override_tts_service is not None:
        return _override_tts_service
    if _default_tts_service is None:
        settings = get_settings()
        client = httpx.AsyncClient(
            timeout=httpx.Timeout(settings.tts_timeout_seconds, connect=3.0),
            limits=httpx.Limits(keepalive_expiry=600),  # keep TLS warm between steps
        )
        _default_tts_service = TtsService(
            _build_providers(settings, client),
            TtsDiskCache(Path(settings.tts_cache_dir), settings.tts_cache_max_mb * 1024 * 1024),
            cdn_base=settings.tts_cdn_base_url,
            default_rate=settings.tts_speech_rate,
            voices={"son": _build_providers(settings, client, "son")},
        )
    return _default_tts_service
