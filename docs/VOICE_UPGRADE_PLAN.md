# Voice upgrade plan: Sarvam + ElevenLabs only

Status: implemented (phases 0-5) on branch feat/voice-sarvam-elevenlabs. Date: 2026-12-09.
v2 change: cloud providers limited to Sarvam and ElevenLabs. Proven parts of the Maga voice pipeline
(`d:/Dakshin_learn/saAAAARTHIIIIII/maga/server/voice/`) are ported where they fit Saarthi.

## 1. Where Saarthi voice is today

| Path | What runs | File |
|---|---|---|
| Mic capture | `VoiceClipRecorder`: 16 kHz PCM16 WAV, energy endpointing, `VOICE_RECOGNITION` source, no noise suppression | `mobile/android/.../voice/VoiceClipRecorder.kt` |
| STT | Device POSTs the whole WAV to `/v1/voice/transcribe`; backend calls Groq Whisper | `backend/app/integrations/groq_stt.py`, `backend/app/api/v1/voice.py:156` |
| TTS heard by the user | **Android on-device `TextToSpeech` only** | `mobile/android/.../voice/TtsSpeaker.kt` |
| TTS on backend | Google Cloud TTS + file cache; never played | `backend/app/integrations/tts.py` |

Gaps:
1. Backend TTS is never heard. `speakInLanguage()` never passes `ttsAudioUrl`; planner URLs (`backend/app/nav/planner.py:340,409`) point at clips nobody synthesizes.
2. TTS cache key omits provider, model and rate.
3. `VoiceController`, `WisprStreamer`, `FallbackRecognizer`, `/voice/token` are dead code.
4. Tamil/Hindi depend on installed Android voices; many phones fall back to English.
5. STT waits for the whole clip, then one upload, then one transcription: no live captions, slow finalize.

## 2. Maga pipeline review: what to take, what to leave

Maga is a live conversational companion (wake word, persistent WebSocket, LLM reply streamed to TTS).
Saarthi speaks mostly **known step text** and takes **one short spoken request** at a time.
So the TTS cache and fallback ideas port directly; the full-duplex session does not.

