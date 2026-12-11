"""Application configuration — values come from environment / .env file only."""
from __future__ import annotations

from pydantic import AliasChoices, Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    # env_ignore_empty: a blank `KEY=` line in .env keeps the default instead of
    # overriding it with "" (a blank voice ID would otherwise reach the TTS APIs).
    model_config = SettingsConfigDict(
        env_file=".env", env_file_encoding="utf-8", extra="ignore", env_ignore_empty=True
    )

    # Database
    database_url: str = Field(description="Async Postgres DSN, e.g. postgresql+asyncpg://...")
    # Secrets
    groq_api_key: str = ""
    sarvam_api_key: str = ""
    elevenlabs_api_key: str = ""
    # JWT
    jwt_secret: str = Field(description="HMAC secret for device JWTs")
    jwt_algorithm: str = "HS256"
    jwt_expire_days: int = 30
    # Voice usage caps per install per day (cached TTS clips are free)
    voice_daily_stt_seconds_cap: int = 1200  # 20 min of speech
    voice_daily_tts_chars_cap: int = 20000
    # Neural TTS (Sarvam primary, ElevenLabs fallback; defaults from docs/evals/VOICE_LAB.md)
    tts_provider_order: str = "sarvam,elevenlabs"
    tts_cdn_base_url: str = "http://localhost:8000/v1/voice/tts"
    tts_cache_dir: str = ".tts_cache"
    tts_cache_max_mb: int = 500
    tts_timeout_seconds: float = 10.0
    tts_speech_rate: float = 0.85
    sarvam_base_url: str = "https://api.sarvam.ai"
    # Most natural voice per language (conversational styles, not narration/ads).
    # en/hi share the "Roopa" persona; Tamil uses bulbul:v3 `kavitha`, because
    # v4-flash has only male narrator/ads Tamil voices. Blank model = sarvam_tts_model.
    sarvam_tts_model: str = "bulbul:v4-flash"
    sarvam_tts_model_en: str = ""
    sarvam_tts_model_ta: str = "bulbul:v3"
    sarvam_tts_model_hi: str = ""
    sarvam_tts_speaker_en: str = "roopa_en_conversational"
    sarvam_tts_speaker_ta: str = "kavitha"
    sarvam_tts_speaker_hi: str = "roopa_hi_conversational"
    # A09 son voice: bulbul:v3 male speakers, picked from Sarvam's list, not yet by ear.
    sarvam_tts_son_model: str = "bulbul:v3"
    sarvam_tts_speaker_en_son: str = "aditya"
    sarvam_tts_speaker_ta_son: str = "vijay"
    sarvam_tts_speaker_hi_son: str = "aditya"
    elevenlabs_base_url: str = "https://api.elevenlabs.io"
    elevenlabs_tts_model: str = "eleven_multilingual_v2"
    elevenlabs_tts_fallback_model: str = "eleven_flash_v2_5"
    elevenlabs_v3_first_byte_s: float = 2.0
    elevenlabs_voice_en: str = "Xb7hH8MSUJpSbSDYk0k2"
    elevenlabs_voice_ta: str = "Xb7hH8MSUJpSbSDYk0k2"
    elevenlabs_voice_hi: str = "Xb7hH8MSUJpSbSDYk0k2"
    # A09 son voice (ElevenLabs premade "George").
    elevenlabs_voice_son: str = "JBFqnCBsd6RMkjVDRZzb"
    # Speech-to-text (Sarvam primary, ElevenLabs fallback)
    stt_provider_order: str = "sarvam,elevenlabs"
    stt_timeout_seconds: float = 15.0
    sarvam_stt_model: str = "saaras:v4"
    sarvam_stt_mode: str = "codemix"
    elevenlabs_stt_model: str = "scribe_v1"
    # LLM provider & model tiers
    groq_base_url: str = "https://api.groq.com/openai/v1"
    stt_max_audio_bytes: int = 4_000_000
    llm_fast_model: str = "openai/gpt-oss-20b"
    llm_reasoning_model: str = "openai/gpt-oss-120b"
    llm_vision_model: str = "qwen/qwen3.8-27b"
    llm_fast_fallbacks: str = "openai/gpt-oss-120b,allam-2-7b"
    llm_reasoning_fallbacks: str = "openai/gpt-oss-20b"
    llm_vision_fallbacks: str = ""
    groq_model: str = "openai/gpt-oss-20b"
    groq_vision_model: str = "qwen/qwen3.8-27b"
    groq_temperature: float = 0.1
    llm_intent_timeout_seconds: float = 4.5
    llm_resolve_timeout_seconds: float = 3.0
    llm_plan_timeout_seconds: float = 5.0
    groq_plan_timeout_seconds: float = 5.0
    groq_resolve_timeout_seconds: float = 3.0
    live_agent_kb_threshold: float = 0.40
    auto_plan_threshold: float = 0.65
    confirm_threshold: float = 0.40
    live_agent_confidence_threshold: float = 0.55
    live_agent_cache_ttl_seconds: int = 3600
    fuzzy_fingerprint_threshold: float = 0.8
    vision_min_labeled_clickables: int = 3
    embedding_model: str = "embeddinggemma-300m"
    embedding_hf_model_id: str = "google/embeddinggemma-300m"
    embedding_dim: int = 768
    embedding_version: str = "2"
    embedding_timeout_seconds: float = 5.0
    hf_token: str = ""
    # Redis & Session State
    redis_enabled: bool = False
    redis_url: str = "redis://localhost:6379/0"
    session_state_ttl_seconds: int = 3600
    # OpenTelemetry
    otel_enabled: bool = True
    otel_service_name: str = "saarthi-backend"
    otel_exporter_otlp_endpoint: str | None = None
    # Misc
    app_env: str = "development"
    log_level: str = "INFO"
    # Keyless mock & latency instrumentation
    saarthi_mock: bool = False
    # Maga mode (Tier C of the Maga port): server-side turn memory, conversation history, Q&A
    # experts. OFF by default; set SAARTHI_MAGA_MODE=1 only for the maga demo build.
    saarthi_maga_mode: bool = False
    # Per-person memory files for the ported context engine (Tier B, memory_family_share).
    context_dir: str = "data/context"
    latency_log_path: str = Field(
        default="logs/latency.jsonl",
        validation_alias=AliasChoices("LATENCY_LOG", "LATENCY_LOG_PATH", "latency_log_path"),
    )
    slow_turn_filler_ms: int = 800
    # Cloud vision selection (visual intelligence Phase 3). Provisional limits approved 2026-12-09.
    # Master switch: OFF until real on-device OCR and redaction are independently verified.
    vision_cloud_enabled: bool = False
    vision_daily_per_install: int = 20
    vision_per_task: int = 3
    vision_daily_global: int = 2000
    # Scam Shield tier 2 (Groq fast tier) calls per install per IST day.
    scam_tier2_daily_per_install: int = 30
    vision_max_image_long_edge_px: int = 768
    vision_max_image_bytes: int = 300_000
    vision_timeout_seconds: float = 6.0
    vision_max_output_tokens: int = 300
    vision_reasoning_effort: str = "low"
    vision_max_candidates: int = 40
    vision_day_timezone: str = "Asia/Kolkata"
    # Comma list of on-device OCR/redaction engine ids that passed independent verification.
    # Empty = none verified yet, so every upload is refused even if vision_cloud_enabled is true.
    vision_redaction_engines_allowed: str = ""
    # Largest share of edge-dense crop area the phone may leave un-redacted (it reports this value).
    vision_max_uncovered_text_ratio: float = 0.0
    # Published Groq price for qwen/qwen3.8-27b (USD per 1M tokens), used only for cost estimates.
    vision_price_input_per_m_usd: float = 0.80
    vision_price_output_per_m_usd: float = 4.00


_settings: Settings | None = None


def get_settings() -> Settings:
    global _settings
    if _settings is None:
        _settings = Settings()  # type: ignore[call-arg]
    return _settings