| Maga feature | Verdict | Reason |
|---|---|---|
| Sarvam realtime STT WS, server VAD (`silence_duration_ms`) | **Take** (Phase 4) | Live captions, faster finalize than upload-then-transcribe. |
| Filler hold (`ends_with_filler` + 1.5 s merge) | **Take**, add Tamil + English fillers | Elders pause mid-sentence; today they get cut off at 1.1 s silence. |
| 1 s pre-roll buffer + replay on failover | **Take** | Zero audio loss when the primary STT drops mid-utterance. |
| Circuit breaker (3 fails → fallback for 60 s) | **Take** | Stops paying a dead provider's timeout every turn. |
| Pre-opened warm socket pool | **Take, simplified** (one spare, not a pair) | Removes ~300 ms handshake. |
| `keyterms` biasing (≤50 terms) | **Take** | Feed app labels (WhatsApp, PhonePe, GPay), contact names if consented, curriculum task names. |
| Explicit `language_code`, never Sarvam `auto` | **Take** | Maga measured `auto` mis-tagging short Hindi as English. Saarthi already knows the app language. |
| Dual socket (codemix + translate pivot) | **Leave** | Doubles STT cost. Saarthi's intent node reads native text. Revisit only if `eval/intent_fidelity_runner.py` shows a gap. |
| `ClauseTTS` clause splitter (first cut at 6 chars) | **Take** for dynamic replies; step text is short and cached whole | Low time-to-first-audio on live-agent replies. |
| Per-clause provider failover inside one line | **Take** | A failed clause is spoken by the other provider; no silence. |
| Disk cache keyed on provider+voice+lang+model settings+tone+text | **Take**, add rate and a size cap | Fixes gap 2. Maga's cache has no eviction; add LRU by total bytes. |
| `normalize_for_tts` (loanwords, Indian number grouping, digit-by-digit OTP/phone) | **Take**, extend to **Tamil** | Maga's version is Hindi-only (`if not lang.startswith("hi"): return text`). |
| ElevenLabs v3 tone tags (`tone_for`) | **Take**, rewrite table for Saarthi | Map to `scam_guard` alerts → `[serious, firm but kind]`, sensitive-screen halt → `[calm, reassuring]`, success → `[warmly]`. Add Tamil patterns. |
| v3 first-byte timeout 2 s → `eleven_flash_v2_5` | **Take** | Keeps v3 expressiveness without its tail latency. |
| Raw 16 kHz s16le PCM streamed to `AudioTrack` | **Take** | Replaces the unused MediaPlayer-URL path; playback starts on the first chunk. |
| `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` | Already in Saarthi | — |
| `AcousticEchoCanceler` + `NoiseSuppressor`, `VOICE_COMMUNICATION` source | **Take** | Cheap STT accuracy win; AEC needed for barge-in while TTS plays. |
| Instant ack clip when the reply is slow (800 ms) | **Take**, Saarthi wording | Planning takes seconds. Cached "சரி, பார்க்கிறேன்" / "ठीक है, देखता हूँ" / "Okay, let me check". No "maa" persona. |
| `warm()` pre-cache of fixed lines at startup | **Take** | `GuidedStrings` lines, halt and scam lines, acks, starter-curriculum steps, in 3 languages. |
| Turn-scoped listen ids | **Take** with streaming STT | A stale "done" can never close a new mic turn. |
| Barge-in closes the upstream TTS HTTP stream | **Take** | Stops paying for audio nobody hears. |
| ElevenLabs multi-key rotation | **Leave** | Rotating keys to dodge quota can breach ElevenLabs terms. Keep one key; keep the 429 rest timer. |
| Wake word (sherpa-onnx, always-on foreground mic) | **Leave for now** | Battery, privacy and Play policy cost (`docs/PLAY_POLICY.md`). Separate decision. |
| Son / daughter personas | **Leave** | Maga-specific. Saarthi gets one voice per language. |
| OpenAI STT, AWS Polly fallbacks | **Leave** | Sarvam + ElevenLabs only. |

Maga gaps to fix while porting: Hindi-only text handling; unbounded cache; sync `read_bytes()` in async code (use `asyncio.to_thread`); files over 500 lines (`sarvam.py`); `os.environ` reads scattered through classes (Saarthi uses `get_settings()`).

## 3. Provider roles

| Job | Primary | Fallback | Offline last resort |
|---|---|---|---|
| STT | Sarvam Saaras v4 (`mode=codemix`, explicit `language_code`, keyterms) | ElevenLabs Scribe v2 (batch) / Scribe v2 Realtime (stream) | none (user taps instead) |
| TTS | Per language, chosen in Phase 0 voice lab: Sarvam Bulbul v4-flash or ElevenLabs (v3 with tone tags → flash v2.5) | The other provider, per clause | Android on-device TTS, only when the backend is unreachable |

Groq Whisper and Google TTS are removed. Android TTS stays only as the no-network fallback, so a guided step is never silent.
All model IDs, voice IDs and provider order live in settings.

## 4. Phases

### Phase 0: voice lab (1 day)
- Port Maga `voice/bench.py` + `voice/lab.py` ideas into `eval/voice_lab/`: per provider, per language (en-IN, ta-IN, hi-IN):
  - TTS time-to-first-byte p50/p95, 20 real step texts, side-by-side WAVs for listening.
  - STT WER + latency on the existing clips in `eval/speech/`.
- Pin model and voice IDs from live API calls (docs disagree: Bulbul v3 vs v4-flash default; ElevenLabs v3 vs v4).
- Output: primary TTS provider per language and chosen voices in `.env.example`, with results in `docs/evals/VOICE_LAB.md`.

### Phase 1: backend voice core + TTS
New package `backend/app/integrations/voice/` (each file < 400 lines):
- `text.py`: `split_clauses`, `normalize_for_tts` for **hi and ta** (loanwords → script, Indian number grouping, digit-by-digit for 5+ digits, ₹ ranges), `tone_for` (Saarthi table, en/hi/ta).
- `cache.py`: async disk cache, key `sha256(provider|model|voice|lang|rate|settings|tone|text)`, LRU eviction at `TTS_CACHE_MAX_MB`.
- `sarvam_tts.py`: Bulbul stream, `output_audio_codec=linear16`, `speech_sample_rate=16000`, pace from rate.
- `eleven_tts.py`: `/v1/text-to-speech/{voice}/stream?output_format=pcm_16000`, v3 + tone tag with 2 s first-byte cutoff → flash; `language_code` on flash; 429 rest timer.
- `tts_service.py`: `ClauseTTS`-style per-clause failover between the two, sample-alignment carry, `warm()` pre-cache, ack lines.
- Endpoints in `backend/app/api/v1/voice.py`:
  - `POST /v1/voice/tts/stream` → chunked `audio/L16;rate=16000` (cache hit streams from disk).
  - `POST /v1/voice/ack` → cached ack PCM for a language.
  - Keep `POST /v1/voice/tts` (URL form) for prefetch; serve `.pcm`.
- Planner: replace precomputed `tts_audio_url` with a background warm of the first 2 step clips.
- Delete `GoogleCloudTtsProvider`, `tts_provider`, `tts_api_key`.

### Phase 2: batch STT on Sarvam + ElevenLabs
- `sarvam_stt.py` (REST `/speech-to-text`, saaras v4, codemix, keyterms) and `eleven_stt.py` (Scribe v2 `/v1/speech-to-text`).
- `stt_chain.py`: Sarvam → ElevenLabs, circuit breaker (3 fails → 60 s), fallback on timeout / 5xx / 429 only.
- `detect_lang` per turn: extend Maga's Devanagari ratio check with Tamil script (`\u0B80-\u0BFF`).
- Keyterms: backend builds them from the session's app map labels + curriculum; device sends nothing extra.
- `/v1/voice/transcribe` contract unchanged → Flutter needs no change.
- Delete `groq_stt.py`, `groq_stt_model`.

### Phase 3: device plays neural audio
- New `voice/PcmPlayer.kt`: `AudioTrack` `MODE_STREAM`, `PERFORMANCE_MODE_LOW_LATENCY`, `USAGE_ASSISTANCE_ACCESSIBILITY`, dedicated thread, `flush()` on stop.
- `TtsSpeaker.speak()`:
  1. In-memory LRU (≈20 clips) hit → play now (Repeat / Back).
  2. Else stream `/v1/voice/tts/stream`; if no first chunk within **1.2 s** → Android TTS.
  3. No network → Android TTS.
- `slower()` re-requests at the new rate; `stop()` flushes `AudioTrack` and cancels the HTTP call (server closes its upstream stream).
- `PlanAheadExecutor`: prefetch the next step clip while the current one plays.
- Chat request flow: if the reply is not ready in 800 ms, play the cached ack.
- Settings toggle "Natural voice / Phone voice" (`preferences_screen.dart` → `settings_store.dart` → `SaarthiBridge.applySettings`). Phone voice makes no TTS network calls.

### Phase 4: streaming STT with live captions
- Capture: `VOICE_COMMUNICATION` source + `AcousticEchoCanceler` + `NoiseSuppressor` when available; 20 ms frames.
- New backend WS `/v1/voice/listen`: device sends PCM frames + `{"type":"end_of_speech"}`; server relays to Sarvam realtime STT with server VAD, returns `partial` / `final` JSON with a turn id.
  - Port Maga `_utterance` loop minus the translate socket; one warm spare socket; 20 s pings; recycle before the 1800 s cap.
  - Filler hold with en/hi/ta fillers (e.g. "and", "so", "um", "और", "तो", "அப்புறம்", "அதனால", "ம்ம்", "apram").
  - Pre-roll buffer; on Sarvam failure replay the buffer into ElevenLabs Scribe v2 Realtime.
- Device: `SessionStreamClient` pattern (OkHttp WS); partials go to Flutter via a bridge event like `onVoiceLevel`; Listening screen shows them.
- Tap-and-hold or second tap sends `end_of_speech` at once.
- Keep `/v1/voice/transcribe` as the fallback when the WS cannot open.

### Phase 5: limits, privacy, cleanup
- Daily per-install caps: TTS characters (cache hits free) and STT seconds, in `UsageVoice` (Alembic migration).
- `docs/PRIVACY.md` + onboarding consent text: name Sarvam and ElevenLabs as processors; audio and step text go to them; Saarthi stores no recordings. Note that ElevenLabs zero-retention is enterprise-only.
- Remove Wispr dead code (`VoiceController`, `WisprStreamer`, `FallbackRecognizer`, `/voice/token`, `wispr_*` settings) in its own commit.
- Update `docs/CONFIG.md`, `docs/ARCHITECTURE.md`, `saarthi-docs/02-voice-pipeline-wispr-flow.md`.

## 5. Config (`.env.example`)

```
SARVAM_API_KEY=
ELEVENLABS_API_KEY=
STT_PROVIDER_ORDER=sarvam,elevenlabs
SARVAM_STT_MODEL=saaras:v4
SARVAM_STT_MODE=codemix
STT_SILENCE_MS=1000
STT_FILLER_HOLD_MS=1500
ELEVENLABS_STT_MODEL=scribe_v2
TTS_PROVIDER_EN=sarvam
TTS_PROVIDER_TA=sarvam
TTS_PROVIDER_HI=elevenlabs
SARVAM_TTS_MODEL=bulbul:v4-flash
SARVAM_TTS_SPEAKER_EN=
SARVAM_TTS_SPEAKER_TA=
SARVAM_TTS_SPEAKER_HI=
ELEVENLABS_TTS_MODEL=eleven_v3
ELEVENLABS_TTS_FALLBACK_MODEL=eleven_flash_v2_5
ELEVENLABS_V3_FIRST_BYTE_S=2.0
ELEVENLABS_VOICE_EN=
ELEVENLABS_VOICE_TA=
ELEVENLABS_VOICE_HI=
TTS_CACHE_MAX_MB=500
```

The `TTS_PROVIDER_*` values above are placeholders until Phase 0 decides. Missing key → provider skipped with a startup warning; keys never logged.

## 6. Tests (written first, per phase)

- Port and adapt Maga `voice/test_voice.py` cases: clause cutting (`Dr.`, `2.5`, first-clause 6-char rule), filler hold, Hindi numbers, ₹ ranges, digit-by-digit OTP.
- New Tamil cases: numbers, loanwords, fillers, `detect_lang` on Tamil / Tanglish / English.
- `httpx.MockTransport`: request shape per provider; per-clause TTS failover; v3 slow first byte → flash (not cached as v3); STT chain fallback + breaker; cache key covers rate and provider; LRU eviction.
- WS `/v1/voice/listen`: fake Sarvam socket → partials, final, filler merge, failover replays buffered audio, stale turn id dropped.
- Kotlin: `TtsSpeaker` falls back to Android TTS after 1.2 s; LRU hit makes no network call; `stop()` flushes `PcmPlayer`.
- Flutter: settings toggle persists and reaches the bridge; Listening screen renders partials.
- Device checks (`docs/DEVICE_CHECKS.md`): ta/hi/en on a phone with no Tamil Android voice; airplane mode; barge-in during neural audio; slow speaker with mid-sentence pauses.

## 7. Risks

| Risk | Mitigation |
|---|---|
| Network delay before a step is spoken | Pre-cache + prefetch; 1.2 s cutoff → Android TTS |
| Voice changes mid-session on failover | One provider per language; failover only on error |
| Cost | Shared cache across installs; daily caps; no dual STT socket |
| Model IDs drift | Settings only; Phase 0 pins them |
| Tamil quality unknown | Phase 0 listening test decides the Tamil provider |
| Privacy | Consent text + PRIVACY.md updated before release |

## 8. Order

Phase 0 → 1 → 3 (users hear the new voice), Phase 2 in parallel with 1. Then 4, then 5.
