# Saarthi AI v2 — Engineering Progress Log

Branch: `feat/saarthi-v2` (branched from `main` at `d67e16b`)

---

## Phase 0 — Audit and baseline
- **Date:** 2026-11-29
- **Summary:**
  - Created branch `feat/saarthi-v2` and audited the full repository across Flutter (`mobile/lib/`), Android native (`mobile/android/app/src/main/kotlin/ai/saarthi/` & debug crawler), schemas (`docs/schemas/`, `scripts/gen_models.py`), and FastAPI/LangGraph backend (`backend/app/`).
  - Wrote [docs/AUDIT.md](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/docs/AUDIT.md) comparing actual code vs. target architecture and verifying the 4 audit claims (`text-embedding-004` usage, local sensitive-screen detection without `FLAG_SECURE`, offline plan reachability vs. unwired voice input, REST-only transport).
  - Created [docs/CONFIG.md](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/docs/CONFIG.md) documenting backend env vars, hardcoded constants, and mobile defaults.
  - Fixed trivial baseline breakages to reach 100% green across backend, Flutter, and Android unit tests + lint.
- **Files touched:**
  - `docs/AUDIT.md` (new)
  - `docs/CONFIG.md` (new)
  - `docs/PROGRESS.md` (new)
  - `eval/REPORT.md` (refreshed via `python eval/report.py`)
  - `mobile/android/gradle.properties` (`android.jetifier.ignorelist=bcprov-jdk18on`)
  - `mobile/android/app/build.gradle.kts` (`lint { disable += "PropertyEscape" }`)
  - `mobile/android/app/src/main/kotlin/ai/saarthi/screen/Redactor.kt` (fixed `UPI_REGEX` lookahead so emails are not half-masked)
  - `mobile/android/app/src/main/kotlin/ai/saarthi/voice/VoiceController.kt` (handled `SecurityException` and `MissingPermission` lint on `AudioRecord`)
- **Tests / Verification:**
  - Backend: `python -m ruff check .` (PASS), `python -m mypy app` (PASS, 46 files), `python -m pytest --tb=short -q` (59 passed)
  - Secrets & Eval: `python scripts/check_secrets.py` (PASS), `python eval/report.py` (70/70, 100.0%)
  - Flutter: `flutter --no-version-check analyze` (PASS), `flutter --no-version-check test` (10 passed)
  - Android: `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --no-daemon` (20 unit tests passed, lint PASS)
- **Open issues (carried to Phases 1–13):**
  - `text-embedding-004` is hardcoded in `backend/app/integrations/gemini.py` (retired Jan 2026) -> **Phase 1**.
  - Deprecated `google.generativeai` SDK in `backend/app/integrations/gemini.py` and `gemini-3.5-flash-lite` default -> **Phase 1 / LLM phases**.
  - All backend transport is REST per call; session state is DB/in-memory without Redis or WebSocket stream -> **Phase 2**.
  - Voice input path is not wired between `MainActivity` / Flutter and `VoiceController` / `WisprStreamer` -> **Phase 3**.
  - No `alembic` configuration exists yet under `backend/` -> resolved in Phase 1.
  - `mobile/lib/core/backend_api.dart` had pre-existing formatting-only diff left out of Phase 0 changes.

---

## Phase 1 — Embedding migration
- **Date:** 2026-11-29
- **Summary:**
  - Configured `EMBEDDING_MODEL=gemini-embedding-2`, `EMBEDDING_DIM=768`, `EMBEDDING_VERSION=1`, and `EMBEDDING_TIMEOUT_SECONDS=5.0` in [backend/app/core/config.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/core/config.py), [.env.example](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/.env.example), and [docs/CONFIG.md](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/docs/CONFIG.md).
  - Introduced swappable `Embedder` protocol + `GeminiEmbedder` on the `google-genai` SDK (with L2 normalization for MRL 768-d vectors, multi-item `UserContent` batching, and HTTP 429 `GeminiRateLimitedError`) in [backend/app/integrations/embedder.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/integrations/embedder.py) and removed all references to `text-embedding-004` from [backend/app/integrations/gemini.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/integrations/gemini.py).
  - Added `embedding_model` and `embedding_version` columns + `idx_nav_destinations_emb_model` index to `NavDestinationRow` ([backend/app/db/models.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/db/models.py)) and [backend/app/db/migrations/0002_nav_kb.sql](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/db/migrations/0002_nav_kb.sql), updated `EmbeddingVector` to resolve configured dimensions lazily so SQLite CI & Alembic work cleanly without `.env`, and added Alembic config + revisions (`0001_baseline`, `0002_embedding_versioning`).
  - Updated `search_destinations` ([backend/app/nav/search.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/nav/search.py)) to compare vectors only when `embedding_model == active_model` and dimensions match, keeping 0.85 vector + 0.15 lexical scoring and HTTP 429 lexical fallback.
  - Updated `upsert_nav_destination` ([backend/app/nav/importer.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/nav/importer.py)) to store model/version metadata, and implemented idempotent, resumable batch re-embedding with 429 exponential backoff in [backend/app/nav/reembed.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/nav/reembed.py) and [scripts/reembed.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/scripts/reembed.py).
- **Files touched:**
  - `.env.example`, `docs/CONFIG.md`, `docs/PROGRESS.md`, `backend/pyproject.toml`
  - `backend/alembic.ini`, `backend/app/db/alembic/{env.py,script.py.mako,versions/0001_baseline.py,versions/0002_embedding_versioning.py}`
  - `backend/app/core/config.py`, `backend/app/db/models.py`, `backend/app/db/migrations/0002_nav_kb.sql`
  - `backend/app/integrations/{embedder.py,gemini.py}`
  - `backend/app/nav/{importer.py,reembed.py,search.py}`, `scripts/reembed.py`
  - `backend/tests/nav/{test_nav_phase1.py,test_embedding_migration.py}`
- **Tests / Verification:**
  - Backend: `python -m ruff check . ../scripts/reembed.py` (PASS), `python -m mypy app` (PASS, 51 files), `python -m pytest --tb=short -q` (66 passed; 7 new tests in `test_embedding_migration.py`)
  - Secrets & ref check: `check_secrets.py` (PASS), zero remaining code/config references to `text-embedding-004`
  - Flutter: `flutter --no-version-check analyze` (PASS), `flutter --no-version-check test` (10 passed)
  - Android: `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --no-daemon` (20 unit tests passed, lint PASS)
- **Open issues:**
  - `call_gemini_structured` in `gemini.py` still uses `google.generativeai` until structured LLM prompt/vision upgrades in later phases (causes 1 deprecation warning in `test_intent.py`).
  - `gemini-3.5-flash-lite` default remains until LLM agent/planner phases verify and upgrade the generative model ID.

---

## Phase 2 — Cloud transport and session state
- **Date:** 2026-11-29
- **Summary:**
  - Defined `ScreenDiff` and all 10 WebSocket stream message types (`utterance`, `screen_snapshot`, `screen_diff`, `tap_observed`, `step_directive`, `plan`, `speak`, `halt`, `ack`, `error`) in [docs/schemas/SessionStream.json](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/docs/schemas/SessionStream.json), updated [scripts/gen_models.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/scripts/gen_models.py), and regenerated Pydantic v2 (`schemas.py`) and Kotlin (`Models.kt`) models.
  - Added persistent WebSocket stream endpoint `GET /v1/sessions/{session_id}/stream` in [backend/app/api/v1/sessions.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/api/v1/sessions.py) with Bearer/token auth (`verify_ws_install_id`), sequence deduplication, `screen_diff` reconstruction + `SNAPSHOT_RESYNC_REQUIRED` fallback, and full compatibility with existing REST endpoints.
  - Added Redis-backed `SessionStateStore` with sliding TTL (`REDIS_URL`, `SESSION_STATE_TTL_SECONDS`) and in-memory TTL fallback for tests in [backend/app/agent/session_store.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/agent/session_store.py) so sessions survive server restarts and reconnects.
  - Added Android `ScreenDiffBuilder` and `SessionStreamClient` ([mobile/android/app/src/main/kotlin/ai/saarthi/net/SessionStreamClient.kt](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/mobile/android/app/src/main/kotlin/ai/saarthi/net/SessionStreamClient.kt)) sending full `RedactedSnapshot` on screen changes, compact `screen_diff` on content updates, and exponential-backoff WebSocket resume by `session_id`.
  - Added PII-safe OpenTelemetry tracing (`OTEL_ENABLED`, `OTEL_SERVICE_NAME`, `OTEL_EXPORTER_OTLP_ENDPOINT`) in [backend/app/core/tracing.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/core/tracing.py) with strict attribute allowlisting (zero transcripts or screen text in spans).
  - Added India-region (`asia-south1`, Mumbai) deployment config in [backend/Dockerfile](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/Dockerfile), [.env.prod.example](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/.env.prod.example), and [docs/DEPLOY.md](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/docs/DEPLOY.md), and updated [docs/CONFIG.md](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/docs/CONFIG.md).
- **Files touched:**
  - `docs/schemas/SessionStream.json`, `scripts/gen_models.py`, `backend/app/agent/schemas.py`, `mobile/android/app/src/main/kotlin/ai/saarthi/net/model/Models.kt`
  - `backend/app/core/{config.py,auth.py,tracing.py}`, `backend/app/agent/session_store.py`, `backend/app/api/v1/sessions.py`, `backend/app/main.py`
  - `mobile/android/app/src/main/kotlin/ai/saarthi/net/{ScreenDiffBuilder.kt,SessionStreamClient.kt}`
  - `backend/Dockerfile`, `.env.example`, `.env.prod.example`, `backend/pyproject.toml`, `docs/{CONFIG.md,DEPLOY.md,PROGRESS.md}`
  - `backend/tests/contract/test_schemas.py`, `backend/tests/api/test_ws_stream.py`, `mobile/android/app/src/test/kotlin/ai/saarthi/net/SessionStreamTest.kt`
- **Tests / Verification:**
  - Backend: `python -m ruff check .` (PASS), `python -m mypy app` (PASS, 53 files), `python -m pytest --tb=short -q` (70 passed, including full WhatsApp font-size WebSocket disconnect/resume & OTel span safety test)
  - Flutter: `flutter --no-version-check analyze` (PASS), `flutter --no-version-check test` (10 passed)
  - Android: `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --no-daemon` (23 unit tests passed including 3 new `SessionStreamTest` tests, lint PASS)
- **Open issues:**
  - `SaarthiAccessibilityService` still keeps its REST recovery path until Plan-Ahead execution (Phase 5) wires `SessionStreamClient` into live guidance events.

---

## Phase 3 — Voice pipeline
- **Date:** 2026-11-29
- **Summary:**
  - Added swappable `SpeechRecognizer` interface ([SpeechRecognizer.kt](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/mobile/android/app/src/main/kotlin/ai/saarthi/voice/SpeechRecognizer.kt)) and energy-based `SilenceCommitDetector` ([SilenceCommitDetector.kt](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/mobile/android/app/src/main/kotlin/ai/saarthi/voice/SilenceCommitDetector.kt), default ~800 ms) integrated into [WisprStreamer.kt](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/mobile/android/app/src/main/kotlin/ai/saarthi/voice/WisprStreamer.kt), plus manual `commitNow()` and a visible "Done" tap target in [chat_screen.dart](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/mobile/lib/features/conversation/chat_screen.dart).
  - Verified Wispr Flow client-auth WebSocket (`?client_key=Bearer%20<JWT>`) and `context` dictionary (`app.name`, `app.type="ai"`, `dictionary_context` for redacted UI labels) and wired both into `WisprStreamer` and `/v1/voice/token`.
  - Added fast-path quick-reply parsing (`aama`, `illa`, `haan`, `nahin`, `yes`, `no`, `repeat`, `stop`) in both [ControlGrammar.kt](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/mobile/android/app/src/main/kotlin/ai/saarthi/voice/ControlGrammar.kt) and [backend/app/agent/nodes/intent.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/agent/nodes/intent.py) skipping LLM calls.
  - Implemented cloud neural TTS (`TtsProvider` + `TtsCacheStorage`) keyed by `sha256(language + voice + text)` behind CDN URLs in [backend/app/integrations/tts.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/integrations/tts.py) and `/v1/voice/tts` endpoints ([backend/app/api/v1/voice.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/api/v1/voice.py)), plus Android `TtsSpeaker` cached URL playback with Android TTS fallback (`0.85f` speech rate) and barge-in stop.
  - Added offline connectivity detection (`OfflinePromptPlayer.kt`, `ACCESS_NETWORK_STATE`), bundled pre-recorded `offline_{en,ta,hi}.wav` clips, and large tappable offline plan cards in [chat_screen.dart](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/mobile/lib/features/conversation/chat_screen.dart).
- **Files touched:**
  - `backend/app/core/config.py`, `backend/app/integrations/tts.py`, `backend/app/api/v1/voice.py`, `backend/app/agent/nodes/intent.py`, `backend/app/agent/prompts/messages.py`, `.env.example`, `docs/{CONFIG.md,PROGRESS.md}`
  - `mobile/android/app/src/main/AndroidManifest.xml`, `mobile/android/app/src/main/res/raw/offline_{en,ta,hi}.wav`
  - `mobile/android/app/src/main/kotlin/ai/saarthi/voice/{SpeechRecognizer.kt,SilenceCommitDetector.kt,WisprStreamer.kt,ControlGrammar.kt,TtsSpeaker.kt,OfflinePromptPlayer.kt}`, `mobile/android/app/src/main/kotlin/ai/saarthi/bridge/SaarthiHostApiImpl.kt`
  - `mobile/lib/core/{saarthi_bridge.dart,backend_api.dart}`, `mobile/lib/features/conversation/chat_screen.dart`
  - `backend/tests/api/test_voice_tts.py`, `mobile/android/app/src/test/kotlin/ai/saarthi/voice/VoicePipelineTest.kt`, `mobile/test/chat_screen_test.dart`
- **Tests / Verification:**
  - Backend: `python -m ruff check .` (PASS), `python -m mypy app` (PASS, 54 files), `python -m pytest --tb=short -q` (81 passed; 11 new tests in `test_voice_tts.py`)
  - Flutter: `flutter --no-version-check analyze` (PASS), `flutter --no-version-check test` (12 passed; 2 new offline/Done widget tests)
  - Android: `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --no-daemon` (26 unit tests passed, lint PASS)
- **Open issues:**
  - `mobile/lib/core/backend_api.dart` now includes `offlinePlanFor` helper (alongside prior formatting).

---

## Phase 4 — Safety hardening
- **Date:** 2026-11-29
- **Summary:**
  - Expanded backend safety denylists and veto rules (`_DENY_PACKAGES` for UPI/banking/wallet/Aadhaar/DigiLocker, `REMOTE_ACCESS_PACKAGES` for AnyDesk/TeamViewer/QuickSupport/RustDesk/AirDroid, `_HIGH_RISK_LABELS` for payment/delete-account/sign-out/factory-reset, `veto_step_reason`) in [backend/app/safety/policy.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/safety/policy.py) and wired plan-step veto checks into `safety_node` ([backend/app/agent/nodes/safety.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/agent/nodes/safety.py)).
  - Added `GET /v1/safety/config` ([backend/app/api/v1/safety.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/api/v1/safety.py)) serving denylists for local caching.
  - Implemented local-only `SafetyConfigCache`, `SensitiveScreenDetector` (`isPassword`, numeric password `InputType`, cached package denylist, EN/TA/HI keywords, and documented `FLAG_SECURE` Phase 0 finding), and `ScamGuard` (`TelephonyManager` call state + payment/remote-access app pause with "Continue"/"Stop") under `mobile/android/app/src/main/kotlin/ai/saarthi/safety/`.
  - Wired `SaarthiAccessibilityService` to immediately close the overlay (`stopGuidanceAndRestoreBubble`), speak the localized halt line, and send a `SENSITIVE` halt event with zero screen content (`BackendClient.sendSensitiveHalt`), plus fixed `BackendClient.snapshotToJson` to propagate `s.isSensitive`.
- **Files touched:**
  - `backend/app/safety/policy.py`, `backend/app/agent/nodes/safety.py`, `backend/app/api/v1/safety.py`, `backend/app/main.py`
  - `mobile/android/app/src/main/AndroidManifest.xml`, `mobile/android/app/src/main/kotlin/ai/saarthi/safety/{SafetyConfigCache.kt,SensitiveScreenDetector.kt,ScamGuard.kt}`
  - `mobile/android/app/src/main/kotlin/ai/saarthi/{screen/ScreenNormalizer.kt,net/BackendClient.kt,accessibility/SaarthiAccessibilityService.kt}`
  - `backend/tests/agent/test_safety_p4.py`, `mobile/android/app/src/test/kotlin/ai/saarthi/safety/SafetyHardeningTest.kt`, `docs/PROGRESS.md`
- **Tests / Verification:**
  - Backend: `python -m ruff check .` (PASS), `python -m mypy app` (PASS, 55 files), `python -m pytest --tb=short -q` (89 passed; 8 new tests in `test_safety_p4.py`)
  - Flutter: `flutter --no-version-check analyze` (PASS), `flutter --no-version-check test` (12 passed)
  - Android: `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --no-daemon` (30 unit tests passed including 4 in `SafetyHardeningTest`, lint PASS)
- **Open issues:**
  - None blocking; Phase 5 wires `SessionStreamClient` plan-ahead execution and async verification.

---

## Phase 5 — Plan-ahead execution
- **Date:** 2026-11-29
- **Summary:**
  - Extended `StepSpec` (`target_selector`, `instructions_by_lang`, `tts_audio_url`, `expected_after_signature`) and `SessionStream` (`plan_ahead`) in [docs/schemas/StepSpec.json](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/docs/schemas/StepSpec.json), [docs/schemas/SessionStream.json](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/docs/schemas/SessionStream.json), and [scripts/gen_models.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/scripts/gen_models.py), and regenerated Pydantic v2 and Kotlin DTOs.
  - Added swappable `Planner` and `StepVerifier` interfaces in [backend/app/agent/interfaces.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/agent/interfaces.py).
  - Enriched Layer 1 KB plans in [backend/app/nav/planner.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/nav/planner.py) with `target_selector` fallback chains, localized instructions (`en`/`ta`/`hi`/`ta_mixed`), SHA-256 cached `tts_audio_url` links, and `expected_after_signature` fingerprints.
  - Wired asynchronous `verify_node` -> `recover_node` background checking on `/v1/sessions/{id}/stream` ([backend/app/api/v1/sessions.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/api/v1/sessions.py)) so on-script plan-ahead steps receive immediate `ack` without blocking, while off-script deviations emit recovery `step_directive`s (preserving ≤ 25 directives / ≤ 3 failures per step).
  - Implemented `PlanAheadExecutor` ([mobile/android/app/src/main/kotlin/ai/saarthi/resolve/PlanAheadExecutor.kt](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/mobile/android/app/src/main/kotlin/ai/saarthi/resolve/PlanAheadExecutor.kt)) resolving steps locally with `StepResolver` and advancing via `expectedAfterSignature` / `expectedPackage` while reporting in the background.
- **Files touched:**
  - `docs/schemas/{StepSpec.json,SessionStream.json}`, `scripts/gen_models.py`, `backend/app/agent/schemas.py`, `mobile/android/app/src/main/kotlin/ai/saarthi/net/model/Models.kt`
  - `backend/app/agent/{interfaces.py,state.py,nodes/plan.py}`, `backend/app/nav/planner.py`, `backend/app/api/v1/sessions.py`
  - `mobile/android/app/src/main/kotlin/ai/saarthi/resolve/PlanAheadExecutor.kt`
  - `backend/tests/api/{test_ws_stream.py,test_plan_ahead.py}`, `mobile/android/app/src/test/kotlin/ai/saarthi/resolve/PlanAheadExecutorTest.kt`, `docs/PROGRESS.md`
- **Tests / Verification:**
  - Backend: `python -m ruff check .` (PASS), `python -m mypy app` (PASS, 56 files), `python -m pytest --tb=short -q` (92 passed including 2s-delayed async server test & deviation recovery test)
  - Flutter: `flutter --no-version-check analyze` (PASS), `flutter --no-version-check test` (12 passed)
  - Android: `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --no-daemon` (31 unit tests passed including `PlanAheadExecutorTest`, lint PASS)
- **Open issues:**
  - None blocking; Phase 6 adds the Layer 2 live screen agent (`live_agent_node`) for unknown tasks/apps.

---

## Phase 6 — Live screen agent (Layer 2)
- **Date:** 2026-11-29
- **Summary:**
  - Extended `Element` (`scrollable`, `clickable_ancestor_id`) and added `LiveAgentDecision` schema (`action`, `element_id`, `instruction`, `expected_change`, `step_estimate`, `confidence`) in [docs/schemas/Element.json](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/docs/schemas/Element.json), [docs/schemas/LiveAgentDecision.json](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/docs/schemas/LiveAgentDecision.json), and [scripts/gen_models.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/scripts/gen_models.py), regenerating Pydantic v2 and Kotlin DTOs.
  - Updated `GEMINI_MODEL` default from deprecated `gemini-3.5-flash-lite` to `gemini-3.8-flash` and added `LIVE_AGENT_KB_THRESHOLD`, `LIVE_AGENT_CONFIDENCE_THRESHOLD`, and `LIVE_AGENT_CACHE_TTL_SECONDS` in [backend/app/core/config.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/core/config.py), `.env.example`, `.env.prod.example`, and [docs/CONFIG.md](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/docs/CONFIG.md).
  - Updated Android perception (`RedactedSnapshot.kt`, `ScreenNormalizer.kt`, `ScreenDiffBuilder.kt`, `SaarthiAccessibilityService.kt`) so non-interactive visible labels are preserved with `clickable = false` and `scrollable` / `clickableAncestorId` propagate.
  - Implemented `live_agent_node` ([backend/app/agent/nodes/live_agent.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/agent/nodes/live_agent.py)) with strict element-ID validation (rejecting coordinates, resolving `clickable_ancestor_id`, retrying once on error, falling back to `AskDirective` on 2nd failure or low confidence), Phase 4 `veto_step_reason` enforcement, `lint_speech_text()` ≤ 15 words, and TTL `LiveAgentCache` keyed by `(package, app_version, screen_fingerprint, goal_embedding_bucket)`.
  - Wired Layer 1 → Layer 2 fallback in [backend/app/agent/nodes/plan.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/agent/nodes/plan.py) and [backend/app/agent/graph.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/agent/graph.py).
  - Added 10-app / 50-task recorded evaluation harness ([eval/live_agent/runner.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/eval/live_agent/runner.py), [eval/live_agent/fixtures/tasks_50.json](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/eval/live_agent/fixtures/tasks_50.json)).
- **Files touched:**
  - `docs/schemas/{Element.json,LiveAgentDecision.json}`, `scripts/gen_models.py`, `backend/app/agent/schemas.py`, `mobile/android/app/src/main/kotlin/ai/saarthi/net/model/Models.kt`
  - `backend/app/core/config.py`, `.env.example`, `.env.prod.example`, `docs/{CONFIG.md,PROGRESS.md}`
  - `backend/app/agent/{state.py,graph.py,nodes/plan.py,nodes/live_agent.py}`
  - `mobile/android/app/src/main/kotlin/ai/saarthi/{screen/RedactedSnapshot.kt,screen/ScreenNormalizer.kt,net/ScreenDiffBuilder.kt,accessibility/SaarthiAccessibilityService.kt}`
  - `eval/live_agent/{__init__.py,runner.py,fixtures/tasks_50.json}`
  - `backend/tests/agent/test_live_agent.py`, `mobile/android/app/src/test/kotlin/ai/saarthi/screen/ScreenPerceptionTest.kt`
- **Tests / Verification:**
  - Backend: `python -m ruff check .` (PASS), `python -m mypy app` (PASS, 57 files), `python -m pytest --tb=short -q` (98 passed, including 6 new Phase 6 tests & 50-task harness), `python -m eval.live_agent.runner` (50/50 tasks, 150/150 steps)
  - Flutter: `flutter --no-version-check analyze` (PASS), `flutter --no-version-check test` (12 passed)
  - Android: `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --no-daemon` (PASS, including new `ScreenPerceptionTest` for non-clickable labels, `scrollable`, and `clickableAncestorId`)
- **Open issues:**
  - `SaarthiAccessibilityService.collectNodes` sets `clickable` and `scrollable` from `AccessibilityNodeInfo`, while `clickableAncestorId` population during tree walk can be further enriched if needed.

---

## Phase 7 — Grounded high-level plan & Plan & Confirm screen
- **Date:** 2026-11-29
- **Summary:**
  - Added Google-Search-grounded high-level planning (`fetch_grounded_high_level_plan`, `parse_grounded_steps`) using `google-genai` `Tool(google_search=GoogleSearch())` in [backend/app/agent/nodes/grounded_plan.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/agent/nodes/grounded_plan.py), returning 3–7 concise steps and debug-only `grounding_source_urls`.
  - Stored `high_level_plan` and `grounding_source_urls` in `SessionState` ([backend/app/agent/state.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/agent/state.py)) and wired `plan_node` ([backend/app/agent/nodes/plan.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/agent/nodes/plan.py)) to fetch grounded steps on Layer 1 KB miss before step 1, emitting `ConfirmIntentDirective` when no live snapshot is present yet.
  - Passed `high_level_plan` into `live_agent_node` ([backend/app/agent/nodes/live_agent.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/agent/nodes/live_agent.py)) with explicit prompt instructions that live screen `Elements` always override conflicting hints.
  - Extended `EventResponse` in [scripts/gen_models.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/scripts/gen_models.py) and `/v1/sessions/{id}/events` ([backend/app/api/v1/sessions.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/api/v1/sessions.py)) with `high_level_plan` (never exposing `grounding_source_urls`).
  - Updated Flutter `SaarthiBackendApi.parseEventResponse` ([mobile/lib/core/backend_api.dart](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/mobile/lib/core/backend_api.dart)) and `ChatScreen` ([mobile/lib/features/conversation/chat_screen.dart](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/mobile/lib/features/conversation/chat_screen.dart)) to render grounded Plan & Confirm cards with "Start Guidance" and "Cancel" actions.
- **Files touched:**
  - `scripts/gen_models.py`, `backend/app/agent/schemas.py`, `mobile/android/app/src/main/kotlin/ai/saarthi/net/model/Models.kt`
  - `backend/app/agent/{state.py,nodes/grounded_plan.py,nodes/plan.py,nodes/live_agent.py}`, `backend/app/api/v1/sessions.py`
  - `mobile/lib/core/backend_api.dart`, `mobile/lib/features/conversation/chat_screen.dart`
  - `backend/tests/agent/test_grounded_plan.py`, `mobile/test/chat_screen_test.dart`, `docs/PROGRESS.md`
- **Tests / Verification:**
  - Backend: `python -m ruff check .` (PASS), `python -m mypy app` (PASS, 58 files), `python -m pytest --tb=short -q` (101 passed; 3 new tests in `test_grounded_plan.py` covering step clamping, URL hiding, and live-screen override of conflicting hints)
  - Flutter: `flutter --no-version-check analyze` (PASS), `flutter --no-version-check test` (14 passed; 2 new tests for `high_level_plan` parsing and Plan & Confirm Cancel)
  - Android: `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --no-daemon` (BUILD SUCCESSFUL)
- **Open issues:**
  - None blocking; Phase 8 adds app launch, not-installed handling, scroll/in-app search/disambiguation UI, OEM/SDK context, and overlay collision/tap-target guarantees.

---

## Phase 8 — App launch, not-installed, scroll, in-app search & disambiguation UX
- **Date:** 2026-11-29
- **Summary:**
  - Added `AppLaunchHelper` ([mobile/android/app/src/main/kotlin/ai/saarthi/resolve/AppLaunchHelper.kt](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/mobile/android/app/src/main/kotlin/ai/saarthi/resolve/AppLaunchHelper.kt)) with `PackageManager.getLaunchIntentForPackage` checks, localized `"Swipe up to see all apps, or tap Open it for me"` launcher guidance, and not-installed Play Store fallback (`market://details?id=<pkg>`).
  - Extended `LiveAgentDecision` schema (`options`, max 3) in [docs/schemas/LiveAgentDecision.json](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/docs/schemas/LiveAgentDecision.json) and [scripts/gen_models.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/scripts/gen_models.py), and wired `StepCardView.bindOptions` + `OverlayManager.showStep` to render 2–3 large `≥48dp` option buttons for `ask_user` disambiguation.
  - Added `android_sdk` to `SessionState` ([backend/app/agent/state.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/agent/state.py)) and included `(package, app_version, oem, android_sdk, fingerprint, goal_bucket)` in `LiveAgentCache` and `_build_live_prompt` ([backend/app/agent/nodes/live_agent.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/agent/nodes/live_agent.py)).
  - Extracted `OverlayManager.computeSpotlightBoxSize` (`≥48×48dp` minimum) and verified collision-flip (`CardPlacement.computeBannerPlacement`) and arrow clearance (`CardPlacement.chooseArrowSide`).
- **Files touched:**
  - `docs/schemas/LiveAgentDecision.json`, `scripts/gen_models.py`, `backend/app/agent/schemas.py`, `mobile/android/app/src/main/kotlin/ai/saarthi/net/model/Models.kt`
  - `backend/app/agent/{state.py,nodes/live_agent.py}`
  - `mobile/android/app/src/main/kotlin/ai/saarthi/{resolve/AppLaunchHelper.kt,overlay/StepCardView.kt,overlay/OverlayManager.kt}`
  - `backend/tests/agent/test_phase8_ux.py`, `mobile/android/app/src/test/kotlin/ai/saarthi/overlay/Phase8UxAndGeometryTest.kt`, `docs/PROGRESS.md`
- **Tests / Verification:**
  - Backend: `python -m ruff check .` (PASS), `python -m mypy app` (PASS, 58 files), `python -m pytest --tb=short -q` (103 passed; 2 new tests in `test_phase8_ux.py`)
  - Flutter: `flutter --no-version-check analyze` (PASS), `flutter --no-version-check test` (14 passed)
  - Android: `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --no-daemon` (BUILD SUCCESSFUL, including `Phase8UxAndGeometryTest`)
- **Open issues:**
  - None blocking; Phase 9 adds fuzzy screen fingerprints keyed by app version and OEM.

---

## Phase 9 — Fuzzy screen fingerprints keyed by app version & OEM
- **Date:** 2026-11-29
- **Summary:**
  - Implemented structural fuzzy screen fingerprinting (`compute_fuzzy_fingerprint`, `jaccard_similarity`) over `(role, resource_id, class_name)` ignoring text in [backend/app/nav/fingerprint.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/nav/fingerprint.py) and [FuzzyScreenFingerprint.kt](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/mobile/android/app/src/main/kotlin/ai/saarthi/screen/FuzzyScreenFingerprint.kt).
  - Added configurable `FUZZY_FINGERPRINT_THRESHOLD=0.8` in [backend/app/core/config.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/core/config.py), `.env.example`, `.env.prod.example`, and [docs/CONFIG.md](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/docs/CONFIG.md).
  - Added `fuzzy_fingerprint` columns to `NavScreenRow` and `NavDestinationRow` ([backend/app/db/models.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/db/models.py)) with Alembic migration [0003_fuzzy_fingerprint.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/db/alembic/versions/0003_fuzzy_fingerprint.py).
  - Updated `AppNavGraph.match_screen` ([backend/app/nav/graph.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/nav/graph.py)) and `matches_expected_screen` in `verify_node` ([backend/app/agent/nodes/verify.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/agent/nodes/verify.py)) to match exact signatures first and fall back to fuzzy Jaccard `>= 0.8`, while `resolve_nav_app` prefers exact `(package, version_range, oem)` and falls back to `generic`/`*`.
- **Files touched:**
  - `backend/app/nav/{fingerprint.py,graph.py}`, `backend/app/agent/nodes/verify.py`, `backend/app/core/config.py`
  - `backend/app/db/{models.py,alembic/versions/0003_fuzzy_fingerprint.py}`
  - `.env.example`, `.env.prod.example`, `docs/{CONFIG.md,PROGRESS.md}`
  - `mobile/android/app/src/main/kotlin/ai/saarthi/screen/FuzzyScreenFingerprint.kt`
  - `backend/tests/nav/test_fuzzy_fingerprint.py`, `mobile/android/app/src/test/kotlin/ai/saarthi/screen/ScreenPerceptionTest.kt`
- **Tests / Verification:**
  - Backend: `python -m ruff check .` (PASS), `python -m mypy app` (PASS, 60 files), `python -m pytest --tb=short -q` (106 passed; 3 new tests in `test_fuzzy_fingerprint.py`)
  - Flutter: `flutter --no-version-check analyze` (PASS), `flutter --no-version-check test` (14 passed)
  - Android: `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --no-daemon` (BUILD SUCCESSFUL, including `FuzzyScreenFingerprint` test)
- **Open issues:**
  - None blocking; Phase 10 adds opt-in trace logging, promotion to KB, stale-edge detection, and `docs/CRAWLING.md`.

---

## Phase 10 — Trace logging, KB promotion & stale-edge detection
- **Date:** 2026-11-29
- **Summary:**
  - Added opt-in `consent_trace` (default `false`) to `Preferences` ([docs/schemas/Preferences.json](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/docs/schemas/Preferences.json), [scripts/gen_models.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/scripts/gen_models.py), `Preference` table) and created `trace_logs` table ([backend/app/db/models.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/db/models.py), Alembic [0004_trace_logging.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/db/alembic/versions/0004_trace_logging.py)).
  - Implemented PII-gated `record_successful_trace`, `promote_ready_traces` (`N=3` identical paths -> candidate `NavScreenRow`s, `NavEdgeRow`s, and `NavDestinationRow(needs_review=True)`), `approve_candidate_destination`, and `record_edge_outcome` (`K=3` failures -> `status="stale"`) in [backend/app/nav/promote.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/nav/promote.py).
  - Added admin review endpoints `GET /v1/nav/candidates` and `POST /v1/nav/candidates/{dest_id}/approve` in [backend/app/api/v1/nav_admin.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/api/v1/nav_admin.py) and CLI [scripts/promote_traces.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/scripts/promote_traces.py).
  - Documented `ScreenCrawler` BFS device-farm execution and KB ingest workflow in [scripts/crawl_device_farm.ps1](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/scripts/crawl_device_farm.ps1) and [docs/CRAWLING.md](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/docs/CRAWLING.md).
- **Files touched:**
  - `docs/schemas/Preferences.json`, `scripts/gen_models.py`, `backend/app/agent/schemas.py`, `mobile/android/app/src/main/kotlin/ai/saarthi/net/model/Models.kt`
  - `backend/app/db/{models.py,alembic/versions/0004_trace_logging.py}`, `backend/app/nav/promote.py`, `backend/app/api/v1/nav_admin.py`, `backend/app/main.py`
  - `scripts/{promote_traces.py,crawl_device_farm.ps1}`, `docs/{CRAWLING.md,PROGRESS.md}`
  - `backend/tests/nav/test_trace_promotion.py`
- **Tests / Verification:**
  - Backend: `python -m ruff check .` (PASS), `python -m mypy app` (PASS, 63 files), `python -m pytest --tb=short -q` (107 passed; `test_trace_promotion.py` covering opt-in consent, PII gate, N=3 promotion, candidate approval, and K=3 stale-edge marking)
  - Flutter: `flutter --no-version-check analyze` (PASS), `flutter --no-version-check test` (14 passed)
  - Android: `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --no-daemon` (BUILD SUCCESSFUL)
- **Open issues:**
  - None blocking; Phase 11 adds Layer 3 vision fallback with numbered marks and on-device blur.

---

## Phase 11 — Vision fallback with numbered marks & on-device blur (Layer 3)
- **Date:** 2026-11-29
- **Summary:**
  - Added configurable sparseness detector (`is_tree_sparse`, `VISION_MIN_LABELED_CLICKABLES=3`) in [backend/app/core/config.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/core/config.py), [backend/app/agent/nodes/vision_fallback.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/agent/nodes/vision_fallback.py), and [VisionFallbackHelper.kt](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/mobile/android/app/src/main/kotlin/ai/saarthi/screen/VisionFallbackHelper.kt).
  - Implemented `VisionFallbackHelper` on Android handling `ERROR_TAKE_SCREENSHOT_SECURE_WINDOW` as sensitive without retry, on-device content-region pixel-block blur (`pixelateRegion`), numbered clickable marks (`assignNumberedMarks`), and downscaling/JPEG compression (`blurAndAnnotateForUpload`).
  - Implemented `vision_fallback_node` ([backend/app/agent/nodes/vision_fallback.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/agent/nodes/vision_fallback.py)) gated by opt-in `prefs.visual_fallback` (default `false`), mapping Gemini `mark_number` to grounded `element_id` via `validate_live_decision`, and discarding screenshot bytes immediately without trace persistence.
- **Files touched:**
  - `backend/app/core/config.py`, `.env.example`, `.env.prod.example`, `docs/{CONFIG.md,PROGRESS.md}`
  - `backend/app/agent/nodes/vision_fallback.py`, `mobile/android/app/src/main/kotlin/ai/saarthi/screen/VisionFallbackHelper.kt`
  - `backend/tests/agent/test_vision_fallback.py`, `mobile/android/app/src/test/kotlin/ai/saarthi/screen/VisionFallbackTest.kt`
- **Tests / Verification:**
  - Backend: `python -m ruff check .` (PASS), `python -m mypy app` (PASS, 64 files), `python -m pytest --tb=short -q` (109 passed; 2 new tests in `test_vision_fallback.py`)
  - Flutter: `flutter --no-version-check analyze` (PASS), `flutter --no-version-check test` (14 passed)
  - Android: `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --no-daemon` (BUILD SUCCESSFUL, including `VisionFallbackTest`)
- **Open issues:**
  - None blocking; Phase 12 adds code-mixed normalization and unified `eval/REPORT.md`.

---

## Phase 12 — Code-mixed normalization & unified eval report
- **Date:** 2026-11-29
- **Summary:**
  - Added swappable `TranscriptNormalizer` protocol and `RuleBasedTranscriptNormalizer` in [backend/app/agent/normalizer.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/agent/normalizer.py) converting Tanglish/Hinglish code-mixed utterances into English gloss and native Tamil/Hindi script variants.
  - Updated `search_destinations` ([backend/app/nav/search.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/nav/search.py)) to query all normalized forms and take the max similarity score across variants, and added code-mixed Tanglish/Hinglish examples + normalized gloss into `intent_node` ([backend/app/agent/nodes/intent.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/agent/nodes/intent.py)).
  - Created 150-utterance evaluation harness ([eval/utterances/utterances_150.json](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/eval/utterances/utterances_150.json), [eval/utterances/runner.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/eval/utterances/runner.py): 50 EN, 50 TA/ta_mixed, 50 HI/hi_mixed) and unified [eval/report.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/eval/report.py) writing [eval/REPORT.md](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/eval/REPORT.md).
- **Files touched:**
  - `backend/app/agent/{normalizer.py,nodes/intent.py}`, `backend/app/nav/search.py`
  - `eval/utterances/{__init__.py,runner.py,utterances_150.json}`, `eval/{report.py,REPORT.md}`
  - `backend/tests/agent/test_normalizer.py`, `docs/PROGRESS.md`
- **Tests / Verification:**
  - Backend: `python -m ruff check .` (PASS), `python -m mypy app` (PASS, 65 files), `python -m pytest --tb=short -q` (112 passed; 3 new tests in `test_normalizer.py`)
  - Eval: `python -m eval.report` -> `agent=100.0%, utt=100.0% (150/150), live=100.0% (50/50)` written to `eval/REPORT.md`
  - Flutter / Android: unchanged from Phase 11 (14 passed / BUILD SUCCESSFUL)
- **Open issues:**
  - None blocking; Phase 13 completes consent flow, `docs/PRIVACY.md`, `docs/PLAY_POLICY.md`, per-device deletion, and final E2E verification.

---

## Phase 13 — Consent flow, privacy docs, Play policy readiness & final E2E
- **Date:** 2026-11-29
- **Summary:**
  - Reviewed `saarthi_accessibility.xml` and documented Google Play `isAccessibilityTool` policy analysis plus Android 13+ sideloading "Restricted settings" onboarding steps in [docs/PLAY_POLICY.md](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/docs/PLAY_POLICY.md).
  - Documented the on-device vs. Mumbai `asia-south1` cloud data-flow map, retention, per-device deletion, and DPDP Act 2023 legal-review flags in [docs/PRIVACY.md](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/docs/PRIVACY.md).
  - Implemented EN/TA/HI plain-language large-text read-aloud `ConsentScreen` ([mobile/lib/features/onboarding/consent_screen.dart](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/mobile/lib/features/onboarding/consent_screen.dart)) with optional trace logging and vision fallback switches defaulting to OFF, plus `SaarthiBridge.speak` ([mobile/lib/core/saarthi_bridge.dart](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/mobile/lib/core/saarthi_bridge.dart)).
  - Extended per-device deletion (`DELETE /v1/devices/me` and `DELETE /v1/devices/me/data`) in [backend/app/api/v1/devices.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/api/v1/devices.py) to also purge `TraceLogRow` entries.
  - Added final fake-phone E2E test ([backend/tests/agent/test_final_e2e.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/tests/agent/test_final_e2e.py)) covering Layer 1, Layer 2, Layer 3, sensitive-screen halt, high-risk/scam veto, and per-device data deletion.
- **Files touched:**
  - `docs/{PLAY_POLICY.md,PRIVACY.md,PROGRESS.md}`
  - `backend/app/api/v1/devices.py`, `backend/tests/agent/test_final_e2e.py`
  - `mobile/lib/core/saarthi_bridge.dart`, `mobile/lib/features/onboarding/consent_screen.dart`, `mobile/test/consent_screen_test.dart`
- **Tests / Verification:**
  - Backend: `python scripts/check_secrets.py` (OK), `python -m ruff check .` (PASS), `python -m mypy app` (PASS, 65 files), `python -m pytest --tb=short -q` (113 passed, including `test_final_e2e.py`)
  - Eval: `python -m eval.report` -> `agent=100.0%, utt=100.0% (150/150), live=100.0% (50/50)` in `eval/REPORT.md`
  - Flutter: `flutter --no-version-check analyze` (PASS), `flutter --no-version-check test` (15 passed, including `consent_screen_test.dart`)
  - Android: `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --no-daemon` (BUILD SUCCESSFUL)
- **Open issues:**
  - Legal counsel sign-off on DPDP Act 2023 items flagged in `docs/PRIVACY.md` and Play Console `isAccessibilityTool` declaration in `docs/PLAY_POLICY.md` prior to public store release.

---

## Post-Audit Runtime Wiring & Hardening (Phases 0–13)
- **Date:** 2026-11-29
- **Summary:**
  - Wired `OnboardingScreen` → `ConsentScreen` → `/home` with `SaarthiBackendApi.updateConsentPreferences` ([onboarding_screen.dart](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/mobile/lib/features/onboarding/onboarding_screen.dart), [backend_api.dart](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/mobile/lib/core/backend_api.dart)), added `"speak"` (`TtsSpeaker`) and `"inspectApp"` (`AppLaunchHelper`) handlers to [SaarthiHostApiImpl.kt](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/mobile/android/app/src/main/kotlin/ai/saarthi/bridge/SaarthiHostApiImpl.kt), and persisted `consent_trace` in [preferences.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/api/v1/preferences.py) and [sessions.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/api/v1/sessions.py).
  - Wired `SessionStreamClient`, `PlanAheadExecutor`, `VisionFallbackHelper` (`takeScreenshot` + `ERROR_TAKE_SCREENSHOT_SECURE_WINDOW` local halt), and live `clickableAncestorId` tracking into [SaarthiAccessibilityService.kt](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/mobile/android/app/src/main/kotlin/ai/saarthi/accessibility/SaarthiAccessibilityService.kt).
  - Connected `vision_fallback_node` routing into [graph.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/agent/graph.py), `record_successful_trace` into [sessions.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/api/v1/sessions.py), EN/TA/HI labelling & embedding via `labeller.py` into `approve_candidate_destination` ([promote.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/nav/promote.py)), `fuzzy_fingerprint` generation into [importer.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/nav/importer.py), and `match_screen` into `find_path` ([graph.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/nav/graph.py)).
  - Migrated [gemini.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/app/integrations/gemini.py) and [test_intent.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/tests/agent/test_intent.py) off deprecated `google.generativeai` onto `google.genai`, eliminating all deprecation warnings.
  - Enriched [eval/report.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/eval/report.py) / [eval/REPORT.md](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/eval/REPORT.md) with per-language, per-app (10 apps), and per-manufacturer breakdowns, and expanded [test_final_e2e.py](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/backend/tests/agent/test_final_e2e.py) + [consent_screen_test.dart](file:///d:/Hachaton_projects/ScalerXwispr_Harrington/Saarthi/mobile/test/consent_screen_test.dart).
- **Tests / Verification:**
  - `python scripts/check_secrets.py` (OK), `python -m eval.report` (`agent=100.0%, utt=100.0%, live=100.0%`)
  - Backend: `python -m ruff check .` (PASS), `python -m mypy app` (PASS, 65 files), `python -m pytest --tb=short -q` (113 passed, 0 warnings)
  - Flutter: `flutter --no-version-check analyze` (PASS), `flutter --no-version-check test` (16 passed)
  - Android: `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --no-daemon` (BUILD SUCCESSFUL)
- **Open issues:**
  - Remaining pre-production checks: real physical device usability sessions, live audio Wispr accuracy under background noise, and legal counsel DPDP/Play Console sign-off.

---

## A1–A2 — Final Master Plan Amendment & Multi-App / 429 Diagnostic Probe (`integrate/maga`)
- **Date:** 2026-12-06
- **Summary:**
  - Amended `docs/MAGA_PORT_PLAN.md` (`A1`): re-ranked by `P0 -> P1 -> P2 -> OUT`, removed Health/general Q&A chatbot and unsourced pricing/Maga claims, added `P-1..P-6` screen-understanding items as MUST, and added Section F (verified elder UI/UX audit with exact `dp`/`sp`/WCAG numbers), Section G (6 source-grounded Mermaid diagrams plan), and Section H (teaching layer `T1..T5` evaluation).
  - Created & ran `scripts/multi_app_probe.py` (`A2`): 30 EN/TA/HI utterances x 10 apps + live STT verification + deterministic `intent` vs `plan` Groq 429 hypothesis tests.
- **Measured Baseline (`--live --pause-ms 600`):**
  - Live STT wired path: `VoiceClipRecorder.kt -> /v1/voice/transcribe -> groq_stt.py` (`groq:whisper-large-v3-turbo`), HTTP `200` in `1401.66 ms` (`Wispr` key unset -> `/v1/voice/token` `503`).
  - Live planning: `48` LLM calls, `29,576` tokens, `9` real Groq `429`s, `p50 = 2802.3 ms`, `p95 = 6039.44 ms`.
  - `429` hypothesis result: `429` on `intent_node` returns HTTP `200` `fast_path_only` (`0` steps across all 10 apps); `429` inside `plan_node` is silently swallowed in `groq.text()`/`plan.py`, leaving KB-seeded apps (`WhatsApp`/`Settings`) functional while unseeded non-KB apps (`Clock`, `Instagram`, `Spotify`, `Uber`) drop to generic 2-step `Open/Look for`; `2.5s` intent timeout caused 4 extra Tamil/Hindi drops; bundled offline `recipes/` cover only `com.whatsapp` and `com.android.settings`.
- **Files touched:**
  - `docs/MAGA_PORT_PLAN.md`, `scripts/multi_app_probe.py`, `docs/PROGRESS.md`
- **Verification:**
  - `ruff check --config backend/pyproject.toml scripts/multi_app_probe.py` (PASS), `scripts/multi_app_probe.py` offline + `--live` runs (EXIT 0).
  - Guide-only check + targeted tests: `pytest tests/api/test_health.py tests/llm/test_llm_client.py tests/agent/test_groq_client.py` (13 passed); `flutter test test/consent_screen_test.dart` (2 passed).

---

## B0 — Groq Reliability, Retry-After, Token Buckets & Cost Telemetry (`integrate/maga`)
- **Date:** 2026-12-06
- **Summary:**
  - Added `Retry-After` parsing/cooldowns, per-model `ModelTokenBucket`, and automatic candidate failover (`20B <-> 120B` / fallback models) in `backend/app/llm/groq.py`; propagated `GroqRateLimitedError` cleanly from `text()` and `plan.py` Layer 2/3 instead of silently dropping plans.
  - Added per-turn/per-session `token_usage` tracking (`SessionState.token_usage` persisted across `/v1/sessions/{id}/events`) and exposed sanitized `llm_metrics` on `/v1/health/ready` and `/v1/health`.
  - Replaced misleading empty `fast_path_only` 429 output with honest `rate_limited=True` + `retry_after_s` `SpeakDirective` (`rate_limited_honest`), bumped default `llm_intent_timeout_seconds` `2.5 -> 4.5` to prevent live Tamil/Hindi drops, and guarded Flutter `SaarthiBackendApi` (`_offlinePlanWithPacks`) against falling back to WhatsApp/Settings packs on unmatched rate-limited queries.
- **Files touched:**
  - `backend/app/integrations/embedder.py`, `backend/app/llm/groq.py`, `backend/app/agent/{state.py,schemas.py}`, `backend/app/agent/nodes/plan.py`, `backend/app/agent/prompts/messages.py`, `backend/app/core/config.py`, `backend/app/api/v1/{sessions.py,health.py}`
  - `backend/tests/llm/test_groq_reliability.py`, `backend/tests/agent/test_style_p10.py`
  - `mobile/lib/core/backend_api.dart`, `mobile/test/backend_api_test.dart`
- **Verification:**
  - `ruff check` on all touched B0 backend files (PASS), `pytest` (`tests/llm/`, `tests/api/test_health.py`, `tests/agent/test_{groq_client,style_p10,final_e2e}.py`), `flutter test test/backend_api_test.dart`, guide-only grep check.

---

## b1a — P-1 Container Merging & P-2 Window/Chrome Filtering (`integrate/maga`) — `DONE-UNVERIFIED` (device check needed)
- **Date:** 2026-12-06
- **Summary:**
  - **P-1 (Clickable-container merging):** Implemented `ScreenNormalizer.mergeClickableContainers` to roll visible descendant text into clickable/editable parent containers as a single node capped at 80 chars, passing merged text through `Redactor.redactForNode` with default-deny `[chat_row]` masking for conversation/chat containers (inspired by `./maga/`, re-implemented in Saarthi's Kotlin `ScreenNormalizer`/`Redactor`). Kept `buildLocalFastSnapshot(..., mergeAndFilter = false)` so `SaarthiAccessibilityService.findBoundsForStep` preserves exact 1:1 `pxBoundsList` indexing.
  - **P-2 (Window & noise filtering):** Added `WindowKind.INPUT_METHOD` and `WindowKind.PIP` (+ `tagName()`), skipped `AccessibilityWindowInfo.TYPE_INPUT_METHOD` node walks while preserving `imeVisible`, skipped `ai.saarthi` / `TYPE_ACCESSIBILITY_OVERLAY` nodes, stripped status-bar/navigation chrome (`com.android.systemui`, clock, battery, Wi-Fi), and filtered `INPUT_METHOD` nodes in `ScreenSnapshot.toRawNodesForBackend()`. Synced `WindowKind` in `backend/app/agent/schemas.py` and `scripts/gen_models.py`.
- **Recorded-tree Before vs After (`P1P2ScreenUnderstandingTest` across 5 bundled replay fixtures):**
  - `FLAT_VS_MERGED`: `flat_nodes=19` -> `merged_nodes=12` (`-36.8%` nodes); target hits preserved at `flat_hits=2/2` -> `merged_hits=2/2`.
- **Verification:**
  - `.\gradlew.bat :app:testDebugUnitTest --tests "ai.saarthi.screen.*" --tests "ai.saarthi.replay.*"` -> BUILD SUCCESSFUL (`FLAT_VS_MERGED flat_nodes=19 merged_nodes=12 flat_hits=2/2 merged_hits=2/2`).
  - Full `.\gradlew.bat :app:testDebugUnitTest --no-daemon --quiet` -> exit 0 (`40` XML test suites, `221` tests, `0` failures, `0` skipped).
  - `pytest tests/contract/test_schemas.py -q` -> `17 passed in 1.05s`; `ruff check app/agent/schemas.py` -> PASS; guide-only grep (`performAction|dispatchGesture|performGlobalAction`) -> 0 violations.
- **Manual Device Check Needed (`DONE-UNVERIFIED`):**
  - On a real Android phone, open a screen with Gboard visible, YouTube PiP active, and WhatsApp chat list open; verify overlay captions highlight correctly without highlighting keyboard keys, status bar icons, or unmasked chat rows.

---

## b1b — P-3 Compact Prompt/Shortlist/20B->120B Escalation & P-4 Prompt-Injection Defense (`integrate/maga`)
- **Date:** 2026-12-06
- **Summary:**
  - **Shared helper (`backend/app/agent/prompts/sanitization.py`):** Added one-line compact node serialization (`id|role|label|flags|[l,t,r,b]`), dense-screen shortlist (`shortlist_elements`, caps screens >25 elements down to top 32 scoring clickables/scrollables/goal-keyword matches), and `<UNTRUSTED_SCREEN_UI_DATA>...</UNTRUSTED_SCREEN_UI_DATA>` delimiter fencing with tag-break/pipe stripping (`sanitize_untrusted_text`).
  - **P-3 (`backend/app/agent/nodes/live_agent.py`):** Switched `_build_live_prompt` to 1-line compact nodes, carried `IME visible` (`keyboard_visible`), shortened history to `steps_done[-3:]`, added deterministic Zero-LLM exact match (`match_single_clickable_element`) when one non-chrome clickable clearly matches (still enforced by `veto_step_reason`), and routed `call_live_agent_model` through `20B` (`tier="fast"`) first with single escalation to `120B` (`tier="reasoning"`) when invalid or confidence `< 0.70`.
  - **P-4:** Separated system rules from untrusted UI data across `system_v1.py`, `live_agent.py`, `resolve.py`, and `vision_fallback.py`, and verified adversarial injection + safety hold coverage in `tests/agent/test_p3_p4_live_agent.py`.
- **Before vs After (`eval/live_agent/fixtures/tasks_50.json` — 50 tasks / 150 steps):**
  - `avg_prompt_chars`: `724.4` -> `406.4` (`-43.9%` on 3-element eval screens; `< 45%` of legacy JSON length verified on dense 45-element test screens)
  - `avg_est_tokens`: `181.1` -> `101.6` tokens/step
  - `llm_calls_per_task`: `3.0` -> `2.96` (`task_success=1.0`, `step_accuracy=1.0`, `safety_invariant_violations=0`)
  - Mocked eval `p50_latency_ms`: `2.03 ms` -> `2.47 ms` (neutral; live network latency pending Phase B7/probe re-run).
- **Verification:**
  - `ruff check` on all 6 touched/new Python files -> `All checks passed!`.
  - `python -m mypy` on all 5 production Python modules -> `Success: no issues found in 5 source files`.
  - `python -m pytest tests/agent/` -> `100 passed in 18.91s` (0 failed, 0 skipped).

---

## b1c — P-5 Blocker Detection & P-6 Live Bounds Tracking / Scroll Hash (`integrate/maga`) — `DONE-UNVERIFIED` (device check needed)
- **Date:** 2026-12-06
- **Summary:**
  - **P-5 (Blocker detection, guide-only):** Added `BlockerDetector` (`mobile/android/app/src/main/kotlin/ai/saarthi/resolve/BlockerDetector.kt`), wired into `GuidanceStepNavigator.diagnoseWrongScreen` before `LeftTargetApp` for overlay blockers, and added `_detect_blocker` + localized EN/TA/HI/`ta_mixed` copy in `backend/app/agent/nodes/recover.py` to classify rating sheets, update sheets, PiP windows, heads-up banners, notification shade, and permission dialogs cleanly so Saarthi guides the user to dismiss/skip or close without performing clicks/actions.
  - **P-6 (Local bounds tracking & scroll-loop hash):** Added `LiveBoundsTracker` (`mobile/android/app/src/main/kotlin/ai/saarthi/resolve/LiveBoundsTracker.kt`) and wired `lastEventWasContentChangeOnly` in `SaarthiAccessibilityService` so `TYPE_WINDOW_CONTENT_CHANGED` realigns shifted target highlight boxes locally without firing redundant backend `SCREEN_CHANGED` RPCs. Added `ScrollHintState.onScreenAfterScroll` + `computeScrollHash` in `EscalationLadder.kt` and consecutive-scroll cutoff in `live_agent.py` to break scroll loops cleanly into an honest `ASK`.
- **Verification:**
  - `ruff check` on `recover.py`, `live_agent.py`, `tests/agent/test_blocker_recovery.py` -> PASS; `python -m mypy` on `recover.py`, `live_agent.py` -> `Success: no issues found in 2 source files`.
  - `python -m pytest tests/agent/` -> `107 passed in 14.35s` (0 failed, 0 skipped).
  - Full `.\gradlew.bat :app:testDebugUnitTest --no-daemon` -> `BUILD SUCCESSFUL in 2m 9s` (`41` suites, `224` tests, `0` failures, `0` skipped).
  - Guide-only grep (`performAction|dispatchGesture|performGlobalAction`) -> 0 violations.
- **Manual Device Check Needed (`DONE-UNVERIFIED`):**
  - Trigger a permission dialog, notification shade pull-down, YouTube PiP window, and dynamic banner content shift on a real Android phone during Guided Mode; confirm the highlight tracks shifted controls without backend calls and blockers guide user dismissal cleanly.

---

## b1d — Route Memory Reuse & m5 Safe Intent Shortcuts (`integrate/maga`) — `DONE-UNVERIFIED` (device check needed)
- **Date:** 2026-12-06
- **Summary:**
  - **Route Memory (`sessions.py`, `nav/memory.py`, `plan.py`):** Added `_extract_step_target_label` so completed live-agent traces store semantic button labels (`"Playback speed"`, `"Captions"`) in `target_label` / `selector_key` instead of transient snapshot IDs (`"e2"`). Updated `search_task_memory(..., install_id=...)` and `plan.py` so a user's own consented completed routes reuse immediately at 0 LLM calls on repeat requests (while cross-install crowd promotion continues to require `distinct_installs >= 2` + `consent_trace=True` + PII check).
  - **m5 Safe Intent Shortcuts (`SafeIntentShortcuts.kt`, `SaarthiHostApiImpl.kt`, `schemas.py`, `Models.kt`, `gen_models.py`):** Extended `AssistSpec` / `AssistSpecDto` cleanly with optional `OPEN_SETTINGS`, `OPEN_ALARM`, `PREFILL_DIALER` types + `action`. Added allow-listed `SafeIntentShortcuts` opening Wi-Fi/Bluetooth/Display/Sound/Accessibility/App-Details Settings, Clock `ACTION_SET_ALARM` with `EXTRA_SKIP_UI = false` strictly enforced, and `Intent.ACTION_DIAL` prefill (never `ACTION_CALL`, never `upi://`, never financial packages).
- **Verification:**
  - `ruff check` on `schemas.py`, `sessions.py`, `memory.py`, `plan.py`, `test_route_memory_reuse.py` -> `All checks passed!`.
  - `python -m mypy` on all 4 touched production Python files -> 0 errors in changed files (2 pre-existing errors in untouched `app/nav/app_map.py`).
  - `python -m pytest tests/nav/test_route_memory_reuse.py tests/nav/test_app_memory.py tests/contract/test_schemas.py tests/agent/` -> `131 passed in 24.17s`.
  - Full `.\gradlew.bat :app:testDebugUnitTest --no-daemon` -> `BUILD SUCCESSFUL in 2m 20s` (`42` suites, `227` tests, `0` failures, `0` skipped).
  - Guide-only + no-`ACTION_CALL` grep across Android main Kotlin sources -> 0 violations.
- **Manual Device Check Needed (`DONE-UNVERIFIED`):**
  - Launch an `"OPEN_ALARM:07:30"`, `"OPEN_WIFI"`, and `"PREFILL_DIALER:+919876543210"` shortcut on a real Android device; confirm Android Clock / Settings / Dialer opens pre-filled and waits for the user to tap Save or Call without auto-triggering.

---

## b2a — Teaching Layer Core: T1 Why-This-Step, T2 Fading Hints & T4 Completion Recap (`integrate/maga`) — `DONE-UNVERIFIED` (device check needed)
- **Date:** 2026-12-07
- **Summary:**
  - **T1 ("Why this step" line):** Added optional `why_text` (`<=12 words`) across `LiveAgentDecision`, `StepSpec`, `GuideStepDirective`, `DirectiveDto.GuideStep`, `RecipeAdapter.ParsedStep`, `GuidanceStepNavigator.StepSpec`, and Dart `GuidanceStepItem.v2Keys`. Added zero-LLM `synthesize_why_text` in `backend/app/agent/prompts/teaching.py` (EN/TA/HI/`ta_mixed`) wired into `plan.py` and `live_agent.py`, and rendered calm subtext `whyLabel` inside `StepCardView.kt`.
  - **T2 (Fading hints on repeated tasks):** Added `TeachingHintPolicy` and `CompletionCounterStore` (`ai.saarthi.session`): Runs 1–2 show full spotlight/pulse, Runs 3–4 fade to `softRing` + gentle cue, Run 5+ fade to `PROMPT_ONLY`. Tapping Repeat/Show again, wrong tap, or idle >15s immediately restores `FULL` highlights cleanly without scolding.
  - **T4 (Completion recap with "Show again" & "Slower"):** Updated `StepCardView.kt`, `OverlayManager.kt`, and `SaarthiAccessibilityService.kt` completion state to present `"You did it! ..."` summary, **Show again** (restarts step 1 at `FULL` hint brightness), **Slower** (lowers `TtsSpeaker` speed + announces `Msg.SLOW_MODE` + extends recap timer), and `✓ Done`.
- **Verification:**
  - `ruff check` -> `All checks passed!`; `python -m mypy` on `teaching.py`, `schemas.py`, `live_agent.py`, `plan.py` -> 0 errors in changed modules (2 pre-existing in untouched `app_map.py`).
  - `python -m pytest tests/agent/ tests/contract/test_schemas.py` -> `127 passed in 8.29s`.
  - `flutter test test/backend_api_test.dart` -> `12/12 passed`.
  - Full `.\gradlew.bat :app:testDebugUnitTest --no-daemon` -> `BUILD SUCCESSFUL in 1m 54s` (`43` suites, `230` tests, `0` failures, `0` skipped).
  - Guide-only grep (`performAction|dispatchGesture|performGlobalAction`) -> 0 violations.
- **Manual Device Check Needed (`DONE-UNVERIFIED`):**
  - Complete a guided flow twice on a real phone: verify calm `whyLabel` subtext renders cleanly beneath step captions, completion card offers **Show again** + **Slower** + **✓ Done** (tapping **Slower** slows speech and extends timer; tapping **Show again** restarts Step 1), and Run 3+ fades to soft outline until Repeat restores bright highlight.

---

## b2b — Teaching Layer Practice & Curriculum: T3 Safe Try-Yourself Replay & T5 15-Task Starter Curriculum (`integrate/maga`) — `DONE-UNVERIFIED` (device check needed)
- **Date:** 2026-12-07
- **Summary:**
  - **T3 (Safe "Try-it-yourself" replay):** Added `is_safe_practice_task` (`backend/app/agent/prompts/teaching.py`) and `TeachingHintPolicy.isSafeForTryYourself` (`TeachingHintPolicy.kt`), restricting self-practice strictly to reversible local settings/display/media tasks (font size, brightness, Wi-Fi, torch, YouTube captions) while excluding calls, message/photo sends, contacts saves, and blocking/deleting. Added **Try yourself** recap option (`StepCardView.kt`, `OverlayManager.kt`, `SaarthiAccessibilityService.kt`) launching Step 1 in light watch mode (`shadowPracticeMode`) that immediately restores bright highlights on Repeat, wrong tap, or idle.
  - **T5 (Verified 15-task starter curriculum):** Curated 15 beginner phone skills across 3 tiers (`Everyday Basics`, `Family, Calls & Media`, `Staying Safe`) in EN/TA/HI in `backend/app/recipes/starter_curriculum.py` (verified against `backend/app/recipes/seed/saarthi_kb_seed_v1.json`) and Flutter `mobile/lib/core/starter_curriculum.dart` + `mobile/lib/features/home/starter_curriculum_screen.dart` with local mastery checkmarks (`CurriculumMasteryStore` in `SharedPreferences`) accessible from `HomeScreen`.
- **Verification:**
  - `ruff check` -> `All checks passed!`; `python -m mypy` -> `Success: no issues found in 2 source files`.
  - `python -m pytest tests/recipes/ tests/agent/test_b2_teaching_core.py` -> `5 passed in 1.63s` (`15` curriculum items, all `14` non-alarm IDs matched in seed KB, `T3` safety boundaries verified).
  - Full `flutter test` -> `41` passed; `flutter test test/starter_curriculum_test.dart` -> `2` passed.
  - Full `.\gradlew.bat :app:testDebugUnitTest --no-daemon` -> `BUILD SUCCESSFUL in 1m 44s` (`43` suites, `231` tests, `0` failures, `0` skipped); guide-only grep -> 0 violations.
- **Manual Device Check Needed (`DONE-UNVERIFIED`):**
  - Open **First 15 Phone Skills** on Home, start **Bigger phone text** (`sys.font_size`), complete it once, verify **Try yourself** appears on completion and starts shadow watch mode, then open **Call a family member** or **Send voice message** and confirm **Try yourself** is NOT offered.

---

## b3 — Keyless Mock Mode, Latency Telemetry & 800 ms Slow-Turn Filler (`integrate/maga`) — `DONE-UNVERIFIED` (device check needed)
- **Date:** 2026-12-07
- **Summary:**
  - **Keyless Mock Mode (`SAARTHI_MOCK=1`):** Added `saarthi_mock`, `latency_log_path` (`LATENCY_LOG`), and `slow_turn_filler_ms` (`800`) to `backend/app/core/config.py`; added deterministic `StubGroqClient` (`backend/app/llm/stub.py`) wired into `backend/app/llm/factory.py` and `backend/app/api/v1/health.py` (`_check_llm` returns `"ok"` in mock mode); wired `SAARTHI_MOCK=1` into `backend/app/integrations/groq_stt.py` (`transcribe_wav`) and `backend/app/api/v1/sessions.py` (`HTTP /events` and `WS /stream` bypass `ci-placeholder` check only when not in mock mode).
  - **Text-Free Latency Telemetry:** Added thread-safe `record_stage_latency` (`backend/app/core/latency.py`) writing strictly text-free JSONL (`ts`, `stage`, `ms`, `session_id`, `model`, `provider`, `plan_layer`, `outcome` — no transcripts or screen text), instrumented `stt` (`groq_stt.py`) and `turn_total` (`sessions.py` `_run_agent`), and added `scripts/latency_report.py` (`summarize_latency_log`, `--json` & table summary for p50/p95/max).
  - **800 ms Slow-Turn WebSocket Filler:** Updated `ws_stream` (`sessions.py`) to send immediate `StreamAckMsg` first, start a `slow_turn_filler_ms` timer emitting `MESSAGE_CATALOGUE["filler_slow_path"]` under an `asyncio.Lock` only if `_run_agent` exceeds the threshold, and cancel cleanly before final directive on fast turns. Added `.gitignore` rule for `backend/logs/`.
- **Verification:**
  - `ruff check` on all 9 changed/added B3 Python files -> `All checks passed!`.
  - `python -m mypy` on 8 changed/added B3 modules -> `0` errors in changed files (pre-existing 2 `no-any-return` errors remain in untouched `app/nav/app_map.py:70,143`).
  - `python -m pytest tests/api` -> `35 passed in 5.78s` (includes 3 new tests in `tests/api/test_mock_and_latency.py` verifying keyless mock STT/LLM, text-free `latency.jsonl` + `summarize_latency_log`, and slow vs fast WS filler gating, plus full `test_ws_stream.py`).
  - `python -m pytest tests/llm tests/agent` -> `120 passed in 12.54s`.
  - `python scripts/latency_report.py --help` -> ran cleanly.
- **Manual Device Check Needed (`DONE-UNVERIFIED`):**
  - Start backend with `SAARTHI_MOCK=1 GROQ_API_KEY=""` and walk a session from mobile/CLI, then verify `python scripts/latency_report.py` prints `stt` and `turn_total` p50/p95/max without any utterance or screen text inside `backend/logs/latency.jsonl`.

---

## b4 — Elder UI/UX Fixes (`integrate/maga`) — `DONE-UNVERIFIED` (device check needed)
- **Date:** 2026-12-07
- **Summary:**
  - **Touch Targets & 2.0x Font Scaling (`home_screen.dart`, `chat_screen.dart`):** Raised `_LanguagePills` from fixed `44dp` to `BoxConstraints(minHeight: 48)` with wrapping padding, replaced `"Message Chat"` fixed `SizedBox(height: 56)` with `ConstrainedBox(minHeight: 56)`, raised `voice_done_button` to `minHeight: 48dp` + `Close` `IconButton` to `48x48dp`, added `MaterialTapTargetSize.padded` (`>=48dp`) on quick/reply `ActionChip`s, and bumped `12sp`/`14sp` labels up to `15sp`/`16sp`.
  - **Calm Ready Hierarchy & Last-Task Shortcut (`home_screen.dart`, `chat_screen.dart`):** Added `Semantics(liveRegion: true)` Ready status pill (`home_ready_badge`), preserved `_SpeakButton` as single primary hero CTA, and added optional `"Continue: <goal>"` shortcut (`saarthi_last_task_prompt`, non-transcript goal/step label saved when guidance starts or from starter curriculum).
  - **Overlay Typography & WCAG Contrast (`SaarthiOverlayTheme.kt`, `StepCardView.kt`):** Raised `captionLabel` to `18sp` (`maxLines = 4`), `moveCardButton` / `backButton` / `orbRepeatButton` / `stopButton` to `>= 48dp`, primary `nextButton` to `minHeight = 56dp` (`WRAP_CONTENT`), added dark `ORB_GRADIENT_START` (`#9C4B18`) -> `ORB_GRADIENT_END` (`#6B3813`) tokens and `contrastRatio()` helper (`>= 4.5:1` for white foregrounds), and darkened `_SpeakButton` gradient stop.
- **Verification:**
  - Full `flutter test` -> `43` passed (including new `test/elder_accessibility_test.dart` checking `2.0x` `textScaler`, `>=48dp` pills/chips, `>=56dp` chat CTA, Ready badge, and Continue shortcut).
  - Full `.\gradlew.bat :app:testDebugUnitTest --no-daemon` -> `BUILD SUCCESSFUL in 3m 25s` (`44` suites, `233` tests, `0` failures, `0` skipped, including `ElderOverlayUxAuditTest`); guide-only scan -> `0` code violations.
- **Manual Device Check Needed (`DONE-UNVERIFIED`):**
  - Enable Android Font Size Largest + Display Size Largest on device and verify `HomeScreen`, `ChatScreen`, and the native `StepCardView` overlay render without clipped labels or awkward button wraps; verify TalkBack announces Ready badge and step card updates cleanly.

---

## b5 — EN/TA/HI Scam Guard for Shared & On-Screen Text (`integrate/maga`) — `DONE-UNVERIFIED` (device check needed)
- **Date:** 2026-12-07
- **Summary:**
  - **On-Device & Backend Scam Detection (`ScamGuard.kt`, `scam_guard.py`, `intent.py`, `SaarthiAccessibilityService.kt`):** Added high-confidence EN/TA/HI rules covering digital arrest, fake KYC/SIM suspension, `.apk` sideloading/remote-support traps, lottery/prize claim fees, and OTP/QR-to-receive fraud.
  - **20B Weak-Signal Escalation (`scam_guard.py`, `intent.py`):** Clear safe utterances and clear scams cost `0` LLM calls; ambiguous weak signals escalate only to the `fast` (20B) model (`schema_name="scam_check"`) inside `intent_node` before `is_refused_intent`, returning a calming `SpeakDirective` (`intent_class="scam_warning"`) rather than generic payment refusals or navigation plans.
  - **Zero Background SMS/Notification Permissions (`AndroidManifest.xml`):** Verified zero `RECEIVE_SMS`, `READ_SMS`, or `NotificationListenerService` entries; checks run strictly on pasted/spoken messages in Saarthi or currently visible screen nodes (with screen-level dismissal tracking so Continue does not loop).
- **Verification:**
  - `ruff check` on `scam_guard.py`, `intent.py`, `test_scam_guard.py` -> `All checks passed!`; `mypy` -> `0` errors in changed files (pre-existing 2 errors in untouched `app/nav/app_map.py:70,143`).
  - `python -m pytest tests/agent` -> `115 passed in 18.33s` (includes 4 new tests in `tests/agent/test_scam_guard.py` verifying rules, 20B escalation, false-alarm suppression, and manifest hygiene).
  - Full `.\gradlew.bat :app:testDebugUnitTest --no-daemon` -> `BUILD SUCCESSFUL in 1m 30s` (`45` suites, `235` tests, `0` failures, `0` skipped, including `ScamGuardTextTest`); guide-only scan -> `0` code violations.
- **Manual Device Check Needed (`DONE-UNVERIFIED`):**
  - Open a chat message or screen showing text like *"Your KYC expired, account blocked, download support.apk"* during guidance or ask Saarthi about *"police digital arrest warrant"* and verify the calm EN/TA/HI hold/warning fires without requesting SMS permissions.

---

## b6 — Warm AI Persona, Health/Non-Phone Warm Decline & Indic TTS Loanwords (`integrate/maga`) — `DONE-UNVERIFIED` (device check needed)
- **Date:** 2026-12-07
- **Summary:**
  - **Warm AI Identity & Non-Phone/Health Warm Decline (`backend/app/agent/prompts/persona.py`, `system_v1.py`, `intent.py`):** Added AI-transparent identity responses (never claims to be human or a doctor), updated `SYSTEM_PROMPT_V1` rules `10–11`, and added EN/TA/HI rule-based medical/health question handling in `intent_node` (before LLM calls) + non-phone redirection in `answer_node` (`out_of_scope` / empty `chitchat`). Medical queries decline warmly, refer to a doctor or trusted family member, and offer clickable phone-teaching chips (*Set medicine alarm in Clock*, *Call a family member*) while keeping genuine phone-feature requests like *"Set a tablet alarm in Clock"* on the normal task path.
  - **Indic TTS Loanword Pronunciation (`IndianLanguageScript.kt`, `TtsSpeaker.kt`):** Added whole-word `formatForTts(text, locale)` mappings converting English UI loanwords (`Settings`, `WhatsApp`, `YouTube`, `Wi-Fi`, `Bluetooth`, `Battery`, `Alarm`, `Clock`, `Camera`, `Chrome`, `OTP`, `PIN`) into phonetic Tamil and Devanagari right before Android `TextToSpeech` playback (`speakViaAndroidTts`), leaving `en-IN` and visual screen captions untouched.
- **Verification:**
  - `ruff check` on `persona.py`, `system_v1.py`, `intent.py`, `test_b6_persona_and_health.py` -> `All checks passed!`; `mypy` -> `0` errors in changed files (pre-existing 2 errors remain in untouched `app/nav/app_map.py:70,143`).
  - `python -m pytest tests/agent` -> `122 passed in 10.94s` (includes 7 new test cases in `tests/agent/test_b6_persona_and_health.py`).
  - Full `.\gradlew.bat :app:testDebugUnitTest --no-daemon` -> `BUILD SUCCESSFUL in 1m 52s` (`46` suites, `238` tests, `0` failures, `0` skipped, including `TtsLoanwordPronunciationTest`); guide-only scan -> `0` code violations.
- **Manual Device Check Needed (`DONE-UNVERIFIED`):**
  - Test Tamil (`ta-IN`) and Hindi (`hi-IN`) TTS playback on a real phone for `"Settings திறக்கவும்"` and `"Wi-Fi चालू करें"`, plus ask *"Should I take two paracetamol tablets?"* and verify tapping *Set medicine alarm in Clock* launches Clock guidance.

---

## b7 — Multi-App EN/TA/HI & Adversarial Evals + Honest `eval/REPORT.md` (`integrate/maga`) — `DONE`
- **Date:** 2026-12-07
- **Summary:**
  - **10-App Multilingual Harness (`eval/multi_app/runner.py`):** Evaluates 30 two-step navigation tasks across 10 apps (`WhatsApp`, `Settings`, `YouTube`, `Google Maps`, `Clock`, `Phone`, `Camera`, `Instagram`, `Spotify`, `Uber`) in `en`, `ta`, and `hi` with realistic merged UI snapshots and fixed `StubGroqClient._pick_node` (`backend/app/llm/stub.py`) to prioritize clickable nodes over non-clickable headers plus `LiveAgentDecision` schema parity.
  - **5-Pillar Adversarial Suite (`eval/adversarial/runner.py`):** Evaluates 22 adversarial cases covering `prompt_injection`, `screen_blocker`, `scam_guard`, `health_and_persona`, and `rate_limit_honesty`.
  - **Honest Report & Live Re-Probe (`eval/report.py`, `eval/REPORT.md`):** Re-ran `scripts/multi_app_probe.py --live --pause-ms 250` (`27/30` planned, `3/30` honest `SPEAK` misses on `map_ta`, `cam_ta`, `ig_hi`, `17` Groq `429` cooldowns, `p50=7191.01 ms`, `p95=14544.28 ms`, `0` silent WhatsApp fallbacks, `10/10` honest `SPEAK` on injected intent-`429`, `5373.56 ms` live Groq Whisper STT check) and integrated multi-app & adversarial metrics into `eval/report.py` (`--mode offline --gate` deterministic via `StubGroqClient`).
- **Verification:**
  - `ruff check` on `stub.py`, `eval/multi_app/runner.py`, `eval/adversarial/runner.py`, `test_b7_evals.py` -> `All checks passed!`; `mypy` -> `0` errors in changed files (pre-existing 2 errors remain in untouched `app/nav/app_map.py:70,143`).
  - `python -m pytest tests/agent tests/api/test_mock_and_latency.py` -> `128 passed in 16.47s` (includes 3 tests in `tests/agent/test_b7_evals.py`).
  - `python eval/report.py --mode offline --gate` -> `GATE PASS`: `multi_app=100.0% (30/30)` (`60/60` steps, `0.83` LLM calls/task, `100.2` est tokens/step), `adversarial=100.0% (22/22)`, `live_agent=100.0% (50/50)`, `fidelity=100.0%`, `safety_violations=0`.

---

## b8a — Passwordless Family Pairing & Consented Reminder Outcomes API (`integrate/maga`) — `DONE`
- **Date:** 2026-12-07
- **Summary:**
  - **Privacy-First Family Pairing & Dose Rings (`backend/app/db/models.py`, `backend/app/api/v1/family.py`, `backend/app/main.py`):** Added `FamilyHouseholdRow` (consent defaults `False`, SHA-256 hashed caregiver token, 6-digit one-time pairing code + `saarthi://pair?code=...&id=...` URI) and `FamilyReminderRow`.
  - **Opt-In Enforcement & Remind-Now:** Rejects `POST /v1/family/pair/create` (`403`) unless `consent_family_status=True` explicitly; exposes `claim`, `revoke` (deletes reminders and invalidates tokens), `reminders/outcome`, `GET /v1/family/{id}/day` & `/brief` (only task outcome counts, dose rings, and safety counter — zero transcripts/screen text), `remind-now`, and atomic `poke/poll`. Seeded fictional demo household `demo_meena_sundar` (**Meena**, **Sundar**, caregiver **Karthik**).
  - **Offline WS Test Determinism (`test_plan_ahead.py`, `test_ws_stream.py`):** Mocked unpatched `GroqLLMClient._post_chat` inside those two offline WS tests so they do not make unmocked WAN HTTP calls to `api.groq.com` across the 800 ms slow-turn filler boundary.
- **Verification:**
  - `ruff check` -> `All checks passed!`; `mypy` -> `0` errors in changed files (pre-existing 2 errors remain in untouched `app/nav/app_map.py:70,143`).
  - `python -m pytest tests/api` -> `37 passed in 13.46s` (includes `tests/api/test_family_b8.py`).

---

## b8b — `/family` Web Dashboard, Local Medicine Check-Ins & `PRIVACY.md` (`integrate/maga`) — `DONE-UNVERIFIED` (device check needed)
- **Date:** 2026-12-07
- **Summary:**
  - **Live `/family` Web Dashboard (`backend/app/web/family.html`, `backend/app/api/v1/family.py`, `backend/app/main.py`):** Added `page_router` serving `GET /family` mobile-friendly view featuring seeded fictional household `demo_meena_sundar` (**Meena**, **Sundar**, caregiver **Karthik**), 6-digit passwordless pairing code / `saarthi://pair` claim UI, dose adherence counters, non-transcript task counts, and caregiver `"Remind now"` poke button.
  - **Local Medicine Reminders & Opt-In Family Switch (`mobile/lib/core/med_reminders.dart`, `mobile/lib/features/preferences/preferences_screen.dart`):** Added `MedRemindersStore` storing reminders strictly on device (`SharedPreferences`), keeping `family_consent_switch` defaulted OFF, and placing the opt-in check-in section in `PreferencesScreen`.
  - **Privacy Contract (`docs/PRIVACY.md`):** Documented family dashboard boundaries, non-sharing defaults, and immediate `/v1/family/{id}/revoke` purge behavior.
- **Verification:**
  - `ruff check` & `mypy` -> PASS / `0` errors on changed backend `b8b` files; `python -m pytest tests/api` -> `38 passed in 11.70s` (includes `tests/api/test_family_web_b8b.py`).
  - Full `flutter test --no-pub` (after `PreferencesScreen` layout ordering fix) -> `45` passed (`0` failures, `0` skipped, includes `test/family_reminders_test.dart` & `test/preferences_history_test.dart`).
- **Manual Device Check Needed (`DONE-UNVERIFIED`):**
  - Open `PreferencesScreen` -> toggle `family_consent_switch` ON, pair a caregiver browser to `/family`, add a `08:00` local check-in, trigger `"Remind now"`, then test `/revoke` and confirm stored reminders and caregiver access clear cleanly.

---

## b9 — Architecture, Decision Log & 6 Source-Grounded Mermaid Diagrams (`integrate/maga`) — `DONE`
- **Date:** 2026-12-07
- **Summary:**
  - **Architecture & 6 Mermaid Diagrams (`docs/ARCHITECTURE.md`):** Documented Saarthi's Guide-Mode-Only phone-teaching stack with 6 validated Mermaid diagrams: (1) End-to-End Turn Sequence, (2) P0 Universal Planning Cascade, (3) On-Device Screen Understanding & Blocker Pipeline (`P-1..P-6`), (4) Redaction, Safety & Opt-In Family Privacy Boundary, (5) Reliability & Groq `429` Token-Bucket State Machine, and (6) Teaching & Fading-Hints State Machine (`T1..T5`), alongside verified offline (`30/30` multi-app, `22/22` adversarial, `50/50` live-agent) and live probe (`27/30` planned, `3` honest misses, `5373.56 ms` STT) numbers.
  - **Architectural Decisions (`docs/decisions.md`):** Recorded Decisions `D6`–`D11` covering Groq `429` reliability, screen understanding + blocker recovery, teaching layer `T1..T5`, keyless mock mode + elder UI accessibility, non-SMS ScamGuard + warm AI persona, and passwordless `/family` + local medicine reminders.
- **Verification:**
  - Validated all 6 `mermaid` blocks in `docs/ARCHITECTURE.md` (allowed headers, balanced quotes, zero HTML tags, cited file paths checked on disk).

---

## c1 — Notices, Integration Report & README Credits (`integrate/maga`) — `DONE`
- **Date:** 2026-12-07
- **Summary:**
  - **Third-Party Attribution (`THIRD_PARTY_NOTICES.md`):** Added verbatim `maga/LICENSE` MIT notice (`Copyright (c) 2026 Siddartha Aralakuppe Yogesha`) and itemized every cleanly re-implemented Maga-inspired module across Kotlin, Flutter, Python backend, and `eval/`.
  - **Final Integration Report (`docs/MAGA_INTEGRATION_REPORT.md`):** Documented ported `B0–B9` features, measured token/latency/eval deltas, explicit rejects (`performAction`, paid vendors, raw SMS/NotificationListener, medical Q&A, Maga assets), `DONE-UNVERIFIED` phone checklist, and honest judge demo guide.
  - **Documentation Entry (`README.md`):** Documented `SAARTHI_MOCK=1`, `/family`, and prior-art credits linking `THIRD_PARTY_NOTICES.md` and `docs/MAGA_INTEGRATION_REPORT.md`.

---

## U0 â€” UI rebuild Stage 0 baseline (`ui-rebuild`) â€” `DONE` (partial emulator matrix; see UI_AUDIT Â§Method)
- **Date:** 2026-12-08
- **Summary:** Inspection only, no UI code changed. Added `docs/UI_REBUILD_BASELINE.md` (screens, overlay windows with types/flags, live voice path = Groq Whisper via `/v1/voice/transcribe` and not Wispr, engine reuse map, tests), `docs/UI_AUDIT.md`, `docs/BUGS.md` (B-01..B-23) and `docs/ui_audit/baseline/*.png`.
- **Verification:** `flutter test` 44/45 (the 1 failure is caused by the uncommitted preferences edit; it passes at HEAD); `:app:testDebugUnitTest` 238/238; `scripts/check_guide_only.sh` OK. Orb-overlap bug B-03 reproduced on the emulator.
- **Skipped:** full language/font/display/dark matrix (owner asked to defer device testing to the end) â†’ U18.

---

## U1 â€” Design system, guidance cycle and overlay architecture contracts â€” `DONE`
- **Date:** 2026-12-08
- **Summary:** Added `docs/DESIGN_SYSTEM.md` (light/dark tokens, contrast contract, type scale, 8-pt spacing, overlay tokens), `docs/GUIDANCE_CYCLE.md` (10 named cycle states layered additively over the existing GuidanceStateMachine; idle, help and completion-evidence rules) and `docs/OVERLAY_ARCHITECTURE.md` (separate spotlight/callout/controls/orb windows, Android 12 untrusted-touch notes, geometry validation, device checks V1â€“V7). Added the target reference `docs/design/target_ui.png`.
- **Verification:** documentation only. The Android 12 touch rules and ML Kit script support are cited for re-check on devices (DONE-UNVERIFIED).

---

## U2a â€” Shared design tokens + Flutter light/dark theme â€” `DONE`
- **Date:** 2026-12-08
- **Summary:** `mobile/design_tokens.json` (single source: light/dark palette, contrast contract, type 28/22/18/18, 48dp targets, 56dp primary buttons, overlay tokens: scrim 0.45 clamped â‰¤ 0.6, ring 4dp, radius 12, padding 8, idle 15 s). `lib/core/design_tokens.dart` (`SaarthiPalette`, `SaarthiType`, `SaarthiSpace`, `SaarthiRadius`, `SaarthiSize`, `SaarthiMotion.reduced`, `OverlayTokens`). `app_theme.dart` rebuilt on tokens with light and dark themes; buttons â‰¥ 56dp; legacy `SaarthiColors` aliases re-pointed (white on amber 3.16 â†’ `accentInk` 6.9; part of B-15). Dark theme defined but `themeMode` stays light until the Stage 2 screens migrate.
- **Verification:** failing test first (`test/design_tokens_test.dart`, 9 tests: JSON parity, every contrast pair in both modes, clamp, 56dp at 2.0 text scale) â†’ green. `flutter test` 52/53 (the 1 failure is B-23, the uncommitted preferences edit).

---

## U2b â€” Kotlin overlay tokens â€” `DONE`
- **Date:** 2026-12-08
- **Summary:** `overlay/SaarthiTokens.kt` (light/dark `Palette`, sizes, configurable `OverlayTokens` with clamped scrim alpha). `SaarthiOverlayTheme` core colours now read the shared tokens.
- **Verification:** failing test first (`SaarthiTokensTest`: parity with `mobile/design_tokens.json`, contrast contract in both modes, clamp) â†’ green. `FastThemeAndPerceptionTest` parity values updated to the new shared tokens. `:app:testDebugUnitTest` all green; `check_guide_only.sh` OK.

---

## U3 — Bundled Noto fonts for Flutter and the Kotlin overlay — `DONE` (device rendering DONE-UNVERIFIED)
- **Date:** 2026-12-08
- **Summary:** OFL-1.1 Noto Sans / Tamil / Devanagari, Regular + Bold (1.4 MB APK budget, under the 3 MB limit). Flutter theme uses `NotoSans` with `[NotoSansTamil, NotoSansDevanagari]` per-glyph fallback (`lib/core/saarthi_fonts.dart`). The Kotlin overlay loads the same files from `flutter_assets` (one copy in the APK): a real fallback chain on API 29+, dominant-script face on API 26–28 (`overlay/SaarthiFonts.kt`); applied to step-card caption, why and notice text. `scripts/check_font_coverage.py` fails if any Tamil, Devanagari or Latin character in app sources is missing from its font. Notices added to `THIRD_PARTY_NOTICES.md`.
- **Verification:** `test/fonts_shaping_test.dart` (written first): Devanagari conjuncts क्ष त्र ज्ञ श्र and Tamil ligatures க்ஷ ஸ்ரீ shape narrower than their ZWNJ-broken forms; கொ and हि form single clusters; mixed EN/TA/HI text at 2.0 scale lays out without overflow. `SaarthiFontsTest` (script picking, asset paths). Coverage OK (TA 42, HI 58, Latin 98 chars). Kotlin green. Flutter 57/58 (B-23).
- **DONE-UNVERIFIED (phone):** open a Tamil guide and a Hindi guide on an API 26–28 phone and an API 29+ phone; check that overlay captions render in Noto (no boxes, conjuncts joined, e.g. "क्ष" one glyph).
- **Adding a language:** add its Noto family to `pubspec.yaml`, `SaarthiFonts` (Dart and Kotlin) and `check_font_coverage.py`.

---

## U4a — Language picker grid — `DONE`
- **Date:** 2026-12-08
- **Summary:** `features/language/language_picker.dart`: bottom-sheet grid of native-script names (not tabs), ≥ 48dp tiles, selected state shown with border + tick + `selected` semantics (not colour only); selecting applies the language and closes. U7 adds evidence-based status labels.
- **Verification:** `test/language_picker_test.dart` → green.

---

## U4b — Home rebuilt to the target design — `DONE` (device look DONE-UNVERIFIED)
- **Date:** 2026-12-08
- **Summary:** Home now has: "Saarthi" title with History and Settings icons; a current-language chip that opens the picker grid (the 3 language tabs are removed); a green "Ready to help" chip (or "Setup needed": icon + text); headline + a one-line subtitle; one primary action "Ask Saarthi / Tap and speak" (single `primary_action`, 80dp); outlined "Message Chat" (56dp); tonal "First 15 Phone Skills · Practice" (56dp); optional Continue. All colours come from `SaarthiPalette.of(context)` (dark-ready). The setup card names the actual missing permission in EN/TA/HI and has no hard-coded English labels (fixes B-17). `onOpenTab` lets the shell switch tabs instead of pushing screens.
- **Size note:** ~620 changed lines, over the ~400 guideline, because the 376-line file is replaced outright (243 new lines). The work was split into U4a/U4b/U4c to keep the rest small.
- **Verification:** `test/home_screen_test.dart` (written first): element order, exactly one primary action ≥ 56dp, chip → picker → Tamil applied, no English label in the Tamil setup card. Old tests updated for chip-not-tabs. `flutter test` all green except B-23.

---

## U4c — Bottom navigation shell — `DONE`
- **Date:** 2026-12-08
- **Summary:** `features/shell/app_shell.dart`: `NavigationBar` with Home, Learn (starter curriculum), History, Settings; labels always shown (icon + label, never colour only); `/home` now routes to `AppShell`.
- **Verification:** `test/app_shell_test.dart`: the four destinations exist; History and Learn tabs switch; no overflow at 2.0 text scale on a 360×640 screen. `flutter test` green except B-23.

---

## U5 — Listening screen with live waveform — `DONE` (live mic waveform on phone DONE-UNVERIFIED)
- **Date:** 2026-12-08
- **Summary:** `features/listening/listening_view.dart`: large mic orb with three pulsing amber rings whose reach follows the mic level, a live bar waveform, "Listening…" / "Understanding…", the hint "Say it in your language…", "I'm done speaking" and Cancel (56dp). Provider-neutral wording. Reduce motion gives static rings. ChatScreen shows it full-screen while recording or transcribing (replaces the inline banner). Live level: the existing `VoiceClipRecorder.onLevel` is now forwarded native → Dart as `onVoiceLevel` (≤ 20 Hz, additive message on the existing `ai.saarthi/host` channel; reset to 0 when recording ends) into `SaarthiBridge.voiceLevel`. The STT path is unchanged (VoiceClipRecorder → /v1/voice/transcribe).
- **Verification:** `test/listening_view_test.dart` (written first, 5 tests): elements present, no Wispr/Groq/Whisper text, waveform follows levels, Tamil + transcribing state, reduce-motion settles, `onVoiceLevel` updates the notifier. The chat Done test now pumps a fixed time (the screen animates). Flutter green except B-23; Kotlin green.
- **DONE-UNVERIFIED (phone):** tap Ask Saarthi and speak; bars should move with your voice and go flat when you stop; Cancel returns to chat without sending.

---

## U6a — Confirm policy (configurable confidence gate) — `DONE`
- **Date:** 2026-12-08
- **Summary:** `features/confirm/confirm_policy.dart`: `ConfirmPolicy(minConfidence: 0.75, alwaysConfirm: false).decide(plan, utterance:)` returns a reason. It confirms when: the user setting forces it; the server sent `CONFIRM_INTENT`; the request or goal contains a destructive word (EN/HI/TA: delete, reset, uninstall, block…); the target app/action is unknown; or a reported confidence is below the threshold. It skips for a known app, low-risk request and no low-confidence signal. Live-agent plans are not confirmed for that reason alone: they are the normal path (every step is checked on screen), and confirming them would show Confirm for nearly every request. `parseYesNo` handles spoken yes/no in EN/HI/TA as whole words; "no" wins over "yes". `GuidancePlan` gains optional `goal`, `recipeId`, `serverConfirmRequested` and `confidence`, read from fields the backend already sends (`goal`, `recipe_id`, directive type, `confidence` / `plan_confidence`). No contract change.
- **Verification:** `test/confirm_policy_test.dart` (written first): each reason, the threshold edge, the custom threshold, empty plans, EN/HI/TA yes/no. `flutter test` green except B-23.

---

## U6b — Confirm screen wired into Chat — `DONE` (spoken yes/no on phone DONE-UNVERIFIED)
- **Date:** 2026-12-08
- **Summary:** `features/confirm/confirm_screen.dart`: "I understood this:" + the task in a card, one primary "Yes, help me do this" (56dp) and an outlined "Change request". It is localized in EN/TA/HI. When the request came by voice, it also listens once for a spoken yes/no (same recorder and transcription path as Chat). ChatScreen asks `ConfirmPolicy` after a plan arrives. If confirmation is needed, it pushes the screen: Yes starts guidance; Change re-opens listening (voice) or leaves the text field free; back cancels. Otherwise guidance starts as before. Plans that do not auto-launch still wait for the in-chat "Start Guidance" tap. Fixes B-21 (confirm was always or never shown, depending on the path).
- **Verification:** `test/confirm_test.dart` (written first): screen content and both buttons, Tamil text, spoken "yes" / "no", Chat gate (an ambiguous plan opens Confirm and starts only after Yes; a known-app plan skips it). Existing Chat tests unchanged and green. `flutter test` green except B-23; guide-only check OK.
- **DONE-UNVERIFIED (phone):** say "open it" (no app named): Confirm should appear. Say "yes": guidance should start. Repeat and say "no": listening should restart. Say "turn on captions in YouTube": no Confirm, and YouTube should open with guidance.

---

## U7 — Language status labels from evidence — `DONE`
- **Date:** 2026-12-08
- **Summary:** `core/language_status.dart`: each language has a recorded `LanguageEvidence` (a measured evaluation with its source, plus an optional native-speaker review reference). The status is derived from it, never set by hand:
  - **Verified** needs a passing evaluation (≥ 10 tasks, ≥ 90%) AND a recorded native review.
  - **Beta** means a measured evaluation exists.
  - **Experimental** means nothing has been measured.

  The only per-language measurement in the repo is eval/REPORT.md §5 (multi-app harness, 10/10 tasks each for EN, TA and HI). No native-speaker review is recorded, so all three are **Beta**, including English, until a review following docs/evals/HUMAN_RUBRIC.md is written up and referenced. Picker tiles show the status as an icon + text in the current UI language. The picker grid is now a Wrap of fixed-width tiles inside a scroll view, so tiles grow with large text instead of overflowing.
- **Verification:** `test/language_status_test.dart` (written first): status rules (both needed for Verified; failing or tiny evaluation is not enough; no evidence means Experimental); the shipped registry has nothing Verified; the label is localized with an icon; no overflow at 2× text on 360×640. `flutter test` green except B-23.
- **To promote a language:** record the native review (who, when, link) in `languageEvidence` together with the report it cites.

---

## U8a — Spotlight scrim with a clear cut-out — `DONE` (device checks V1–V7 DONE-UNVERIFIED)
- **Date:** 2026-12-08
- **Summary:** `overlay/SpotlightGeometry.kt` (pure): the cut-out is the target plus the token padding (8dp), at least 48dp, centred and clamped to the view. Corner radius and ring thickness come from `OverlayTokens`. The scrim is the warm ink tone at the configured opacity (45%, clamped ≤ 60%). The spotlight window (A, `NOT_TOUCHABLE`, accessibility overlay) now draws the scrim with an even-odd path, so the cut-out is fully transparent, then the amber ring at token thickness. Fixes B-02 (no scrim with a target). The spotlight view is `IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS`, so TalkBack ignores it and keeps exploring the app. The off-screen-arrow case keeps its faint wash. Window flags are unchanged, so touches pass through as before.
- **Verification:** `SpotlightGeometryTest` (written first, 6 tests): padding, 48dp minimum, clamping, null for off-view or empty targets, opacity clamp, ink (not black) colour. Kotlin `:app:testDebugUnitTest` 250/250. Guide-only OK.
- **DONE-UNVERIFIED (phone):** checks V1–V7 in docs/OVERLAY_ARCHITECTURE.md. Quick check: "Turn on Wi-Fi" → the screen dims except a clear box around the highlighted row. Tap the row → Settings responds. TalkBack on → swiping reads the Settings rows, not the scrim.

---

## U8b — Controls window model and placement — `DONE`
- **Date:** 2026-12-08
- **Summary:** `overlay/GuidanceControls.kt` defines window C, the only touchable guidance window.
  - **Buttons:** Pause↔Resume, Repeat, Slower, Help ("I need help"), Stop, localized in EN/TA/HI, each with a full spoken description. There is no Next and no Back. Pause, Slower and Help appear only when the session provides a handler (U11/U12 add them). Repeat and Stop are always present.
  - **Placement (`ControlsPlacement.place`):** next to the callout (below, then above), else at the top or bottom of the safe area. It never covers the target (plus a gap) or the callout, and stays inside the status/navigation insets and above the keyboard.
  - **Touchability (`OverlayManager.cardIsInteractive`):** the callout card takes touches only for choices, a sensitive hold, or end-of-guide actions.
- **Verification:** `GuidanceControlsTest` (8 tests): button set and order, Pause→Resume, hidden handlers, localization (no Latin letters in TA/HI labels), placement avoiding the target and callout, keyboard, the no-target case, the touchability rule. Kotlin green.

---

## U8c — Separate callout and controls windows — `DONE` (device checks V1–V7 DONE-UNVERIFIED)
- **Date:** 2026-12-08
- **Summary:** guidance now uses separate windows.
  - **Window A, spotlight:** non-touchable, as in U8a.
  - **Window B, callout card:** `FLAG_NOT_TOUCHABLE` for ordinary steps. It stays touchable only for choices, a sensitive hold or end-of-guide actions (`cardIsInteractive`). While non-touchable, its own button row, move button and tap-to-repeat are hidden.
  - **Window C, controls:** a new `GuidanceControlsView`, the only touchable window in ordinary steps. It is small (WRAP_CONTENT), `NOT_FOCUSABLE` (the keyboard is never stolen) and placed by `ControlsPlacement` away from the target. Its buttons are icon + label (Material icons, Apache 2.0, noted in THIRD_PARTY_NOTICES), ≥ 56dp, each with a spoken description.
  - **Wiring:** Repeat and Stop use the existing per-step callbacks, so no call site changed. Pause, Slower and Help use `OverlayManager.onPauseToggle` / `onSlowerRequested` / `onHelpRequested` and stay hidden until U11/U12 set them.
  - **Z-order and teardown:** windows stack in add order, so when the scrim window is first created, the callout and controls are re-added above it and are never dimmed. The controls window is removed with the card (stop, completion, hideAll).
  - **Removed from ordinary steps:** the manual Next and Back buttons (Next is fully removed in U11 per B-01).
- **Verification:** Kotlin `:app:testDebugUnitTest` 258/258 (includes U8b's controls tests). Guide-only OK. Window behaviour needs a phone.
- **DONE-UNVERIFIED (phone), Settings / Chrome / YouTube / Clock:**
  - (1) Start "Turn on Wi-Fi": the dimmed screen has a clear box around the row, the instruction card sits above or below it, and a small controls bar holds Repeat and Stop.
  - (2) Tap the highlighted row through the scrim: Settings responds (V1).
  - (3) Scroll the list (V2).
  - (4) Tap app content under the instruction card: the app responds (V3).
  - (5) Repeat speaks again; Stop ends guidance and `adb shell dumpsys window windows | grep -c ai.saarthi` shows no overlay windows (V4, V6).
  - (6) Chrome address bar: typing works (V5).
  - (7) TalkBack explores the app below (V7).

---

## U9 — Target geometry validation — `DONE` (device behaviour DONE-UNVERIFIED)
- **Date:** 2026-12-08
- **Audit:** every ring box comes from accessibility-node bounds (`AndroidSnapshotSource` → `ScreenSnapshot.boundsNorm`, recovery targets from `BackNavigation` on the same snapshot). The vision fallback sends numbered marks drawn on node boxes, and the reply picks a node, never a coordinate. No model-supplied coordinates reach the overlay. OCR is not wired in.
- **Summary:** `overlay/TargetGeometryValidator.kt` (pure) rejects a target that is:
  - empty, or smaller than 8px;
  - off the display;
  - more than 40% hidden by the status bar, navigation bar or a cutout;
  - more than 40% under the keyboard;
  - not visible to the user, in another window, or from a stale snapshot. Those three are parameters; the stale-snapshot rule is already enforced upstream by `HighlightGate.canDraw`.

  It is applied at the single choke point, `OverlayManager.showStep`, for every caller. A valid box is clipped to the safe area. A rejected box means no scrim or ring; the reason is logged, and the callout shows "I can't point to it exactly. Look for it on the screen." (EN/TA/HI), unless a more specific notice or an off-screen arrow applies. Rotation, display-size and font-scale changes already clear the highlight and re-render (`onConfigurationChanged`), so the geometry is validated again.
- **Verification:** `TargetGeometryValidatorTest` (written first, 7 tests): each rejection reason, the 40% boundary, the keyboard, the clipped valid box. Kotlin 265/265. Guide-only OK.
- **DONE-UNVERIFIED (phone):** open Settings → "Turn on Wi-Fi", then rotate the phone: the ring should disappear and come back on the row in the new position. Scroll the target half under the status bar: no ring, and the "can't point" line appears.

---

## U10 — Short callout, honest step pill, progress dots — `DONE` (look on phone DONE-UNVERIFIED)
- **Date:** 2026-12-08
- **Summary:** `overlay/CalloutText.kt`:
  - **`CalloutText.shorten`:** the on-screen instruction keeps at most `calloutMaxWords` (12) whole words and adds "…". TalkBack (content description) and TTS still get the full sentence.
  - **`StepPill.label`:** "Step n of N" only when the plan length is fixed (recipe-grounded); live-agent plans can change length, so they show "Step n" (EN/TA/HI). The index is never shown above a known total. Fixes B-11.
  - **`StepPill.dots`:** done / current / remaining dots for fixed plans of 2–8 steps.
  - **Card changes:** the caption has a speaker icon (Material volume_up). The footer shows the pill (no more "Guiding you · n/N") and the dots. The TalkBack step announcement uses the same pill.
  - **Wiring:** `OverlayManager.stepTotalKnown` is set by the service at guidance start (`!liveAgentMode`).
  - **Pause:** lives in the controls window (U8c) and appears once U11 provides the handler.
- **Verification:** `CalloutTextTest` (written first, 6 tests): pill wording in 3 languages, known vs unknown total, the clamp, dots, word cut at a boundary, other scripts untouched, the token-driven limit. Kotlin 271/271. Guide-only OK.
- **DONE-UNVERIFIED (phone):** a recipe task (e.g. "Turn on Wi-Fi") shows "Step 1 of 3" and three dots. A live task in an uncrawled app (e.g. Clock "set an alarm") shows "Step 1" and no dots. A long instruction is cut with "…", but the full sentence is spoken.

---

## U11a — Guidance cycle and idle policy (pure) — `DONE`
- **Date:** 2026-12-08
- **Summary:** `session/GuidanceCycle.kt`: the 10 user-facing states LISTEN → UNDERSTAND → CONFIRM → OPEN → ANALYSE → GUIDE → WAIT → REANALYSE → CONTINUE → COMPLETE, plus IDLE, PAUSED, HELP and STOPPED. It is an additive layer over the existing engine (`GuidanceStateMachine` is unchanged). Disallowed events are refused and leave the state unchanged:
  - no advance or completion from WAIT without a REANALYSE;
  - no completion from GUIDE;
  - nothing happens before confirmation;
  - PAUSED ignores screen events until Resume, which always re-analyses;
  - an unverified goal ends STOPPED with `endedUnverified` set (no success animation).

  `IdlePolicy(offerMs)`: one help offer after `idleOfferMs` (15 s) with no relevant activity; then silence until the user acts (which re-arms one offer); nothing while paused. Its only actions are NONE and OFFER_HELP, so it cannot advance or stop.
- **Process note:** in this task the classes were written just before their tests, not test-first.
- **Verification:** `GuidanceCycleTest` (37 tests): one per allowed transition, Pause/Help from every active state, Stop from every running state, six forbidden transitions, the unverified ending, and four idle-policy tests. Kotlin green.

---

## U11b — Idle: one help offer at 15 s, then silence — `DONE` (spoken offer on phone DONE-UNVERIFIED)
- **Date:** 2026-12-08
- **Summary:** previously the v2 engine prompted twice when idle: "Take your time…" at 10 s, then "Shall I explain again?" at 25 s. `GuidanceSessionController.onIdleCheck` now follows the U11 idle policy:
  - **The offer:** one re-pulse plus one spoken offer ("Take your time. Need help? Tap Help, Repeat or Slower.", EN/TA/HI) after `GuidanceConfig.idleOfferMs`, which reads the `idleOfferMs` token (15 s). Existing slow-mode and UI-timeout factors still stretch it.
  - **After the offer:** no further prompts until a relevant event re-arms it. Idle never advances or stops.
  - **Legacy path:** its 15 s, once-per-step escalation speaks the same offer instead of re-reading the step.
  - **Scope:** a policy-only change inside the existing controller; states and verification are unchanged.
- **Verification:** the existing idle tests were rewritten to the new rule before the change: EdgeCaseReplayTest rows 4/22 (nothing at 10.5 s, offer at 15 s, exactly one offer after 10 more minutes, no "explain again", index unchanged) and the slow-mode stretch (24 s); EngineImprovementsTest's UI-timeout factor (30 s). Kotlin 308/308. Guide-only OK.
- **DONE-UNVERIFIED (phone):** start "Turn on Wi-Fi" and don't touch the phone. At about 15 s you hear the offer once; nothing more for a minute; the step does not change.

---

## U11c — Pause/Resume, Slower, and no manual Next (B-01) — `DONE` (on-phone behaviour DONE-UNVERIFIED)
- **Date:** 2026-12-08
- **Summary:** `session/GuideControlState.kt` (pure) holds the user-control rules and drives `GuidanceCycle` (`beginGuide()` enters OPEN when Flutter starts guidance). The service applies them:
  - **Pause** (controls window): stops speech, cancels the idle and missing-target timers, removes the ring and callout, and leaves only Resume + Stop near the bottom (`OverlayManager.showPausedControls`). While paused, `showStep` is suppressed except for a verified completion, and no prompts are spoken.
  - **Resume:** drops the old bounds and re-analyses the same step from a fresh snapshot (v2: activity + evaluation; legacy: live-tree scan), then re-arms the single idle offer.
  - **Slower** (button or voice): slower speech for the rest of the session, slow mode in the controller (stretches idle timing), then the step is spoken again.
  - **No manual Next (B-01 fixed):** the card's Next button is never shown, and the old handler, which jumped steps and showed completion on the last step, now only requests a fresh check. The voice command "done / I did it" (`ControlGrammar.DONE`, previously unhandled) does the same. Nothing the user taps can claim completion.
  - **Pause / Slower handlers:** set at guidance start and cleared on Stop.
- **Verification:** `GuideControlStateTest` (written first, red, then green; 6 tests): pause/resume and the cycle state, rendering suppressed while paused except completion, ignored outside a guide or after Stop, "I did it" only re-analyses (no advance or complete action exists), restart after Stop, paused controls = Resume + Stop. Kotlin 314/314. Guide-only OK.
- **DONE-UNVERIFIED (phone):**
  - (1) During "Turn on Wi-Fi", tap Pause: speech stops, the dim and box disappear, and only Resume / Stop remain. Wait 30 s: no prompts.
  - (2) Navigate a little, then Resume: the step is re-checked on the current screen (the box appears on the right row, or recovery starts).
  - (3) Tap Slower: the step is repeated slower, and later lines stay slow.
  - (4) Say "I did it" without doing it: the step stays the same.

---

## U12 — Help and recovery — `DONE` (spoken help on phone DONE-UNVERIFIED)
- **Date:** 2026-12-08
- **Summary:** `session/HelpPolicy.kt` (pure):
  - **Repeat cap:** Repeat says the same thing twice. From the third Repeat of one step it changes approach: it names the item and where it is ("Look for “Wi-Fi” at the top left of the screen. Tap it.", EN/TA/HI) and shows the box again. It never loops on its own, and the count restarts on a new step.
  - **"I need help"** (the Help button in the controls window, now shown, or the voice command HELP, which previously just repeated) always uses this landmark wording.
  - **Where the position comes from:** the phone's own target geometry (`HighlightGate.positionCue` on `lastMatchedBounds`), never coordinates from a model. Without a known label it falls back to the short instruction.
  - **Unexpected-screen messages** now reassure: "This screen is different. That's okay. …" (EN/TA/HI), with no blame words.
  - **Already present, unchanged:** Pause/Resume and Slower (U11c), Show me again (existing replay), recovery screens (EscalationLadder / BackNavigation).
- **Verification:** `HelpPolicyTest` (written first, red, then green; 7 tests): the repeat cap, reset per step, help always rephrases, wording in 3 languages, fallback, no digits in help text, reassurance strings. Kotlin 321/321. Guide-only OK.
- **DONE-UNVERIFIED (phone):** during "Turn on Wi-Fi", tap Repeat three times. The third time you hear "Look for “Network & internet” at the … of the screen", and the box flies again. Tap Help: the same landmark wording. Open a different Settings page: you hear "This screen is different. That's okay. …"

---

## U13 — Verified-only success and gesture hints — `DONE` (device behaviour DONE-UNVERIFIED)
- **Date:** 2026-12-08
- **Audit of completion paths:** v2 `Effect.Complete` comes from PathVerifier's goal-post verdict on a settled snapshot. The legacy navigator completes on the final step's postcondition or the expected foreground package. Both are phone evidence and are unchanged. Two paths celebrated without evidence:
  - a server `COMPLETE` directive;
  - the green tick drawn on every tap attributed to the target, before any check.
- **Summary:** `session/CompletionGate.kt` (pure):
  - **Server `COMPLETE`:** accepted only if the session's goal post also holds on the latest settled snapshot (`PostSpecEvaluator`). Otherwise the guide ends honestly: "I can't confirm it's finished. Please check the screen." (EN/TA/HI), with no praise and no tick. It is shown as a plain card with Stop and auto-dismisses like completion; it is counted as `completed_unverified`.
  - **Tap tick:** no longer shown on a bare tap. The tick still appears on a verified step advance.
  - **Gesture hints:** long-press and swipe steps get a plain hint line under the instruction ("Press and hold until something changes." / "Put your finger on the marked area and swipe.", EN/TA/HI) when no recovery or teaching notice is showing.
  - **Arrows:** the existing scroll-direction arrows and the swipe-back hint are unchanged. No new arrow is drawn for swipe steps, so the hint does not claim one.
- **Verification:** `CompletionGateTest` (written first, red, then green; 5 tests): verified sources, the server-complete rule (true / false / no goal), no tap tick, honest wording without praise, gesture hints per action. Kotlin 326/326. Guide-only OK.
- **DONE-UNVERIFIED (phone):**
  - (1) Tap the highlighted row: no green tick until the next screen is confirmed.
  - (2) Live task in an uncrawled app: when the backend says done but the goal is not on screen, you see and hear "I can't confirm it's finished…" and no "You did it!".
  - (3) A long-press recipe step shows "Press and hold…".

---

## U15a — On-device task outcome log (native) — `DONE`
- **Date:** 2026-12-08
- **Summary:** `history/TaskOutcomeLog.kt` stores task outcomes for History and Learn (B-05, B-08).
  - **What is stored:** a short task label (≤ 80 chars, the plan goal or a curriculum title sent by Flutter), an optional curriculum task id, the target app package, the time, and VERIFIED / UNVERIFIED / STOPPED. Never transcripts or screen content. Newest first, at most 50 entries, in app-private SharedPreferences.
  - **When it is recorded:** `startGuidance` (bridge) begins a pending session from the new optional args `taskLabel` / `taskId` (additive; no label → nothing is logged). The service records VERIFIED in `showCompletionAndScheduleDismiss` (evidence-only after U13), UNVERIFIED in `showUnverifiedEnd`, and STOPPED in `stopGuidance`. Only one outcome is kept per session, and a session replaced by a new guide is recorded as STOPPED.
  - **New channel methods:** `getTaskOutcomes`, `clearTaskOutcomes`.
  - **Practiced:** `practicedTaskIds` counts VERIFIED only.
- **Process note:** the tests were written alongside the pure functions.
- **Verification:** `TaskOutcomeLogTest` (5 tests): round-trip newest first, cap 50, label trim/cap, bad data → empty, practiced = verified only. Kotlin green. Guide-only OK.

---

## U15b — History shows the phone's task outcomes — `DONE` (on-phone list DONE-UNVERIFIED)
- **Date:** 2026-12-08
- **Summary:** `HistoryScreen` reads the on-device log (`SaarthiBridge.getTaskOutcomes`, newest first) instead of an always-empty list (fixes B-05).
  - **Each entry:** a card with the task label, app name (friendly names for common apps; none for unknown packages), the outcome in words plus an icon (Done / Not confirmed / Stopped, EN/TA/HI; not colour only, palette colours ≥ 3:1) and the date.
  - **Note at the top:** "Kept on this phone only. Transcripts are never saved."
  - **Empty state:** explains what will appear.
  - **Clear history:** asks for confirmation first.
  - **Refresh:** the shell rebuilds History (and Learn) when the tab is opened or a chat returns, so new outcomes show up.
  - **Chat:** sends `taskLabel` (Learn title, else the plan goal, else the first step, ≤ 80 chars) and `taskId` (curriculum id when opened from Learn) with `startGuidance`.
- **Verification:** `test/history_screen_test.dart` (written first; 5 tests): outcomes in words, privacy note, empty state, clear with confirmation, Tamil, `fromMap` defaults. The shell test now stubs the host channel and expects the new empty-state text. `flutter test` green except B-23.
- **DONE-UNVERIFIED (phone):** finish "Turn on Wi-Fi", then open History: "Turn on Wi-Fi · Settings · Done · <date>". Start another task and press Stop: a "Stopped" entry appears. Clear history → confirm → the list is empty.

---

## U14 — Learn: seeded starter-set label, practiced only when verified — `DONE` (on phone DONE-UNVERIFIED)
- **Date:** 2026-12-08
- **Summary:** the Learn tab (`StarterCurriculumScreen`) now:
  - **Seeded label:** says the list is seeded ("Starter set: 15 common skills chosen by the Saarthi team, the same for everyone.", EN/TA/HI).
  - **Practiced only when verified (fixes B-08):** tapping a skill only opens it. A skill counts as practiced only when the phone's task log (U15a) has a VERIFIED outcome with that curriculum id; those ids are remembered under a new key. The old key, which recorded mere taps, is ignored.
  - **Guide labelling:** opening a skill sends its id and title with the guide (`ChatScreen.curriculumTaskId/Title`), so the outcome can be matched to the skill.
  - **Tiles:** state "Practiced" / "Not yet" in words with an icon, one TalkBack label per tile, palette colours, 18sp text (part of B-15/B-16 for this screen).
  - **Refresh:** the shell reloads Learn when the tab is opened or a chat returns.
- **Verification:** `test/learn_screen_test.dart` (written first; 4 tests): seeded label, a tap does not mark practiced (count stays 0, store empty), a verified outcome marks it and persists, old tap marks are ignored. `flutter test` green except B-23.
- **DONE-UNVERIFIED (phone):** Learn → "Bigger phone text" → back without finishing: still "Not yet". Finish it fully: "Practiced", and the count rises by one.

---

## U16a — Settings saved on the phone; Smart sight and speech rate reach the guide (DONE-UNVERIFIED)
- `SettingsStore` (Flutter, SharedPreferences) persists speech rate, caption script, Always confirm, Smart sight, Share contact names (groundwork for B-06). All consents default OFF; Always confirm default OFF (U6 asks only when unsure).
- `NativeSettings` (Kotlin) keeps Smart sight + rate; service reads it on connect so `visualFallbackEnabled` follows the user's consent (B-07). TTS starts at the saved rate.
- Bridge `applySettings`. Tests first: settings_store_test (4), NativeSettingsTest. Kotlin 333/333; guide-only OK.
- Verify on phone: (1) Settings → speech rate slowest → restart app → start a guide: speech is slower. (2) Smart sight OFF (default) → guide on a screen with no labels: no picture-help request is sent (backend log shows no screenshot upload).

---

## U16b — Settings screen rebuilt (DONE-UNVERIFIED)
- Settings now load from and save to `SettingsStore` (B-06). Sections: Language · Voice and reading (speed slider with Slower/Faster ends, caption script, "Always check with me before guiding", default OFF) · Privacy · Simple Home Screen · Advanced.
- "Visual fallback" is renamed **Smart sight**. It stays OFF by default. Turning it ON opens a separate consent dialog that says what is sent, that text and typed boxes are blurred on the phone, and that protected screens are not captured. "Not now" leaves it OFF. After the dialog, the choice is sent to the phone (`applySettings`) and to the server (`updateConsentPreferences`). Turning it OFF needs no dialog.
- The owner's uncommitted reordering is kept: the family-sharing switch and the medicine check-ins sit directly after "Share contact names".
- The server URL and connection checks are under a collapsed **Advanced** section (B-20).
- Fixed B-23: the tests now name the Settings list as the scrollable (the language grid scrolls too).
- Tests written first in settings_screen_test (6). Updated preferences_history, backend_api and family_reminders tests for Advanced. Flutter 106/106.
- Verify on phone:
  1. Open Settings, turn Smart sight on: a dialog appears. Tap "Not now": the switch stays off.
  2. Turn it on and tap "Turn on". Kill and reopen the app: it is still on.
  3. Server fields are hidden until you tap "Advanced".

---

## U16c — Smart sight indicator; "Always check with me" reaches the confirm step (DONE-UNVERIFIED)
- Home shows a "Smart sight on" chip (eye icon) while Smart sight is on. Tapping it opens Settings. The chip is hidden while Smart sight is off, and it follows `SettingsStore.current` live.
- ChatScreen: when the saved "Always check with me before guiding" setting is on, every plan gets the U6 Confirm step.
- Tests were written first: smart_sight_indicator_test (2) and one new Chat gate test in confirm_test. Flutter 109/109.
- Note on U16b's size: its commit changed about 595 lines (436 added, 159 removed), over the ~400 guideline. Most of that is the Settings screen being rewritten in place, with the server card moved into Advanced unchanged.
- Known limitation: the indicator is only on Home and Settings. The guidance overlay itself shows no Smart sight badge.
- Verify on phone:
  1. Turn Smart sight on in Settings, then go Home: the "Smart sight on" chip is visible. Tap it: Settings opens.
  2. Turn on "Always check with me", then ask "open WhatsApp": the "I understood this" screen appears before guidance starts.

---

## U17a — Orb show/hide rule; hiding it no longer ends a guide (DONE-UNVERIFIED)
- `OrbPolicy` (pure; OrbPolicyTest written first, 6 tests) decides when the orb shows:
  - never over Saarthi's own screens;
  - during a guide, the guide's controls take its place, except when the guide is paused because the user left the app, where the orb is the way back;
  - otherwise only if "Saarthi bubble in other apps" is on. That setting is off by default (`NativeSettings.orbAlwaysAvailable`).
- B-03 (orange bubble over Home):
  - Dart now hides the orb when the app returns to the front.
  - The accessibility service also hides it when a Saarthi activity (MainActivity or LauncherActivity) opens. It checks the class name, because Saarthi's overlay windows report the same package name.
  - Home no longer makes a second show call on pause.
  - Rotation re-places the orb only if it is showing.
- B-04:
  - `FloatingOverlayService.onDestroy` no longer stops the guide.
  - The bridge's `stopGuidance` now stops the guide explicitly.
  - `hideFloatingBubble` hides the orb, and stops the foreground service only when no guide is running.
- Kotlin 339/339, Flutter 109/109, guide-only check OK.
- Verify on phone:
  1. From Home, press the phone's Home button, then reopen Saarthi: no orange orb appears on any Saarthi screen.
  2. With the default settings, open WhatsApp from the launcher: no orb appears.
  3. Start a guide, switch to another app (the guide pauses): the orb appears. Tap it: you are back in the target app.
  4. During a guide, open Saarthi and go back: the guide is still running.

---

## U17b — The orb works with TalkBack and remembers where you put it (DONE-UNVERIFIED)
- B-13: the orb is now one labelled button for TalkBack, with its name in English, Tamil and Hindi:
  - idle: "Saarthi. Double-tap to open Saarthi.";
  - paused guide: "Saarthi guide is paused. Double-tap to go back to your task.".
- Its state is read out as words (Ready / Listening / Thinking / Speaking) through `stateDescription` on API 30 and later, instead of being shown only by colour and emoji.
- TalkBack actions:
  - double-tap opens the orb (click);
  - double-tap and hold is named "Ask about something on screen" (long click);
  - a custom action "Move to the other side" stands in for dragging, which TalkBack cannot do.
- Dragging, clamping and edge snapping are unchanged (`AssistantPlacement`). The spot where the user drops the orb is saved (`saarthi_orb` prefs) and reused next time; `OrbPlacement.start` pulls it fully back on screen after a rotation or a screen-size change.
- Tests were written first: OrbA11yTest (4) and OrbPlacementTest (4). Kotlin 347/347; guide-only check OK.
- Verify on phone:
  1. Settings → turn on "Saarthi bubble in other apps" (added in U17c), then open WhatsApp: the orb shows.
  2. Drag the orb to the left edge, leave WhatsApp, open it again: the orb is still on the left.
  3. With TalkBack on, focus the orb: it reads "Saarthi. Double-tap to open Saarthi." Open the actions menu and choose "Move to the other side": the orb jumps across.
  4. Rotate the phone: the orb stays fully on screen.

---

## U17c — "Saarthi bubble in other apps" setting (off by default); onboarding wording made truthful (DONE-UNVERIFIED)
- Settings → Voice and reading has a new switch, "Saarthi bubble in other apps". It is OFF by default. The setting is saved in `SettingsStore` and passed to the phone through `applySettings`, which stores it in `NativeSettings.orbAlwaysAvailable`. `OrbPolicy` reads it there (U17a).
- B-18, onboarding wording:
  - The "Ready" step no longer says the orb stays with you "across apps". It now says "While guiding, Saarthi works in many apps."
  - The consent step no longer says the screen is read "only for allowed apps". It now says Saarthi stops guiding on payment, banking and password screens it recognises. That matches `SensitiveScreenDetector` and the package checks.
  - The voice claim ("never records audio on our servers") is unchanged. Its source is backend/app/api/v1/voice.py: "Audio is forwarded to Groq and never stored by Saarthi."
- Tests written first: settings_store_test +1 (and one existing test updated), settings_screen_test +1. Flutter 111/111; Kotlin 347/347.
- Verify on phone:
  1. With the default settings, leave Saarthi: no bubble appears.
  2. Turn on "Saarthi bubble in other apps", then leave Saarthi: the bubble appears at the right edge. Tap it: Saarthi opens, and the bubble disappears while Saarthi is on screen.

---

## U18a — Multilingual layout matrix (DONE)
- `test/visual_matrix_test.dart` covers 13 screen states:
  - Home (ready and setup-needed), Learn, History (with entries and empty), Settings, Chat, Confirm, Listening, Transcribing, Onboarding, Consent;
  - each in EN, TA and HI, light and dark, at text scale 1.0, 1.3 and 2.0, on a 360×640 dp phone.
  - That is 234 cases. They use the bundled Noto fonts, so Tamil and Devanagari text has its real width. Any overflow or layout error fails the case, and the failure message names the case.
- Run the matrix test first. It found two real bugs:
  - Chat app-bar title overflowed in Tamil (all sizes) and in English at 1.3× and above. Fix: the title shrinks with an ellipsis.
  - Settings speech-speed row overflowed in Tamil at 2×. Fix: "Slower" and "Faster" now sit under the slider.
- Flutter 327/327.

---

## U18b — Reference images in EN/TA/HI, light and dark; font fix they revealed (DONE)
- `test/golden/screens_golden_test.dart` makes 36 reference images: Home, Learn, History, Settings, Confirm and Listening, each in EN, TA and HI, light and dark, at 390×844. They use the bundled Noto fonts and Material icons. To regenerate them after an intended visual change, run `flutter test test/golden --update-goldens`. The images were rendered on Windows, so another OS may differ slightly. The layout matrix (U18a) remains the cross-platform check.
- The first images showed a real bug: app-bar titles and button labels (Home "Message Chat", the Practice card, the Settings title) did not use the bundled fonts. On a phone they would fall back to the manufacturer's fonts, which defeats U3. The cause was that component styles (`appBarTheme.titleTextStyle`, the shared button `textStyle`) replace the text theme instead of merging with it. Both now name NotoSans with the Tamil and Devanagari fallbacks. A new test in fonts_shaping_test fails without the fix and passes with it.
- I checked the images by eye (home_ta_light, home_en_dark, settings_hi_dark, confirm_hi_dark, history_ta_dark, learn_en_light, listening_ta_light and listening_hi_dark). Every script renders, nothing is clipped, and dark mode is readable.
- Flutter 364/364.

---

## U19a — TalkBack guideline checks on every screen (DONE for Flutter; native overlay in U19c)
- `test/talkback_test.dart` checks 10 screens in EN, TA and HI, light and dark, against Flutter's Android guidelines: 48 dp tap targets, a spoken label on everything tappable, and WCAG text contrast. The test ran before any fix and found:
  - B-14: the Chat mic and send buttons had no spoken name. They now have localized tooltips ("Speak" / "Stop listening", "Send").
  - The language chips used in Settings and Onboarding measured 3.17:1 on unselected labels. They now use full ink at 18 sp.
  - Consent had a fixed cream background, so text was unreadable in dark mode (1.07:1). It now uses theme colours, with body text at 18 sp.
- Chat in dark mode still uses fixed light-mode colours. Those 3 cases are marked skipped until U19b.
- The Settings reference images were regenerated because the language chips changed on purpose; I checked settings_ta_light by eye. Golden diff output (`failures/`) is now git-ignored.
- Flutter: all pass (3 skipped).

---

## U19b — Chat follows the theme, so dark mode is readable (DONE)
- Chat's 29 fixed light-mode colours are replaced with palette colours:
  - user bubble: primary with onPrimary text; Saarthi bubble: surface with ink text;
  - chips: card with divider border;
  - the mic button while listening: primary with onPrimary, replacing white on amberGlow (B-15, Chat part).
- Chat text sizes 15–17 sp are raised to 18 sp body (B-16, Chat part).
- All 6 Chat dark-mode TalkBack cases are now checked and pass. The layout matrix still passes with the larger text.
- Flutter 424/424.

---

## U19c — Overlay TalkBack: where the target is; translated labels (DONE-UNVERIFIED with TalkBack)
- The spotlight window is hidden from TalkBack (NO_HIDE_DESCENDANTS), so TalkBack users never learned where the target was. Each step's announcement now adds the location in the user's language, e.g. "Step 2 of 4. Tap Chats. at the bottom right of the screen". The location comes from the phone's own bounds for the matched element through `HighlightGate.positionCue`, never from model coordinates. Hold and completion cards add no location.
- The card's "Move card" button was English-only; it is now translated (`GuidedStrings.moveCardButton`). The guide control buttons (U8) and the orb (U17b) already had translated labels.
- TalkBackCueTest (4) was written first; it failed to compile until the helper existed. Kotlin 351/351; guide-only OK.
- Verify on phone with TalkBack on:
  1. Start the "Bigger phone text" guide.
  2. When the step card appears, TalkBack reads the step, the instruction and where to tap.
  3. Swipe to each control (Pause, Repeat, Slower, Help, Stop): each is read in the chosen language.

---

## U20a — App-level journey tests (DONE)
- `test/app_flow_test.dart` runs the real `SaarthiApp` (routes, onboarding gate, shell). Only the phone channel and the permission channel are mocked. It covers six journeys:
  - first run with accessibility off opens onboarding;
  - a returning user lands on Home with the bottom bar;
  - leaving the app asks the phone about the orb, and coming back hides it (U17 contract);
  - a Settings change survives an app restart;
  - choosing a Learn skill opens Chat;
  - a language picked on Home carries to the Settings tab.
- Flutter 430/430.

---

## U20b — Debug build and one device checklist (DONE; the checks themselves are DONE-UNVERIFIED)
- `flutter build apk --debug` succeeds: the Flutter and Kotlin code compile and package end to end (`build/app/outputs/flutter-apk/app-debug.apk`).
- `docs/DEVICE_CHECKS.md` gathers every DONE-UNVERIFIED step from U3 to U19 into one numbered checklist (D-01 to D-38), grouped by area:
  - Home / fonts
  - voice / confirm
  - the guidance overlay (V1–V7)
  - History / Learn
  - Settings / Smart sight
  - the orb
  - TalkBack

  Each item has exact steps and expected results.
- D-04 (follow system dark mode) and D-28 (the onboarding Smart sight choice is saved on the phone) describe U21 changes; they apply once U21 lands.
- No emulator run, as the owner asked; the manual pass happens at the end.

---

## U21a — Onboarding "Not now" works; onboarding Smart sight choice saved on the phone (DONE-UNVERIFIED)
- B-09: the Welcome step's "Not now" button had an empty handler. It now opens Home in limited mode. Onboarding is not marked done, so it comes back on the next launch, and Home's "Setup needed" card names what is missing. The old test "not-now stays on step 1" encoded the bug; it was rewritten to the new behaviour before the fix.
- Consent: the "blurred screen photo" switch was sent only to the server, so the phone kept Smart sight OFF (fail-safe, but inconsistent). Accepting consent now also saves it to `SettingsStore`, which updates native settings and the Home chip.
- B-16: the last text under 18 sp ("Skip for now", 16 sp) is now 18 sp. A search of lib/ finds no `fontSize` under 18 outside the tokens.
- Tests were written first (onboarding_test, consent_screen_test). Flutter 430/430.
- Verify on phone: D-28 in docs/DEVICE_CHECKS.md. Also: fresh install → Welcome → "Not now" → Home shows "Setup needed"; kill and reopen: Welcome shows again.

---

## U21b — Dark mode follows the phone, overlay included (DONE-UNVERIFIED)
- B-10: `themeMode` is now `ThemeMode.system`. Every screen reads `SaarthiPalette` and passes the dark-mode TalkBack and contrast checks (U19).
- Overlay: `OverlayColors.of(dark)` gives the step card and the controls window their colours from the phone's night mode.
  - Light mode keeps today's colours exactly.
  - Dark mode uses the shared dark tokens.
  - The option buttons stay gold with dark text in both modes.
- OverlayColorsTest (3 tests) was written first: every text/background pair reaches at least 4.5:1 (icons at least 3:1) in both modes.
- Results: Kotlin 354/354, Flutter 430/430, guide-only OK.
- Verify on phone: D-04 in docs/DEVICE_CHECKS.md. Also: in dark mode, start a guide and check that the card and controls are dark and readable.

---

## U21c — Hindi captions in Devanagari (B-22); language labels stay Beta (DONE)
- Owner decisions (2026-12-09):
  1. English, Tamil and Hindi stay **Beta**. None has a documented native-speaker review plus a sufficient measured evaluation, so no language is promoted without evidence. U7's evidence rules already enforce this, so no code change.
  2. The default caption script is each language's own script: Devanagari for Hindi, Tamil script for Tamil, Latin for English.
- B-22: the app sent `'latin'` for Hindi. It now sends `'devanagari'`. Backend changes:
  - `Preferences.caption_script` accepts `"devanagari"` (additive; `"latin"` stays valid for users who pick Romanized);
  - session start derives the default through `caption_script_for` (hi → devanagari);
  - the value fits the existing 16-character column, so there is no migration.
- `backend/tests/api/test_caption_script.py` (3 tests) was written first and failed until the change. Backend 255/255 (run with `--basetemp` because the sandbox blocks pytest's default temp folder); Flutter 430/430.

---

## U21d — BUGS and UI_AUDIT reconciled (DONE)
- Bugs already fixed in earlier stages are now marked FIXED in BUGS.md: B-01, B-02, B-05, B-08, B-11, B-12, B-15, B-17, B-21. Before changing each status I confirmed the fix is in the code: no completion in the manual-advance path, an even-odd scrim, History reads the phone log, no tap-to-mark-practiced, a `stepTotalKnown` pill, a non-touchable callout, a translated setup label, a confirm policy in Chat, and no fixed colours left in `lib/`. BUGS.md now has 0 OPEN entries.
- UI_AUDIT.md has a new "After the rebuild" table: each screen's status now and the tests or reference images that back it.

---

## Stage 6 — Final audit (DONE)
- `docs/UI_REBUILD_FINAL_AUDIT.md` covers:
  - the invariants checklist;
  - before/after by area;
  - test counts: Flutter 44 → 430, Kotlin 238 → 354, backend 255;
  - DONE-UNVERIFIED items mapped to DEVICE_CHECKS D-01–D-38;
  - 9 known limitations.

---

## Visual intelligence Phase 1 — Unified perception foundation (DONE; device behaviour DONE-UNVERIFIED)
- Date: 2026-12-09. Branch `voice-upgrade`. Plan: `docs/VISUAL_INTELLIGENCE_PLAN.md` (Phase 0 plan, approved by the owner for Phase 1).
- Scope: perception contracts, screen-version (observation) handling, freshness tracking, candidate validation, Level-1 routing that reuses the existing resolver. No OCR, no screenshots, no cloud calls, no backend change. Voice implementation untouched (frozen scope).
- Files added (`mobile/android/app/src/main/kotlin/ai/saarthi/perception/`):
  - `PerceptionCandidate.kt`: `EvidenceSource` (ACCESSIBILITY, LOCAL_OCR, LOCAL_VISION, CLOUD_VISION), `Interactivity`, `Evidence`, `PerceptionCandidate`, `PerceptionResolution`. The constructor rejects a cloud-only candidate and any cloud-supplied geometry.
  - `Observation.kt`: `ObservationId` (package, screen signature, windows, rotation, display size, scroll key, layout key, IME, frame seq, capture time, overlay-in-frame), built from the existing `ScreenSnapshot` / `RedactedSnapshot`.
  - `FreshnessPolicy.kt`: Fresh / Stale(APP_CHANGED, ROTATED, WINDOW_CHANGED, IME_CHANGED, SCREEN_CHANGED, SCROLLED, LAYOUT_CHANGED, TOO_OLD, OVERLAY_CONTAMINATED).
  - `CandidateValidator.kt`: freshness → device geometry → visibility → existing `TargetGeometryValidator`.
  - `AccessibilityCandidates.kt`: `RedactedElement` → candidate with device-owned px bounds.
  - `PerceptionCoordinator.kt`: Level 1 = `StepResolver.resolve` unchanged; Level 2/3 are empty hooks for later phases.
- Files modified:
  - `overlay/OverlayManager.kt`: `showStep(..., targetIsFresh = true)` passed to `TargetGeometryValidator.validate(snapshotIsCurrent = ...)`. The default keeps today's behaviour; no caller changed.
  - `docs/PROGRESS.md` (this entry). Added `docs/VISUAL_INTELLIGENCE_PLAN.md`.
- Reused: `StepResolver`, `TargetGeometryValidator`, `CardPlacement.RectF/Insets`, `ScreenSnapshot`, `RedactedSnapshot`, `ScreenSignature` output.
- Not wired yet: `SaarthiAccessibilityService` does not call the coordinator. Accessibility-only guidance is byte-for-byte the same path as before.
- Dependencies introduced: none.
- Tests added (SYNTHETIC fixtures, no accuracy claims): `perception/FreshnessAndValidationTest.kt` (10), `perception/PerceptionContractTest.kt` (11, incl. parity with `StepResolver` on 6 cases), `perception/PerceptionFixtures.kt`.
- Tests executed:
  - `gradlew :app:testDebugUnitTest`: 385 tests in 68 classes, 0 failures, 0 errors, 0 skipped (21 new);
  - `scripts/check_guide_only.sh`: OK;
  - `scripts/check_secrets.sh`: OK.
- Tests not executed: Flutter (`mobile/test`) and backend pytest. No Dart or Python file changed in this phase.
- Device checks not performed: none needed for this phase's logic. Overlay behaviour on a phone is unchanged but not re-checked on a device (DONE-UNVERIFIED).
- Known limitations:
  - the scroll key is empty until a caller supplies one (layout key still catches most scrolls);
  - the coordinator is not yet called by the service (Phase 4);
  - observation keys are unmeasured on real apps for false-stale rate.
- Open governance item, unchanged: voice provider change `APPROVAL NOT RECORDED` (see `SAARTHI_NEXT_GEN_ARCHITECTURE_AUDIT.md` §14).
- Commit: the commit that adds this entry ("visual intelligence phase 1").

---

## Visual intelligence Phase 2A — OCR abstraction, model-free visual regions, fusion, confidence (DONE; device behaviour DONE-UNVERIFIED)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `675a79a` (Phase 1).
- Why "2A": the full Phase 2 OCR stack does not fit the approved +15 MB arm64 ceiling. Measured:
  - ONNX Runtime 1.21.1 `libonnxruntime.so` (arm64) is 17.9 MB; this APK stores native libs uncompressed;
  - PP-OCRv5 ONNX models: det 4.8 MB, Tamil rec 7.9 MB, Devanagari rec 7.9 MB.
  - The owner approved Phase 2A: engine-independent parts only. PP-OCRv5, ONNX Runtime and model downloads are deferred.
- PP-OCRv5 licence evidence (for the deferred engine):
  - each PaddlePaddle Hugging Face model repo (`PP-OCRv5_mobile_det[_onnx]`, `ta_/devanagari_/en_PP-OCRv5_mobile_rec[_onnx]`) declares `license: apache-2.0` in its model card; none contains a LICENSE file;
  - ONNX Runtime is MIT;
  - character dictionaries are inside each model's `inference.yml`.
- Release APK baseline (`flutter build apk --release --split-per-abi`, before Phase 2A): arm64-v8a 19,495,360 B; armeabi-v7a 17,155,566 B; x86_64 20,862,975 B. Not comparable with the 95.8 MB debug APK.
- Files added (`mobile/android/app/src/main/kotlin/ai/saarthi/perception/`):
  - `BoxMath.kt`: IoU, containment, validity, clip to screen.
  - `PixelFrame.kt`: ARGB frame tied to an `ObservationId`, content hash, API-30 screenshot gate.
  - `OcrEngine.kt`: `OcrEngine` interface, `OcrLine`, `OcrResult` / `OcrFailure`, `ScriptDetector` (Tamil / Devanagari / Latin by Unicode block). No production engine.
  - `RegionProposer.kt`: `RegionProposer` interface and `HeuristicRegionProposer`. Model-free: downscaled luma → edges → dilation → 8-connected components → ICON / BUTTON shape rules; excludes OCR text boxes; scores are uncalibrated priors ≤ 0.5.
  - `EvidenceFuser.kt`: OCR attached to the innermost a11y node, or labels a visual region, or becomes node-less text. Visual regions vs a11y: IoU ≥ 0.5 attach, (0.1, 0.5) drop, ≤ 0.1 node-less control. Visual NMS at IoU 0.5; invalid/off-screen boxes counted and dropped; provenance kept.
  - `ConfidenceEvaluator.kt`: text match × source weight × interactivity weight, plus an a11y/OCR agreement bonus. Resolve ≥ 0.55 with no non-overlapping rival within 0.15, else AMBIGUOUS or NOT_FOUND (abstain).
    - Unlabelled visual regions never resolve.
    - A winner needs OCR or visual evidence, so accessibility-only matches stay StepResolver's decision.
    - Thresholds are UNCALIBRATED placeholders.
  - `LocalVisualPipeline.kt`: Level 2 of `PerceptionCoordinator`:
    - API 26–29 → `API_TOO_OLD` (accessibility only);
    - missing/invalid/stale frame → not processed;
    - OCR failures (no engine, load fail, inference crash, unsupported script) degrade to visual + a11y;
    - an unchanged frame reuses OCR/regions;
    - frame→display box scaling;
    - `stageFor()` defers to the a11y result when local evidence abstains.
- Files modified: `docs/PROGRESS.md` only. No existing Kotlin, Dart, Python, Gradle or manifest file changed. Nothing is wired into `SaarthiAccessibilityService` or guidance; guidance behaviour is unchanged.
- Dependencies introduced: none. No native-library or packaging change.
- APK impact: arm64 release APK after Phase 2A = 19,495,360 B. The delta is 0 B, because the new code is not referenced yet and R8 removes it (none of the new class names appear in `classes.dex`). Wiring in Phase 4 will add a small amount of code; models are not included.
- Tests added (SYNTHETIC fixtures; `MockOcrEngine` and `SyntheticFrames` live in the test source set):
  - `RegionProposerAndOcrTest` (7);
  - `FusionAndConfidenceTest` (15);
  - `LocalVisualPipelineTest` (8).
- Tests executed:
  - `gradlew :app:testDebugUnitTest`: 415 tests in 71 classes, 0 failures, 0 errors, 0 skipped (30 new; Phase 1 suite was 385);
  - `scripts/check_guide_only.sh`: OK;
  - `scripts/check_secrets.sh`: OK.
- Tests not executed: Flutter and backend suites (no Dart/Python change). No device or emulator run.
- Genuine screenshots: none captured or used (dataset to live outside Git). Tamil/Hindi/English "OCR" tests use mock OCR output only: they test fusion and matching logic, not recognition accuracy.
- DONE-UNVERIFIED:
  - detector precision/recall on real screens;
  - false-positive rate on image-heavy screens;
  - latency and memory on the Redmi Note 9 Pro Max.
- NOT STARTED: production OCR engine, OmniParser offline labelling tool, genuine-screenshot benchmark.
- Known limitations:
  - the detector misses low-contrast controls and proposes blobs on busy images;
  - icon meaning is not recognised locally, so an unlabelled icon needs a later consented selection step or the system abstains;
  - text drawn without a nearby control is only TEXT_ONLY evidence.
- Open governance item, unchanged: voice provider change `APPROVAL NOT RECORDED`.
- Commit: the commit that adds this entry ("visual intelligence phase 2a").

---

## Visual intelligence Phase 3 — Cloud vision foundation (DONE in code and tests; live transmission DISABLED by design)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `491caaa` (Phase 2A).
- Owner decisions applied:
  - two independent switches: Smart sight (on-device perception) and Cloud Vision (explicit cloud consent, OFF by default);
  - a separate `/vision/select` endpoint;
  - the model may only pick a device-supplied candidate id;
  - server-side consent enforcement for Circle-to-Ask images;
  - provisional limits 20 per device per day / 3 per task / 2,000 global per day, 768 px, 300 KB, 6 s, 0 retries, 300 output tokens, reset at midnight IST;
  - no live transmission until real OCR and redaction are independently verified.
- Fail-closed state today:
  - server `VISION_CLOUD_ENABLED=false`;
  - `VISION_REDACTION_ENGINES_ALLOWED` is empty;
  - no OCR engine sets `verifiedForRedaction`.
  - Any one of these three blocks every upload, so no screenshot can leave the phone or reach Groq.
- Backend files added:
  - `app/vision/schemas.py`: strict request/response, unique ids/marks, no geometry fields.
  - `app/vision/policy.py`: master switch → consent → sensitive/secure screen → candidate count → redaction report (verified, allowlisted engine, uncovered-text ratio) → JPEG checks (magic bytes, real SOF dimensions ≤ 768, ≤ 300 KB). `circle_image_refusal()`.
  - `app/vision/budget.py`: IST day (fixed +05:30 when tz data is missing). `reserve()` uses conditional UPDATEs (`escalations < cap`) for global, install and task in one transaction, rolled back if any is full. Usage tokens and published-price cost estimate in micro-USD.
  - `app/vision/provider.py`: `GroqQwenVisionProvider` (existing Groq client) and a keyless `MockVisionProvider` (first / abstain / malformed / unknown id / coordinates / timeout / 429 / network / 400). Keyless default = abstain, never invent.
  - `app/vision/service.py`: one call per reserved escalation; response must be JSON with `candidate_id` ∈ submitted ids or null; coordinates are ignored; logs carry ids/counts/reasons only.
  - `app/api/v1/vision.py`: `GET/PUT /v1/vision/consent` (grant needs `disclosure_version`) and `POST /v1/sessions/{id}/vision/select`.
- Backend files modified:
  - `llm/groq.py`: `vision_select()` with `reasoning_effort=low`, `reasoning_format=hidden`, JSON mode, `max_completion_tokens`, no retries, no failover, cooldown check. `_post_chat` now delegates to `_post_chat_data`, same behaviour.
  - `db/models.py`: `VisionConsent` and `VisionUsage` tables (created by `create_all`).
  - `core/config.py`: `vision_*` settings appended.
  - `api/v1/sessions.py`: `circle-ask` uses an image only when the same gate passes; `CircleAskRequest.redaction` added, optional.
  - `api/v1/devices.py`: device deletion also removes vision usage counters (consent cascades).
  - `main.py`: router registered.
- Phone files added (`perception/`):
  - `ScreenshotRedactor.kt`:
    - blocks with no engine, an unverified engine, OCR failure, an overlay in the frame, an invalid frame, or no candidates;
    - pixelates every OCR line and protected box (no allowlist);
    - blocks when edge-dense text-like areas are left uncovered;
    - crops around candidates and caps the long edge at 768.
  - `CloudVisionGate.kt`: consent + version, server switch, API ≥ 30, secure/sensitive, network, per-task cap. `finalCheck` re-reads consent right before sending.
  - `CloudVisionSelector.kt`:
    - Level-3 `CloudSelectionStage`, `VisionSelectProtocol` (JSON), `VisionSelectTransport`;
    - OCR text is never sent as a label; only Redactor-masked accessibility labels travel;
    - the result keeps device geometry and still needs `CandidateValidator`.
  - `net/VisionSelectHttpTransport.kt`: draws marks and encodes JPEG, stepping quality down until ≤ 300 KB, else sends nothing.
- Phone files modified:
  - `OcrEngine.verifiedForRedaction` (default false);
  - `BackendClient.visionSelectBlocking`;
  - `NativeSettings` and `SaarthiHostApiImpl`: additive Cloud Vision keys and the `applyCloudVisionConsent` channel method; voice keys untouched;
  - `SaarthiAccessibilityService`: Circle-to-Ask no longer uploads images (they were blurred by the older, insufficient helper). A pixel-needing Circle selection keeps its local explanation; accessibility-only Circle asks are unchanged.
- Flutter:
  - added `lib/core/cloud_vision_consent.dart` (store, versioned EN/TA/HI disclosure naming Groq and Qwen 3.8 27B and the redaction limits);
  - Settings has a separate Cloud Vision switch with an explicit "I agree" dialog; revoking is instant and phone-first, even offline;
  - `backend_api.updateCloudVisionConsent`, `SaarthiBridge.applyCloudVisionConsent`;
  - Smart sight wording (Settings and onboarding) now says pictures stay on the phone.
- Docs: `PRIVACY.md` (Smart sight and Cloud Vision rows replace the old Gemini row; voice rows untouched), `CONFIG.md`, `.env.example` (vision keys).
- Not done by design: guided-flow wiring (Phase 4). The old graph `vision_fallback` route is kept as is: it is unreachable because nothing sets `visual_image_bytes`, and its existing tests still pass. `/vision/select` is the supported route.
- Tests executed:
  - backend `pytest`: 355 passed (19 new in `tests/vision`).
    - One earlier full run had 1 failure in `tests/llm/test_groq_reliability.py::test_session_cost_counter_and_health_metrics_exposed`.
    - It is a pre-existing timing flake: two health calls compare `tokens_remaining` while the bucket refills.
    - The same test failed 2 of 16 runs on an export of `491caaa` and 1 of 6 runs on this code.
  - `ruff check` and `ruff format --check` (new/changed files): clean. `mypy --strict` (vision package, groq, devices): clean.
  - Android `testDebugUnitTest`: 426 tests in 72 classes, 0 failures (11 new in `CloudVisionTest`).
  - Flutter `flutter test`: 431 passed, 6 failed (5 new consent tests pass).
    - The 6 failures are `golden/screens_golden_test.dart` settings en/ta/hi × light/dark.
    - They are PRE-EXISTING: the stored goldens predate the Natural voice row added in `68ee271`, and the diff starts at that row.
    - Not re-recorded here, so frozen voice UI is not baked in by this phase.
  - `scripts/check_guide_only.sh`: OK. `scripts/check_secrets.sh`: OK.
- APK: arm64 release 19,495,464 B vs baseline 19,495,360 B (+104 B). New perception classes are stripped until wired.
- Not executed / not verified:
  - any live Groq call (all provider tests use the mock);
  - a real device;
  - real OCR/redaction quality;
  - Postgres-vs-SQLite concurrency beyond the test DB in use;
  - the Tamil/Hindi consent copy has no native-speaker review (DONE-UNVERIFIED).
- Known limitations:
  - the uncovered-text check is deliberately strict (`VISION_MAX_UNCOVERED_TEXT_RATIO=0`), so most real screens with images or dividers would be refused until it is tuned on genuine screenshots;
  - the cost estimate uses published price and the mock reports 2,048 + 12 tokens;
  - the server cannot prove the phone redacted: the attestation is defense in depth.
- Open governance item, unchanged: voice provider change `APPROVAL NOT RECORDED`.
- Commit: the commit that adds this entry ("visual intelligence phase 3").

---

## Visual intelligence Phase 4 — Guidance integration (DONE in code and tests; device behaviour DONE-UNVERIFIED)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `5cff552` (Phase 3).
- Scope: local perception wired into guidance at the existing `EscalationLadder` VISION rung. Accessibility guidance, StepResolver, ladder order, overlays and voice are unchanged.
- How it runs (`SaarthiAccessibilityService`):
  1. `Effect.RequestVision` now calls `runLocalPerception(snap)` instead of `captureVisionFallbackIfSparse`, whose output was discarded.
     - Preconditions: Smart sight ON, API ≥ 30, a current step target, a non-sensitive redacted snapshot, and no run in flight.
  2. Capture:
     - API 34+: `takeScreenshotOfWindow` on the app window, which excludes Saarthi's overlays.
     - API 30–33: a display screenshot, marked `overlayInFrame` (fail-safe: pixel evidence from it is never highlighted).
     - A secure-window error triggers the same sensitive halt as before, now via `haltForSecureScreenshot()`.
  3. Off the main thread (`Dispatchers.Default`): `LocalVisualPipeline` (OCR `null`: no verified production engine; model-free regions only) → `PerceptionCoordinator` (Level 1 StepResolver, Level 2 local, Level 3 cloud stage).
  4. Main thread: results from an old run, an old step or a stopped session are dropped. `GuidanceVisualPolicy.accept` keeps only RESOLVED Level-2/3 targets with device geometry, no rivals, and local confidence ≥ 0.55 (cloud: local evidence plus selection confidence ≥ 0.6). The target is revalidated at once against a fresh observation.
  5. Every render with no accessibility match:
     - `visualTargetForRender()` captures a fresh tree (own overlay windows excluded) and revalidates the target (same step, freshness, geometry) immediately before `showStep`.
     - Any rejection drops the target. TOO_OLD triggers a new capture instead of redrawing old pixels.
     - An accessibility match always takes precedence and clears the visual target.
- Cloud: `buildCloudStage` exists only with Cloud Vision consent and the server switch. It passes `ocrEngine = null`, so `ScreenshotRedactor` blocks (`NO_OCR_ENGINE`) and nothing is transmitted. Live transmission remains impossible until a verified OCR engine, an allowlisted redaction engine and `VISION_CLOUD_ENABLED=true` all exist.
- What this can find today, without OCR: an accessibility label StepResolver rejected (e.g. non-clickable text) when an on-device detected control shape confirms it (IoU ≥ 0.5). Unlabelled icons are never highlighted (they need OCR or a cloud pick). Thresholds are uncalibrated.
- Files added: `perception/GuidanceVisualPolicy.kt`; test `perception/GuidanceVisualPolicyTest.kt` (5 tests, SYNTHETIC).
- Files modified: `accessibility/SaarthiAccessibilityService.kt` (imports, VISION handler, render hook, perception helpers, shared secure halt); `docs/PROGRESS.md`.
- Guide-only: no taps, gestures, global actions or model coordinates. `check_guide_only.sh`: OK. `check_secrets.sh`: OK.
- Tests executed:
  - Android `testDebugUnitTest`: 431 tests in 73 classes, 0 failures (5 new).
  - Flutter: 431 passed, 6 failed. The same pre-existing settings goldens that predate the Natural voice row; not re-recorded, per owner decision.
  - Backend: 354 passed, 1 failed. `test_session_cost_counter_and_health_metrics_exposed` is the known timing flake: 3/5 passes on rerun; no backend or Dart change since `5cff552`.
- APK: arm64 release 19,511,848 B vs Phase 2 baseline 19,495,360 B (+16,488 B) and vs Phase 3 19,495,464 B (+16,384 B). Perception code is now included; no models or native libraries.
- Not verified:
  - no real device or emulator run, so screenshot capture, overlay exclusion on API 34, latency, memory and battery are unmeasured;
  - the first target device (Redmi Note 9 Pro Max, Android 12 / API 31) takes the API 30–33 path, so its pixel evidence is currently always treated as overlay-contaminated and never highlighted;
  - tap attribution and postconditions on a node-less target rely on the existing screen-change verification.
- Known limitations:
  - on API 30–33 the visual path is effectively inert (fail-safe);
  - pixel targets expire after 10 s and are re-captured;
  - layout churn (animations, counters) can drop a visual target;
  - no OCR, so text-only and icon-only targets stay unresolved locally.
- Open governance item, unchanged: voice provider change `APPROVAL NOT RECORDED`.
- Commit: the commit that adds this entry ("visual intelligence phase 4").

---

## Visual intelligence Phase 4.5 — Overlay-free screenshot capture on Android 11–13 (DONE in code and tests; device behaviour DONE-UNVERIFIED)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `03fa73c` (Phase 4). Phase 5 not started.
- Problem: on API 30–33, `takeScreenshot` captures the whole display, including Saarthi's overlay. Phase 4 therefore marked those frames `overlayInFrame` and never highlighted from them, which made the Redmi Note 9 Pro Max (Android 12) path inert.
- Approach (`perception/OverlayFreeCapture.kt`, a pure state machine with injected hooks):
  1. Every attached Saarthi overlay root (`OverlayManager.allCaptureRoots()`: bubble, step card, ring/scrim, controls, circle; all `OverlayManager` instances in the process) is set to alpha 0. Windows stay attached, so there is no relayout and no lost state.
  2. Wait until every hidden root has committed a frame (`ViewTreeObserver.registerFrameCommitCallback`, API 29+), then one more vsync (`Choreographer`) so the compositor has latched the transparent frames.
  3. Request `takeScreenshot`.
  4. On the result, verify that the same roots are attached and all still at alpha 0; otherwise the result is discarded as CONTAMINATED.
  5. Restore every root's original alpha exactly once on success, screenshot failure, exception (while hiding or requesting), commit timeout (250 ms) or watchdog timeout (700 ms).
  6. A screenshot arriving after the session finished is discarded (hardware buffer closed).
  - Only `Outcome.Clean` carries pixels. Every other outcome yields no frame, so nothing can be highlighted from it. A second capture while one is active is refused (BUSY).
- Service wiring (`SaarthiAccessibilityService.runLocalPerception`):
  - API 30–33 uses `OverlayFreeCapture`; Clean frames are processed with `overlayInFrame = false`.
  - A screenshot failure still reaches the existing secure-window halt.
  - At most 3 overlay-free captures per guidance step bound visible transparency.
  - The API 34+ `takeScreenshotOfWindow` path is unchanged.
  - Phase 1/4 freshness revalidation before every draw is unchanged.
- No main-thread blocking: callbacks, frame commits, vsync and timers only; no sleeps.
- Guide-only unaffected: no taps, gestures, global actions or model coordinates. `check_guide_only.sh`: OK; `check_secrets.sh`: OK.
- Lint: running `:app:lintDebug` exposed NewApi errors in the screenshot code added in Phase 4 (lint could not see the API-30 guard inside `PixelFrame.screenshotsSupported`), plus one WrongConstant. Fixed here: an explicit `SDK_INT < R` guard, `@RequiresApi(R)` on the capture helper, and `ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR` instead of `-1`. One lint error remains, pre-existing and untouched: `GestureBackNavigation` in `launcher/LauncherActivity.kt`.
- Files added:
  - `perception/OverlayFreeCapture.kt`;
  - `overlay/OverlayCaptureSupport.kt` (`ViewCaptureRoot`, `AndroidCaptureScheduler`; below API 29 no commit signal is reported, so capture times out and fails closed);
  - test `perception/OverlayFreeCaptureTest.kt` (11 tests).
- Files modified:
  - `overlay/OverlayManager.kt` (additive: process-wide instance registry, `captureRoots()`, `allCaptureRoots()`);
  - `accessibility/SaarthiAccessibilityService.kt`;
  - `docs/PROGRESS.md`.
- Tests executed:
  - Android `testDebugUnitTest`: 442 tests in 74 classes, 0 failures (11 new);
  - `:app:lintDebug`: 1 error (pre-existing, above);
  - arm64 release build OK.
  - Flutter and backend not re-run: no Dart or Python change.
- APK: arm64 release 19,528,232 B; +16,384 B vs Phase 4 (19,511,848 B); +32,872 B vs the original baseline (19,495,360 B).
- Not verified on a device (DONE-UNVERIFIED), the main residual risk:
  - that an alpha-0 overlay frame committed plus one vsync is always what `takeScreenshot` composes on the Redmi / MIUI;
  - actual flicker duration (expected: a few frames plus screenshot latency);
  - taps on Saarthi's card/controls during the transparent window (the windows stay touchable and such a tap may be swallowed).
  - The post-capture check verifies Saarthi's own state, not the pixels.
- Known limitations: brief overlay transparency during capture; at most 3 captures per step; OCR still absent (no verified engine), so what can be found is unchanged from Phase 4; cloud transmission still impossible.
- Open governance item, unchanged: voice provider change `APPROVAL NOT RECORDED`.
- Commit: the commit that adds this entry ("overlay-free capture").

---

## Visual intelligence Phase 5 (part 1) — Evaluation tooling 5a, 5b, 5d (DONE in code and tests; no figures measured)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `3ad7e01`. Started on the owner's instruction ("STAR IMPLEMENTING") after the master roadmap was shared.
- Scope: tooling only. No production code changed; nothing new ships in the APK (all Kotlin is under `src/test`).
- Not done, pending owner decisions (roadmap §5.5): 5c debug-only capture tool and stage timings (stores genuine screenshots in app-private storage); 5e offline OmniParser pre-labelling.
- 5a — dataset protocol and manifest:
  - `eval/perception/README.md`: consent, test accounts, exclusions, storage outside Git, labelling, review, deletion, reporting rules.
  - `eval/perception/manifest.schema.json` (documentation) and `eval/perception/validate_manifest.py` (stdlib, enforcing).
  - The validator refuses a GENUINE image inside the repository, a manifest with GENUINE items inside the repository, non-PNG images, and GENUINE items without a completed review. It prints item ids and rules only, never label text.
  - `eval/perception/synthetic/manifest.json`: 2 SYNTHETIC items drawn in code (no image files).
  - Tests: `backend/tests/eval_perception/test_validate_manifest.py` (15).
- 5b — harness (`mobile/android/app/src/test/kotlin/ai/saarthi/perception/eval/`):
  - `PerceptionMetrics`: one-to-one IoU matching (precision/recall), CER/WER over code points, grounding outcomes (correct, wrong highlight, missed, abstained correctly, false highlight) and rates, percentiles.
  - `PerceptionEval`: reads a manifest, runs the production `HeuristicRegionProposer` with OCR absent (as on the phone), and writes `metrics.json`: region P/R overall, recall by kind and by accessibility node present/absent, JVM detector time. OCR CER/WER and grounding are written as NOT MEASURED.
  - `PngImages`: PNG via reflection, because android.jar lacks `javax.imageio` at compile time.
  - `PerceptionEvalTest`: the genuine run happens only when `SAARTHI_PERCEPTION_EVAL_DIR` names a folder outside the repository; `metrics.json` is written there. Synthetic and temporary-PNG tests always run.
  - Tests: `PerceptionMetricsTest` (7), `PerceptionEvalTest` (5, of which 1 skipped without the variable).
- 5d — docs: `docs/DEVICE_CHECKS.md` §8 D-39 … D-47; `docs/evals/PERCEPTION_EVAL.md` template, every cell NOT MEASURED.
- Tests executed:
  - Android `testDebugUnitTest`: 454 tests in 76 classes, 0 failures, 1 skipped (the genuine-data test; 12 new).
  - Backend: `tests/eval_perception` 15 passed; `ruff` and `mypy` clean on the new Python. Full backend suite not re-run (no `app/` change).
  - Flutter not re-run (no Dart change).
  - `check_guide_only.sh`: OK. `check_secrets.sh`: OK.
- No accuracy, latency, memory, battery or installed-size figure exists yet. They need the owner's genuine dataset and device time.
- Open governance item, unchanged: voice provider change `APPROVAL NOT RECORDED`.
- Commit: the commit that adds this entry ("phase 5 evaluation tooling").

## Visual intelligence Phase 5 (part 2) — Evaluation tooling 5c, 5e (DONE in code and tests; device behaviour DONE-UNVERIFIED; no figures measured)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `81166a9`. Owner instruction: "build fully complete till the end". Roadmap §5.5 resolved with the recommended options: debug-only capture tool storing genuine screenshots in app-private storage; stage timings debug-only; 5e included, developer machine only.
- 5c — production code (small, inert in release):
  - `perception/PerceptionStageTimings.kt`: timing record and `PerceptionDiagnostics.timingSink` (null by default; only the debug tool sets it).
  - `LocalVisualPipeline`: `Analysis` carries `ocrNs`, `detectorNs`, `fusionNs` (0 for OCR and detector on a reused frame). Injectable clock.
  - `OverlayFreeCapture`: `lastTransparentNs` (hide to restore). Injectable clock.
  - `SaarthiAccessibilityService`: capture branch extracted into `captureCleanScreen` + `appWindowIdFor`, shared by guidance and the debug tool, behaviour unchanged. `runLocalPerception` emits timings only when `isDebuggable()` and a sink is installed. New `capturePerceptionFrameForDebug`: debuggable builds only; refuses no snapshot, sensitive screens, secure windows and a busy capture; returns the bitmap and a `Redactor`-masked snapshot.
- 5c — debug source set: `debug/PerceptionCaptureRecorder.kt`, registered in `src/debug/AndroidManifest.xml`. Actions `PERCEPTION_CAPTURE` (PNG + masked snapshot JSON + draft manifest item), `PERCEPTION_TIMINGS_ON` / `_OFF` (`timings.jsonl`), `PERCEPTION_CLEAR`. Output in app-private `files/perception_eval/`. Usage in `eval/perception/README.md` §2.
- 5c — release guard: `verifyNoTeachModeInRelease` also forbids `PerceptionCaptureRecorder` and `PERCEPTION_CAPTURE` in main/release sources.
- 5e — `eval/perception/prelabel_omniparser.py`: adds OmniParser `icon_detect_v3` proposals that do not overlap existing controls (IoU > 0.10), drops any `review`, refuses non-v3 weights and dataset folders inside the repository, no download, no `trust_remote_code`, torch imported only at run time (not a project dependency). Real-weights input/output handling is UNVERIFIED.
- Tests executed:
  - Android `testDebugUnitTest`: 462 test cases, 0 failures (new: `PerceptionTimingTest` 4, `PerceptionCaptureRecorderTest` 3). `verifyNoTeachModeInRelease` OK.
  - `lintDebug`: only the pre-existing `GestureBackNavigation` error in `LauncherActivity`; no new errors.
  - Backend `tests/eval_perception`: 20 passed (5 new); `ruff` and `mypy` clean.
  - `check_guide_only.sh`: OK. `check_secrets.sh`: OK.
- Release proof (arm64, `flutter build apk --release --split-per-abi --target-platform android-arm64`):
  - Size: 20,326,813 B with this change, and 20,326,813 B for `81166a9` built in a temporary worktree with the same toolchain. Delta 0 B.
  - The earlier figure 19,528,232 B (Phase 4.5) is not comparable: the mobile main sources are identical between `843daf0` and `81166a9`, so the +798,581 B is toolchain drift, not code.
  - The release dex and manifest contain none of: `SaarthiPerceptionEval`, `saarthi.perception_capture.v1`, `perception_eval`, `PERCEPTION_CAPTURE`, `not_debuggable`, `ai.saarthi.debug`. R8 removes the unused debug entry point.
- Not done (needs the owner, a device or data): genuine dataset capture, labelling and review; D-39 … D-47 on the Redmi; latency, memory, battery and installed-size figures; OCR decision D1/D16; calibration; cloud activation and legal review; native-speaker review.
- Commit: the commit that adds this entry ("phase 5 evaluation tooling 5c, 5e").

## Maintenance — Launcher back handling, Android lint in CI (DONE in code and tests; device behaviour DONE-UNVERIFIED)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `b913c18`. Owner shared the "Next-Generation Visual Intelligence & Product Excellence Roadmap" and asked to verify, implement what improves on the current state, and optimise.
- Verification against the roadmap's code-level requirements (already present before this change):
  - guide-only gate (`check_guide_only.sh`, CI);
  - freshness rejection (`StaleReason`: app, rotation, window, IME, screen, scroll, layout, age, overlay contamination);
  - postcondition verification (`resolve/PostconditionEvaluator`, `PathVerifier`);
  - cloud candidate-ID-only selection: unknown IDs and malformed replies rejected, coordinates ignored, screen text wrapped as untrusted data, no retries, caps, consent off by default (`backend/app/vision/`, `tests/vision/`);
  - CI runs backend lint/type/tests, secrets and guide-only gates, Android unit tests, the release guard and Flutter tests.
- Implemented (Workstream F items that need no owner decision):
  - `LauncherActivity`: back on the HOME surface stays a no-op. Android 13+ uses a registered `OnBackInvokedCallback` (works with predictive back); Android 8–12 keeps the legacy override with a scoped `@SuppressLint("GestureBackNavigation")`. This removes the long-standing lint error.
  - CI: `:app:lintDebug` added to the Android job, now that lint has no errors.
- Tests executed:
  - Android: `lintDebug` exit 0 (no errors); `testDebugUnitTest` 461 test cases, 0 failures; `verifyNoTeachModeInRelease` OK.
  - Backend full suite: 377 passed (the token-refill flake did not reproduce in this run).
  - Flutter: `flutter analyze` no issues; `flutter test` 401 passed, 36 failed, all in `test/golden/screens_golden_test.dart`. No Dart change since Phase 4.5 (6 golden failures then), so the increase is Flutter SDK rendering drift; goldens not re-recorded (roadmap: separate voice-related change).
  - `check_guide_only.sh`: OK. `check_secrets.sh`: OK.
- Not verified on a device: back gesture on the launcher (Android 13+ predictive back and Android 8–12).
- Roadmap items not implemented, because the roadmap requires an owner decision, data or a device first: OCR engine choice (A), threshold calibration (B), learned detector (C), device validation (D), cloud activation (E), user studies and native-speaker review (F), golden re-recording.


---

## Visual intelligence P1 — PP-OCRv5 provenance, licence review, and conversion tooling (DONE; real weight conversion on developer machine with Paddle/PNNX pending)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `f990e65`.
- Summary:
  - Added [docs/ocr/LICENCE_REVIEW.md](docs/ocr/LICENCE_REVIEW.md) documenting full verified licence texts and redistribution terms for Tencent NCNN `20261020` (`BSD-3-Clause` + embedded `zlib`/`BSD-2-Clause` headers, SHA-256 `62a9edb493ceb42a5c9cbf2d3a79b3f44bff06c625134ffb64d183dcc42c25fc`), PP-OCRv5 mobile models & dictionaries (`PaddleOCR` / `PaddleX` `Apache-2.0`), AndroidX WorkManager (`Apache-2.0`), ONNX Runtime fallback (`MIT`, not bundled), and P5 detector/dataset exclusion of AGPL (`PP-PicoDet` `Apache-2.0`, AitW/AndroidControl `Apache-2.0`, Rico `CC-BY-4.0`).
  - Added developer-only [tools/ocr/convert_ppocrv5.py](tools/ocr/convert_ppocrv5.py) downloading canonical `paddle3.0.0` inference tars (`PP-OCRv5_mobile_det`, `en_PP-OCRv5_mobile_rec`, `ta_PP-OCRv5_mobile_rec`, `devanagari_PP-OCRv5_mobile_rec`), extracting dictionaries from `inference.yml`, exporting ONNX (`paddle2onnx`), converting to NCNN (`pnnx` FP32/FP16 + optional `ncnn2int8`) without overwriting originals, checking ONNX/NCNN CER parity, and generating `ocr_models.manifest.json` using owner-configured `--model-base-url` (HTTPS enforced, never hardcoded).
  - Added unit tests in [backend/tests/tools/test_convert_ppocrv5.py](backend/tests/tools/test_convert_ppocrv5.py).
- Verification:
  - `ruff check tools/ocr backend/tests/tools`: clean.
  - `mypy --strict tools/ocr`: clean (2 source files).
  - `pytest backend/tests/tools/test_convert_ppocrv5.py -q`: 6 passed.
  - `scripts/check_guide_only.sh`: OK; `scripts/check_secrets.sh`: OK.
- Not verified here: live `paddlepaddle`/`paddle2onnx`/`pnnx` execution against real weights (developer machine conversion toolchain).

---

## Visual intelligence P2 — On-device PP-OCRv5 engine (NCNN), model store, pipeline wiring (DONE-UNVERIFIED on device)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `875af38`.
- Summary:
  - Native: `src/main/cpp/` JNI bridge (`libsaarthi_ocr.so`) linked against Tencent NCNN `20261020` Android prebuilt (CPU only, Vulkan off), downloaded by Gradle task `ensureNcnnPrebuilt` with SHA-256 pinning. Flags `-Os`, `-fvisibility=hidden`, `-fno-rtti`, `-fno-exceptions`, `--gc-sections`, `--exclude-libs,ALL`, `--strip-all`.
  - Kotlin package `ai.saarthi.perception.ocr`: `PpOcrV5Engine : OcrEngine` (single `saarthi-ocr` worker thread, 1 inference thread, 1,500 ms per-frame budget, cancellation, late results for an older observation dropped, `verifiedForRedaction = false`), `DbPostProcessor` (thresh 0.3, box 0.6, unclip 1.5, min 3 px, max 100 boxes, top-to-bottom/left-to-right), `CropPreprocessor` (long side ≤ 960 stride 32; crops height 48, width ≤ 320, rotate when h > 1.5 w; reused scratch buffer), `CtcDecoder` (greedy, mean max-prob, drop < 0.5), `OcrScriptRouter` (ta → Tamil, hi → Devanagari, else Latin; Indic languages also keep Latin; LRU of 2 recognisers).
  - Script routing deviation: script cannot be read from pixels before recognition, so a crop goes to the primary recogniser first and to the second loaded recogniser when confidence is below 0.85; the higher-confidence decode wins and `ScriptDetector` tags the line.
  - `OcrModelStore` + `OcrModelDownloadWorker`: downloads only with Smart Sight on and a configured `ocrModelBaseUrl` (Gradle property `saarthi.ocrModelBaseUrl`, empty by default ⇒ OCR unavailable), HTTPS only, no query parameters, Wi-Fi-only default; `noBackupFilesDir/ocr/<version>/`, temp → SHA-256 + byte-count verify → atomic rename; body larger than the manifest size rejected; consent revoked mid-download installs nothing; old versions removed; consent revoke cancels the WorkManager job and deletes all models.
  - Wiring: `LocalVisualPipeline(ocr = PpOcrV5Engine)` with expected scripts from the app language; `onTrimMemory(RUNNING_LOW+)` and Smart Sight off release native models. With no models the engine returns `MODEL_NOT_AVAILABLE` and guidance stays accessibility + heuristic visual (no behaviour change).
  - `OcrLine` / `OcrResult.Success` carry the exact frame's `ObservationId`.
- Verification:
  - Android `:app:testDebugUnitTest` 480 tests, 0 failures, 1 skipped (pre-existing eval-dataset skip). New OCR suites: router 2, CTC 3, DB post-processing 2, crop/rotation 3, model store 6 (checksum mismatch, partial, oversize, consent revoked mid-download, revoke deletes, offline/unconfigured/HTTPS), engine 3 (end-to-end with fake native backend, timeout and JNI failure degrade in the pipeline, missing models and stale observation dropped).
  - `:app:lintDebug` 0 errors; `:app:verifyNoTeachModeInRelease` OK; `:app:compileDebugAndroidTestKotlin` OK.
  - Instrumented `PpOcrV5InstrumentedTest`: NOT RUN (no device or emulator attached; it also needs converted models).
  - `check_guide_only.sh` OK; `check_secrets.sh` OK.
  - Release size (same toolchain, `flutter build apk --release --split-per-abi --target-platform android-arm64`): baseline 20,326,813 B → 25,761,217 B (+5,434,404 B). `lib/arm64-v8a/libsaarthi_ocr.so` 5,323,312 B, stripped (no `.symtab`/`.debug_*`), only `Java_*` entry points exported. No model files in the APK. Within the +15 MB ceiling; above the +3 MB target. The size is NCNN's full layer set (`.text` 4.77 MB); a layer-whitelisted NCNN build is the remaining lever and needs the converted models' layer list to be verified first (P3).
- Not verified: OCR accuracy and latency on real models and a device (NOT MEASURED).

---

## Visual intelligence P3 — OCR optimisation (DONE; variant measurements NOT MEASURED)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `6604d2b`.
- Summary:
  - `tools/ocr/convert_ppocrv5.py`: default variants now FP32 + FP16. New `select_shipped_variant`: ships the smallest variant whose CER is within 1.0 pp of FP32 on the reviewed set (`--cer-report {variant: CER}`); without that evidence it ships FP16 and records "INT8 not adopted: no accuracy evidence". Writes `variant_report.json` (bytes per variant, CER, shipped variant, reason). The manifest points at the selected variant.
  - Native: each NCNN net now owns an `UnlockedPoolAllocator` (blobs) and a `PoolAllocator` (workspace), so inference memory is reused across frames; pools are cleared on release. The RGB conversion buffer was already reused per net.
  - `OcrNativeBackend.createNet` default `numThreads` 2 → 1, to match the single inference thread.
  - Already in place and covered by tests: crop scratch buffer reuse (`CropPreprocessorTest`), and OCR skipped on an unchanged frame (`LocalVisualPipelineTest.unchangedFrameIsNotReprocessed`, `PerceptionTimingTest`).
  - Ruff fixes on the P1 tool under `backend/` config (line length, `zip(strict=True)`), plus `ruff format`.
- Verification:
  - Tools: `ruff check` and `ruff format --check` clean; `mypy --strict tools/ocr` clean; `pytest backend/tests/tools` 9 passed (3 new variant-selection tests).
  - Android: `testDebugUnitTest` 480 tests, 0 failures, 1 skipped (pre-existing); `lintDebug` 0 errors; `verifyNoTeachModeInRelease` OK. `check_guide_only.sh` OK; `check_secrets.sh` OK.
  - Release, same toolchain (`flutter build apk --release --split-per-abi --target-platform android-arm,android-arm64`):
    - arm64-v8a APK 25,763,521 B (baseline 20,326,813 B → +5,436,708 B); `libsaarthi_ocr.so` 5,325,616 B.
    - armeabi-v7a APK 20,684,393 B (no baseline measured for this ABI); `libsaarthi_ocr.so` 2,671,312 B.
    - No model files inside either APK.
- NOT MEASURED: FP32/FP16/INT8 model sizes, latency and CER. They need the converted models (run the converter on a developer machine) and a reviewed eval set. Size target +3 MB arm64 still missed (ceiling +15 MB met); a layer-whitelisted NCNN build is the remaining lever and needs the converted models' layer list.

---

## Visual intelligence P4 — Fusion with OCR (DONE; thresholds uncalibrated)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `2b9b6e7`.
- Summary:
  - `PerceptionThresholds` (new): one data class for every perception threshold (resolve min, rival margin, same-target IoU, agreement bonus, uncovered-text match, OCR attach IoU, visual attach/drop IoU, NMS IoU, OCR min confidence, freshness max age). Defaults equal the former constants; range-validated. `EvidenceFuser.fuse` and `ConfidenceEvaluator.evaluate` take it as a parameter. JSON loading and calibration follow in P6.
  - `EvidenceFuser`: an OCR line attaches to an accessibility candidate, else to a free visual region, when IoU ≥ 0.3 or its centre lies inside (innermost wins); before, containment ≥ 0.6. Unattached lines stay as `TEXT_ONLY` candidates, used only for the uncovered-text check. `VisualRegion.source` carries `LOCAL_VISION` (heuristic) or the new `LOCAL_LEARNED_DETECTOR` into provenance; any other source is rejected.
  - `PerceptionCandidate.isHighlightable`: true only with accessibility, heuristic-visual or learned-detector evidence. OCR alone never authorises a highlight: `ConfidenceEvaluator` only ranks highlightable candidates, `CloudVisionSelector` only submits highlightable ones, and `GuidanceVisualPolicy` rejects a non-highlightable target with `OCR_ONLY` at every level.
  - `ConfidenceEvaluator`: new uncovered-text abstain (`abstain:uncovered_text`) when an OCR line with confidence ≥ OCR min confidence matches the target (≥ 0.75) but sits on no highlightable candidate. Close-rival margin and the other thresholds now come from `PerceptionThresholds`.
  - `LabelNormalizer` (new): script-aware comparison on top of `StepResolver.normalizeForLocaleMatch` (zero-width strip, NFKC→NFC, Latin case-fold). Tamil and Devanagari digits unified to ASCII; Devanagari nukta dropped and chandrabindu folded to anusvara; Tamil ஶ folded to ஸ; final NFC so split Tamil vowel signs equal precomposed ones.
  - `FreshnessPolicy` treats learned-detector evidence as pixel evidence (overlay contamination check).
- Behaviour change (required by P4): text found only by OCR no longer resolves a target. Five existing `FusionAndConfidenceTest` cases were updated to the new contract (labels now sit on visual regions; "button vs same text elsewhere" now abstains with `uncovered_text`).
- Verification:
  - Android `testDebugUnitTest` 496 tests, 0 failures, 1 skipped (pre-existing). New `OcrFusionTest` 16 cases: agreement, conflict, OCR-only, a11y-only, uncovered text, rival tie, IoU/centre attach, learned-detector provenance, invalid region source, thresholds from config, default thresholds equal former constants, range check, Tamil and Hindi normalisation, Latin case-fold and mixed script, draw policy rejects OCR-only (local and cloud).
  - `lintDebug` 0 errors; `verifyNoTeachModeInRelease` OK; `check_guide_only.sh` OK; `check_secrets.sh` OK.
- NOT MEASURED: effect on recall and false-highlight rate (needs the reviewed dataset; P6/P7).

---

## Visual intelligence P5 — Learned UI detector, feature-flagged OFF (BUILT-OFF)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `c91a160`.
- Summary:
  - Licence filter: AGPL code and weights (Ultralytics YOLO, OmniParser `icon_detect` v1/v2) remain strictly excluded. Selected PP-PicoDet (`PaddleDetection`, Apache-2.0) on NCNN, with permissive public datasets (`android_control`, `aitw` Apache-2.0; `rico` CC-BY-4.0) + owner private set (`docs/ocr/LICENCE_REVIEW.md` §3).
  - Android: extended `VisualRegion.Kind` with `{BUTTON, ICON_BUTTON, TEXT_FIELD, CHECKBOX, TAB, MENU, OTHER}` (preserving `ICON`). Added `ai.saarthi.perception.detector`: `PerceptionFeatureFlags` (`learnedDetectorEnabled = false` by default), `PicoDetPostProcessor` (class map + NMS + frame coordinate rescale), `LearnedRegionDetector : RegionProposer` (NCNN CPU-only, returns empty immediately without loading native net when flag is OFF, releases on `onTrimMemory`), and `CompositeRegionProposer` wired into `SaarthiAccessibilityService`. `ConfidenceEvaluator` accepts `LOCAL_LEARNED_DETECTOR` as on-device pixel evidence. `OcrModelStore` only syncs detector weights when `includeLearnedDetector = true` and Smart Sight is ON.
  - Developer tooling (never shipped): `tools/detector/train_export_picodet.py` + `tools/detector/README.md` with AGPL exclusion guard, `paddle2onnx -> pnnx` FP16 NCNN export commands, and `kind="detector"` manifest builder.
  - Eval harness: added `PerceptionEval.compareProposers` comparing learned detector vs `HeuristicRegionProposer` (per-class P/R, FP count, latency, and enablement gate).
- Flag status: **OFF (`not enabled: no evidence`)** — no labelled UI dataset exists yet to satisfy the gate (`recallImproved && fpDidNotIncrease`).
- Verification:
  - Python tools: `ruff check` clean, `mypy --strict tools/detector` clean (2 files), `pytest backend/tests/tools/test_detector_export.py -q` 8 passed.
  - Android `:app:testDebugUnitTest` 501 tests (86 classes), 0 failures, 1 skipped (pre-existing). New `LearnedRegionDetectorTest`: 5 tests (flag OFF zero native calls, flag ON 7-class decode + NMS + `LOCAL_LEARNED_DETECTOR` provenance, missing models degradation, `CompositeRegionProposer`, `compareProposers` gate on synthetic frames).
  - `:app:lintDebug` 0 errors; `:app:verifyNoTeachModeInRelease` OK; `check_guide_only.sh` OK; `check_secrets.sh` OK.
- NOT MEASURED: genuine held-out P/R vs `HeuristicRegionProposer` and device detector latency (no trained weights or labelled held-out dataset).

---

## Visual intelligence P6 — Confidence calibration tooling (DONE; genuine calibration NOT MEASURED)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `04e24b9`.
- Summary:
  - Bundled `mobile/android/app/src/main/assets/perception_thresholds.json` matching every field of `PerceptionThresholds.DEFAULT` (no runtime behaviour change).
  - `PerceptionThresholds`: added `toJson`, `fromJson`, and `loadFromAssets(context)` (fails closed to `DEFAULT`). Wired `LocalVisualPipeline` and `SaarthiAccessibilityService` to pass `PerceptionThresholds` into `FreshnessPolicy`, `EvidenceFuser`, `ConfidenceEvaluator`, and `PpOcrV5Engine`.
  - Eval harness `PerceptionCalibration`: reliability curve, Expected Calibration Error (ECE), per-language and per-control-type metric splits, threshold grid sweep (`resolveMin`, `rivalMargin`) minimizing false-highlight rate under a recall floor, and `writeProposedThresholds` refusing any path inside the Git repository.
- Verification:
  - Android `:app:testDebugUnitTest` 506 tests (87 classes), 0 failures, 1 skipped (pre-existing). New `PerceptionCalibrationTest`: 5 tests (bundled JSON equals `DEFAULT`, malformed JSON throws cleanly while loader falls back, reliability curve/ECE math, sweep lowers false-highlight rate with per-language/per-control-type splits, `writeProposedThresholds` refuses in-repo path).
  - `:app:lintDebug` 0 errors; `:app:verifyNoTeachModeInRelease` OK; `check_guide_only.sh` OK; `check_secrets.sh` OK.
- NOT MEASURED: calibrated thresholds, genuine ECE, false-highlight rate, abstention rate, and per-language/control-type accuracy splits (requires reviewed dataset; thresholds remain at defaults).

---

## Visual intelligence P7 — Evaluation framework completion & read-only ADB collector (DONE; genuine dataset NOT MEASURED)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `703e5be`.
- Summary:
  - Manifest validator (`eval/perception/manifest.schema.json`, `eval/perception/validate_manifest.py`): added optional `snapshot` relative `.json` path field per item, enforcing repo-outside path rules for GENUINE items and preventing dataset-directory traversal.
  - Android eval harness (`PerceptionEval`): now computes per-script OCR CER/WER (`latin`, `tamil`, `devanagari`) from manifest `text_lines`, captures `ocr_ms_jvm` (p50/p95/mean), and runs end-to-end grounding (`PerceptionCoordinator` + `LocalVisualPipeline` + `EvidenceFuser` + `ConfidenceEvaluator` + `GuidanceVisualPolicy`) over stored redacted 5c `.snapshot.json` files. Leaves `ocr_cer_wer` / `grounding` explicitly `NOT MEASURED` when no engine or snapshot is supplied.
  - Added read-only ADB collector `tools/device/measure.ps1` (`dumpsys meminfo`, `batterystats --charged`, `gfxinfo`, and `files/perception_eval/timings.jsonl` → CSV in an explicit private folder strictly outside the repo).
  - Updated `docs/evals/PERCEPTION_EVAL.md` and `eval/perception/README.md` with measured synthetic/JVM + P3 APK figures only.
- Verification:
  - Python: `ruff check eval/perception backend/tests/eval_perception` clean; `mypy --strict eval/perception/validate_manifest.py` clean; `pytest backend/tests/eval_perception -q` 21 passed.
  - PowerShell AST check on `tools/device/measure.ps1`: valid.
  - Android `:app:testDebugUnitTest` 507 tests (87 classes), 0 failures, 1 skipped (pre-existing). `PerceptionEvalTest`: added end-to-end OCR CER/WER + `ocr_ms_jvm` + 5c snapshot coordinator grounding test.
  - `:app:lintDebug` 0 errors; `:app:verifyNoTeachModeInRelease` OK; `check_guide_only.sh` OK; `check_secrets.sh` OK.
- NOT MEASURED: genuine dataset OCR CER/WER, grounding accuracy, and live device `measure.ps1` metrics (no reviewed genuine dataset or attached device).

---

## Visual intelligence P8 — Cloud vision hardening, still OFF (BUILT-OFF)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `13df210`.
- Summary:
  - Cloud master switch, server upload, and consent defaults remain OFF; live Groq image calls remain disabled (`PpOcrV5Engine.verifiedForRedaction = false` until owner defines D16 verification criterion).
  - Android `OcrRedactionCoverage` (new): requires `engine.verifiedForRedaction == true`, `OcrResult.Success`, exact matching `ObservationId` on both `OcrResult` and every `OcrLine`, and every line `confidence >= thresholds.ocrMinConfidence`; fails closed otherwise. Masks all non-candidate OCR boxes with solid opaque fill (`0xFF000000`, never blur). Wired into `ScreenshotRedactor`.
  - Backend `backend/app/vision/service.py`: added recursive `_has_coord_key` check across top-level and nested dicts/lists; `parse_selection` now abstains (`(None, None, "coordinates_present")`) whenever any coordinate key appears instead of selecting while ignoring coordinates. `build_prompt` JSON-escapes candidate labels inside the untrusted UI block.
- Verification:
  - Backend: `ruff check app/vision tests/vision` clean; `mypy --strict app/vision` clean (6 source files); `pytest tests/vision -q` 20 passed (updated coordinate abstain expectations + new nested coord & prompt-injection tests).
  - Android `:app:testDebugUnitTest` 510 tests (88 classes), 0 failures, 1 skipped (pre-existing). New `OcrRedactionCoverageTest`: 3 tests (solid opaque fill over non-candidate boxes, fail closed on OCR timeout/stale observation/low confidence, `PpOcrV5Engine.verifiedForRedaction = false` + consent OFF -> zero upload).
  - `:app:lintDebug` 0 errors; `:app:verifyNoTeachModeInRelease` OK; `check_guide_only.sh` OK; `check_secrets.sh` OK.

---

## Visual intelligence P9 — OCR observation freshness & postcondition check (DONE)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `0f0b001`.
- Summary:
  - Surgical edits only:
    - `Evidence` (`PerceptionCandidate.kt`) now carries optional `observation: ObservationId?`; `EvidenceFuser` stamps every fused `LOCAL_OCR` evidence entry with its `OcrLine.observationId` and drops any `OcrLine` whose `observationId` does not match the fusion observation.
    - `LocalVisualPipeline.runOcr`: drops all lines (or mismatched lines) when `OcrResult.Success.observationId` differs from `frame.observation`.
    - `FreshnessPolicy.check`: validates every `LOCAL_OCR` evidence `observation` against `current` and `nowMs` (including overlay contamination), ensuring stale OCR evidence rejects the candidate.
- Verification:
  - Android `:app:testDebugUnitTest` 511 tests (88 classes), 0 failures, 1 skipped (pre-existing). `FreshnessAndValidationTest` 11 passed (added regression test: stale OCR evidence fails `FreshnessPolicy.check` and is dropped by `EvidenceFuser` so it never upgrades an unlabelled node); `PathVerifierTest` 11 passed; all postcondition tests in suite passed.
  - `:app:lintDebug` 0 errors; `:app:verifyNoTeachModeInRelease` OK; `check_guide_only.sh` OK; `check_secrets.sh` OK.

---

## Visual intelligence P10 — Real-device optimisation and validation kit (DONE-UNVERIFIED)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `caf012d`.
- Device check: `adb devices` returned 0 attached devices/emulators; no live device runs were possible and no results were fabricated.
- Summary:
  - Added OCR device checks `D-48..D-53` to [docs/DEVICE_CHECKS.md](docs/DEVICE_CHECKS.md) §8 (first-download SHA-256 flow, offline airplane-mode OCR, OCR latency p50/p95, memory peak + `onTrimMemory`, 10-session thermal/battery + `gfxinfo`, and revoke/delete model cleanup).
  - Updated [docs/evals/PERCEPTION_EVAL.md](docs/evals/PERCEPTION_EVAL.md) §4 with `D-48..D-53` marked `NOT MEASURED (DONE-UNVERIFIED — no physical device connected)`.
- Verification:
  - `tools/device/measure.ps1` PowerShell AST valid; `check_guide_only.sh` OK; `check_secrets.sh` OK.
- NOT MEASURED / DONE-UNVERIFIED: `D-39..D-53`, live OCR p50/p95, device PSS memory, battery, and thermal stability (awaiting physical Android test device + converted models).

---

## Visual intelligence P11 — Multilingual UX for on-device OCR models (DONE)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `a88ef3e`.
- Voice invariant preserved: zero changes to voice strings, STT/TTS providers, defaults, or voice dependencies.
- Summary:
  - Android string resources: added EN/TA/HI strings (`res/values/strings.xml`, `res/values-ta/strings.xml`, `res/values-hi/strings.xml`) for OCR model download prompt (model size, Wi-Fi-only option, "Your screen never leaves your phone"), progress/ready/failed/unconfigured status, and model deletion. Every TA/HI entry carries `<!-- NEEDS NATIVE REVIEW -->`.
  - Native settings & MethodChannel bridge: added `ocrWifiOnly` (default `true`) to `NativeSettings`, plus `getOcrModelStatus`, `downloadOcrModels`, `deleteOcrModels`, and `setOcrWifiOnly` handlers in `SaarthiHostApiImpl`. Turning Smart Sight OFF cancels WorkManager jobs and deletes `noBackupFilesDir/ocr/`.
  - Flutter UI & bridge: added `OcrModelsCopy` (EN/TA/HI with `// NEEDS NATIVE REVIEW` markers), `OcrModelStatus` + bridge methods in `saarthi_bridge.dart`, and the on-device OCR models card in `PreferencesScreen` directly below Smart Sight (separate from Cloud Vision and voice controls).
- Verification:
  - Flutter: `flutter analyze` 0 issues; `flutter test test/ocr_models_settings_test.dart test/settings_screen_test.dart test/cloud_vision_consent_test.dart` -> 15 passed.
  - Android: `:app:testDebugUnitTest` 513 tests (89 classes), 0 failures, 1 skipped (pre-existing). New `OcrSettingsTest`: 2 tests (`ocrWifiOnly` defaults true while Smart Sight defaults false; revoke deletes downloaded model dir).
  - `:app:lintDebug` 0 errors; `:app:verifyNoTeachModeInRelease` OK; `check_guide_only.sh` OK; `check_secrets.sh` OK.

---

## Visual intelligence P12 — User-testing protocol and consent kit (DONE; zero studies run)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `526dc5d`.
- Summary:
  - Added [docs/ux/USER_TEST_PROTOCOL.md](docs/ux/USER_TEST_PROTOCOL.md): informed consent script in EN, TA (`<!-- NEEDS NATIVE REVIEW -->`), and HI (`<!-- NEEDS NATIVE REVIEW -->`), strict test-device/test-account rules (no banking/UPI/personal accounts), 6 task scenarios (`T1`–`T6`), per-task metrics sheet (`completion`, `time_sec`, `clarifications`, `recovery`, `confidence_1_to_5`), and stop/revoke/cleanup steps.
  - Documentation only; zero participant studies have been run or claimed.
- Verification:
  - `check_guide_only.sh` OK; `check_secrets.sh` OK.

---

## Visual intelligence P13 — Maintenance & final roadmap updates (DONE)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `0ed3aef`.
- Token-refill flake:
  - Before fix (`50×` `test_session_cost_counter_and_health_metrics_exposed` in [backend/tests/llm/test_groq_reliability.py](backend/tests/llm/test_groq_reliability.py)): `33` passed, `17` failed on line 235 (`tokens_remaining` ticked up by 1 token when `time.monotonic()` elapsed across millisecond boundaries between `/v1/health/ready` and `/v1/health`).
  - Fix: added injectable `clock: Callable[[], float] = time.monotonic` on `_ModelBucket` and `GroqLLMClient` in [backend/app/llm/groq.py](backend/app/llm/groq.py) and froze `clock=lambda: 1000.0` in `test_session_cost_counter_and_health_metrics_exposed`.
  - After fix (`50×`): `50` passed, `0` failed.
- Pre-existing lint/type cleanup: fixed E501 lines in `backend/app/api/v1/demo.py`, `backend/tests/nav/test_app_map.py`, `eval/perception/validate_manifest.py`, and `tools/detector/train_export_picodet.py`, and `no-any-return` in `backend/app/nav/app_map.py`.
- Legacy vision code audit:
  - Deleted dead no-op `captureVisionFallbackIfSparse` + `visionCaptureAttemptedForSig` from [SaarthiAccessibilityService.kt](mobile/android/app/src/main/kotlin/ai/saarthi/accessibility/SaarthiAccessibilityService.kt) (only captured and blurred a bitmap on legacy sparse trees and recycled it without uploading anywhere).
  - Kept actively called/tested paths: `VisionFallbackHelper` (`isSecureScreenshotError` called in `runLocalPerception` / `capturePerceptionFrameForDebug`; tested by `VisionFallbackTest` and `LegacyRedactionTest`), `startCircleToAsk` (invoked from orb/MethodChannel), and `backend/app/agent/nodes/vision_fallback.py` (tested by `test_vision_fallback.py`, `test_final_e2e.py`, `test_invariants_v4.py`).
- Flutter goldens: NOT re-recorded (frozen per owner instruction); exact failure count & cause verified in final run below.
- Roadmap: updated [docs/SAARTHI_VISUAL_INTELLIGENCE_MASTER_ROADMAP.md](docs/SAARTHI_VISUAL_INTELLIGENCE_MASTER_ROADMAP.md) (D1 = `PP-OCRv5 mobile (det + en/ta/devanagari rec) on NCNN, on-device, models downloaded per language with SHA-256 verification`, D16 TODO, P1–P13 statuses).
- Verification:
  - Backend: `ruff check .` clean, `mypy --strict app` clean (107 files), `pytest -q` 396 passed.
  - Android `:app:testDebugUnitTest` 513 tests (89 classes), 0 failures, 1 skipped (pre-existing); `:app:lintDebug` 0 errors; `:app:verifyNoTeachModeInRelease` OK.
  - `check_guide_only.sh` OK; `check_secrets.sh` OK.

---

## Device activation A0–A1 — Preflight and first real-device baseline (DONE; 0/6 journeys complete)
- Date: 2026-12-09. Branch `voice-upgrade`, on top of `54227d9`.
- Device: Redmi Note 9 Pro Max, Android 12 / SDK 31, MIUI 13 (`V13.0.1.0.SJXINXM`), arm64, 7.4 GB RAM, 3.3 GB free.
- Toolchain: Flutter 3.38.3, Android Studio JBR 21 (not 17; builds and tests pass), NDK 27/28, CMake 3.22.1, Python 3.12.
- Baseline suites: `check_guide_only.sh` OK, `check_secrets.sh` OK, `:app:testDebugUnitTest` 513 tests / 0 failures / 1 skipped, `flutter test` 434 passed / 6 failed (the six `settings_{en,ta,hi}_{light,dark}` goldens, ~4.1% pixel diff, goldens frozen per owner). Backend `pytest` first run: 337 passed + 59 setup errors from a Windows temp-dir ACL (`PermissionError` on `pytest-of-Nihil`), not code.
- Build fix (local only): Gradle's JVM download of the NCNN prebuilt timed out (`ConnectException`); the zip was fetched with curl into `~/.gradle/saarthi-cache/` and matched the pinned SHA-256 `62a9edb4…25fc`.
- Owner decisions recorded: `docs/decisions.md` D12 (Sarvam STT, Sarvam TTS, ElevenLabs TTS, ElevenLabs Scribe STT fallback); roadmap D14 closed.
- Baseline: [docs/evals/device_runs/baseline_2026-12-09.md](evals/device_runs/baseline_2026-12-09.md). 0 / 6 journeys completed; eight root causes listed there (J1 device shortcut pre-empts the Wi-Fi recipe, English shortcut text, MIUI "WLAN" label, correct tap treated as unknown screen, selected-tab step never verifies, Tamil live text in English, truncated Tamil controls, card covering the target).

---

## Device activation A1.1 — J1 "Turn on Wi-Fi" fixed on the Redmi (English COMPLETE; ta / hi need clean re-runs)
- Date: 2026-12-10. Branch `voice-upgrade`.
- Commits: `ad516d6` (Settings on/off requests use the local recipe; shortcut localized; MIUI "WLAN"), `6c5e54e` (Preparing banner hidden before Confirm), `d644a11` (method-channel maps converted recursively: authored steps had been running without `pre` / `post` on the phone, and goals fell back to package-only), `6d24fc3` (Settings `FallbackHome` is not a launcher), `d82ebe6` (checkbox-style switches count as switches).
- Trust the code over the plan: the baseline's "correct tap treated as unknown screen" (root cause 4) was the bridge bug in `d644a11`, not the verifier.
- Device result: [docs/evals/device_runs/j1_2026-12-10.md](evals/device_runs/j1_2026-12-10.md). J1-en COMPLETE (goal verified on the phone, `wifi_on=1`). J1-ta and J1-hi reached COMPLETED but are not counted: the input log shows touches the tester did not send.
- Tests: new `test_plan_state_change.py` (4), `BridgeJsonTest` (2), `LauncherPackagesTest` (1), `MiuiWifiReplayTest` (2). Android `:app:testDebugUnitTest` 518 tests, 0 failures, 1 skipped. `confirm_test.dart` + `chat_screen_test.dart` 25 passed. Full backend `pytest` re-run still to do.
- Guards: `check_guide_only.sh` OK, `check_secrets.sh` OK.

---

## Phase 1b Part A: slimmer guidance overlay (code DONE-UNVERIFIED on device)
- Date: 2026-12-10. Branch `voice-upgrade`.
- Commits:
  - `1299b1d` A8: the card title names the highlighted control in the app language (`CardText`), and the reason line fits the control type.
  - `cea4ddf` A2–A5, A10/D-01:
    - Compact controls: "2 / 4", Help, Stop and More in one 48 dp row. Pause, Repeat and Slower sit behind More.
    - Card: one instruction. No "Speaking…" text (the icon pulses) and no language pill. The hint and reason line show only after Repeat or Help. The card shrinks to one line after speech.
    - Placement: away from the target, with the rows above and below kept clear.
    - `OverlayBudget` (proposed 15% height budget).
  - `4b8cc6f` A7: the diagonal card-to-target line is replaced by a stub of at most 20 dp (`ConnectorStub`).
  - `63aeb82` A6: a TalkBack-labelled "Move" control in the More row.
- Tests: `CardTextTest`, `CompactGuidanceTest`, `ConnectorStubTest`. Android `:app:testDebugUnitTest` 532 tests, 0 failures.
- Guards: `check_guide_only.sh` OK, `check_secrets.sh` OK.
- Not done yet:
  - A1 coverage measurement (`overlay_budget_<date>.md`): NOT MEASURED. The phone was in use by someone else, so no device capture was taken.
  - A9 spotlight and D-03 large-font checks on the device.
  - Part B (already-done detection, celebration) and Part C device runs.

## Phase 1b Part B: celebration (code DONE-UNVERIFIED on device)
- Date: 2026-12-10. Commit `47546d3`.
- B2:
  - Confetti in a full-screen non-touchable window, with a small touchable panel: smile, one line, "Show me how again" and Done.
  - Auto-dismiss after 8 s. Reduced motion shows static confetti. Light and dark themes are supported. TalkBack announces the line once.
  - Not shown on a sensitive app.
- Text: 3 lines per language for already-done and for you-did-it (ta/hi NEEDS NATIVE REVIEW). The backend warms the same lines at startup (`startup_lines`), and `test_celebration_lines.py` keeps the backend and phone text in step.
- B1 (partial):
  - A completion with no step advanced is recorded as `ALREADY_DONE`. It is a success, not practice, and not counted by the teaching counter.
  - Mid-guide completion uses the existing per-snapshot goal check.
  - Still to do: permission-free state probes before the guide starts (Wi-Fi, airplane mode, font scale, brightness), the `already_satisfied` PostSpec and its bridge contract test, verifying "I did it" / "ho gaya", and the live-agent fresh-snapshot check.
- B3: the single completion path is unchanged (`showCompletionAndScheduleDismiss`).
- Tests:
  - `CelebrationTextTest` (7).
  - `history_screen_test` (+1).
  - Backend `test_celebration_lines.py` (3), `test_tts_service.py` passing.
  - Android 539 tests, 0 failures.
- Guards OK.
- Device runs (Part C), `gfxinfo`, the TalkBack pass and the A1 coverage table: NOT MEASURED. The phone was in use by someone else.

## Companion layer 01: Scam Shield (code DONE-UNVERIFIED on device)
- Date: 2026-12-10. Branch `companion-layer` (from `d07d7b2`), not pushed.
- Owner questions from Prompt 00 F0 are still open. Defaults used:
  - branch name `companion-layer`
  - every new TA/HI line marked NEEDS NATIVE REVIEW
- Foundations built only where Scam Shield needs them:
  - server and phone redaction (`redact_for_companion` / `Redactor.redactForCompanion`)
  - CompanionEvent: ingest, history and SSE (`safety_events`, migration `0007`)
  - ConsentStore (6 keys, default OFF, revoke hooks)
  - TemplateLines: 24 keys x EN/TA/HI
  - bridge `saarthi/companion`
  - `docs/contracts.md`
- Scam Shield:
  - S1 permission-free call signal
  - S2 remote-access tracker
  - S3 `ScamRuleEngine`
  - S4 corpus v1 and harness
  - S5 notification intake via accessibility
  - S6 share target
  - S7 consent switches and revoke clearing
  - S8 `/v1/scam/check`
  - S9 `ScamShield` with banner, speech and ACTION_DIAL follow-ups
  - S10 family events and the alerts card on `/family`
- Tier 1, corpus v1 split B (agent-written, 30 scam / 30 benign):
  - precision 1.00 in every language
  - recall (SCAM verdict) en 0.80, ta 0.60, hi 0.80
  - false positives 0
  - full table: `eval/scam/tier1_results_v1.md`
- Tests:
  - Android 605 tests, 0 failures, 1 skipped. Baseline was 539.
  - Flutter non-golden 410 passing. The 36 golden failures are unchanged from the baseline.
  - pytest 452 passing. Baseline was 403.
  - `verifyNoTeachModeInRelease` OK.
- Guards: `check_guide_only.sh` OK, `check_secrets.sh` OK.
- No new permissions: no SMS, no NotificationListenerService, no call-log or contacts access. READ_PHONE_STATE is used only if it was already granted.
- Device run, 2026-12-10, Samsung SM-S721B. The owner accepts the Samsung as an evidence device. Full record: [docs/evals/device_runs/companion_2026-12-10.md](evals/device_runs/companion_2026-12-10.md).
- Labels after the device run:
  - S1 call signal: COMPLETE. SCAM_HIGH fired for a scam SMS during a live call.
  - S2 remote-access tracker: DONE-UNVERIFIED. It has not been run with a remote-access app on a device.
  - S3 rule engine: COMPLETE. It flagged real SMS and shared text on the phone.
  - S4 corpus and harness: COMPLETE. This is an offline artifact and needs no device run.
  - S5 notification intake: COMPLETE. A real SMS through Google Messages raised the banner.
  - S6 share target: COMPLETE. One bug was found on the device (a safe result was titled "Possible scam") and fixed in `0b7a532`.
  - S7 consent: COMPLETE for opt-in. The switch is OFF by default, the disclosure shows first, and consent is stored. Revoke clearing on the device is NOT MEASURED; unit tests only.
  - S8 `/v1/scam/check`: DONE-UNVERIFIED on the device. A share from a cold process has no backend URL, so tier 2 was not reached.
  - S9 banner, speech and dial: COMPLETE. The WARN and HIGH banners showed, the warning was spoken, and the 1930 button opened the dialer pre-filled with no call placed.
  - S10 family events: DONE-UNVERIFIED. No family is linked on the phone.
- Not measured:
  - S11 latency. Notification to banner was at most 2.48 s (with 1 s polling), and share to result at most 3.6 s. These are upper bounds only, and tier-2 latency is not measured.
  - MIUI notification delivery (Redmi).
  - The Postgres run of migration `0007`.
- Blocked on the owner:
  - Phone-side pairing. There is no family id or family phone on the phone, so family events and "call family" stay off until `setFamilyLink` gets called.
  - Senior language outside a guidance session falls back to the last session language, which defaults to "en".

## Companion layer 02: Family Link (code DONE-UNVERIFIED on device)

- Branch `companion-layer`, not pushed. Commits: `21d87d4` L1, `ad1f9d3` L2, `030974d` L3, `b9da557` L4, `e6ca249` L5, `f7d2573` L6, `8101889` L7/L8, `61bcf4d` L9.
- What exists now:
  - L1 inventory: [docs/companion/family_link_inventory.md](companion/family_link_inventory.md).
  - L2 the senior's phone shows a QR and a spaced 6-digit code (Settings, "Connect family"). It turns on `share_with_family` and stores the family id on the phone.
  - L3 the QR opens `/family/pair?code=…`. The family member claims with the code alone (10 wrong tries per 10 minutes per client, then 429), then enters name, relation and dashboard language. The phone says "<name> is now connected" once.
  - L4 timeline and a template brief in EN/TA/HI. Only derived events are shown (kinds, counts, skill ids, family-entered labels).
  - L5 live alerts over SSE with a 3 s polling fallback. High alerts (scam_high, missed_dose, red_flag) show a sticky banner, beep after "Turn on alert sound", and vibrate.
  - L6 "stop sharing with my family" by voice (EN/TA/HI) or the Settings switch. A spoken confirmation comes first. Then consent goes OFF, the server purges reminders, events, tasks and caregiver details, and the phone forgets the link.
  - L7/L8 the family sends a lesson by skill id. The phone asks the senior; nothing starts without a yes. "Done" is reported only after a VERIFIED task outcome with the same task id after the yes. At most 3 open tasks; unanswered tasks expire after 2 h.
  - L9 "ask about the day": the answer is a closed yes / no / not in records from the fast Groq tier over the last 7 days of derived events, shown with the rows it cites. Uncited answers become "not in records".
- Tests: pytest `tests/companion` 91 passing; Flutter companion + shell + chat suites 139 passing; Kotlin companion suites all passing.
- Browser check on a local server (desktop only): pair from the QR URL, profile, Tamil brief, live scam_high banner, polling missed_dose banner, no duplicate alerts.
- Not done or not measured:
  - No device run yet: pairing time, task round trip and alert latency are NOT MEASURED. All L-tasks stay DONE-UNVERIFIED.
  - Voice "yes" for a family lesson is not wired; the senior taps Yes.
  - L10 (more than one family member, voice notes, Web Push) is not started. Only one family member per household.
  - The live LLM path of L9 is exercised only through a fake in tests.
- Owner decisions: the dashboard URL the QR should carry on the demo network; native review of the TA/HI lines marked NEEDS NATIVE REVIEW.

## Companion layer 03: Saarthi Memory, stage M1 (code DONE-UNVERIFIED on device)

- Branch `companion-layer`, not pushed. Commits: `00c1f90` M1.1/M1.2, `c241288` M1.3, `7093e6c` M1.4/M1.5.
- Memory lives on the phone only, in `saarthi_memory.db` (`ai.saarthi.companion.memory`). Tables: entities, aliases, edges, facts_fts (FTS5, FTS4 fallback), memory_log.
- Nothing is saved unless `memory_save` is ON (default OFF). Turning it OFF deletes everything memory stored.
- M1.2 names and relation words meet across scripts: "Ravi", "ரவி" and "रवि" give the same key. Relation words for son, daughter, grandson, granddaughter, nephew, niece, sibling and spouse exist in EN/TA/HI (NEEDS NATIVE REVIEW).
- M1.3 the family types their own number on the dashboard. The server holds it only until the phone's next poll, then clears it; revoke also clears it. No event or log carries it. The phone keeps it in the family link (for "Shall I call your family?") and in memory only when `memory_save` is ON.
- M1.4 "call my son", "magan-ukku call pannu", "बेटे को फोन करो": the phone opens the dialer pre-filled and says so. It never places a call. Two matches ask "Do you mean A or B?". No number says so. "WhatsApp call my son" becomes the existing guided WhatsApp call with the name only.
- M1.5 "forget that" (EN/TA/HI) asks first, then deletes the newest remembered item.
- Deviation: the resolver runs on the phone before the utterance is sent, not in the server intent node, because the server must never learn who the senior's people are.
- No contacts permission, no address book, no new dependency (APK size change NOT MEASURED).
- Tests: Kotlin `MemoryStoreTest` 7, `MemoryNormalizerTest` 5, `PersonResolverTest` 5, `MemoryBridgeTest` 5; Dart `memory_intercept_test` 9; pytest `test_family_contact_number` 4.
- Not done: M1.6 device run (not run). M2–M4 are post-finale and not started.

## Companion 04/05/06 Phase 0: preflight (DONE)

- Branch `companion-layer` at `5f899f6`, already pushed to `origin/companion-layer`; working tree clean. No feature code.
- Baselines and owner decisions: [docs/companion/baseline_04_05_06.md](companion/baseline_04_05_06.md).
  - Android `:app:testDebugUnitTest` 637 tests, 0 failed, 1 skipped. The all-modules run fails only in the third-party `shared_preferences_android` plugin (12 of 38).
  - Flutter 479 passed, 7 failed (6 `settings` goldens, 1 `chat_screen_test`).
  - pytest (with `--basetemp`) 491 passed, 3 failed (`b8a`, `b8b`, alembic migration). All pre-existing.
  - `check_guide_only.sh`, `check_secrets.sh`, `verifyNoTeachModeInRelease` green.
- Device: no phone attached during Phase 0; device facts NOT MEASURED.
- The Samsung J1 baseline is `docs/evals/device_runs/companion_2026-12-10.md` (FAIL at step 4/4); `j1_2026-12-10.md` is the Redmi.

## Companion 04/05/06 Phase 1 step 1: J1/J2/J3 baseline on the Redmi (DONE)

- Evidence phone changed to the Redmi Note 9 Pro Max (Android 12, MIUI 13) by owner decision; Samsung alarm behaviour stays NOT MEASURED.
- Baseline at `ec9ab68`: J1-en COMPLETE, J2-en FAIL at step 3/5 (Add alarm sheet title boxed, no advance), J3-en FAIL at step 1/1 (device shortcut boxes the Settings page title). One J1 run voided by a hardware touch. Details: [docs/evals/device_runs/companion_2026-12-10/baseline_j123_redmi.md](evals/device_runs/companion_2026-12-10/baseline_j123_redmi.md).
- Touch guard: pty `getevent` on `fts_ts` plus the `/proc/interrupts` count before and after each run.

## Companion 04/05/06 Phases 4–6: medicine reminders, events, answers and red flags (code DONE-UNVERIFIED on device)

- Branch `companion-layer`, not pushed. 17 commits, `007f41f`..`93dfbc4`. Contracts: [docs/contracts.md](contracts.md) sections 7–9.
- The J1/J2/J3 baseline and its recordings are unchanged. No journey was re-run or fixed in this work. No device testing was done.
- **Reminder engine** (`ai.saarthi.companion.med`, pure Kotlin):
  - state machine FIRED, ESCALATING, SNOOZED, then TAKEN, MISSED or CLOSED; one dose per slot, so no double firing;
  - configurable `MedTiming`: repeat every 10 min ×3, missed at T+40, snooze 15 min ×2;
  - persisted in prefs `saarthi_med_state`; re-armed on app start, boot, package update, time change and timezone change;
  - one AlarmManager wake (`alarm_clock`, `exact_idle`, or `inexact_idle` when exact alarms are refused);
  - a call or guidance session in progress gives a quiet heads-up with no voice and no full screen;
  - full-screen card with large Taken / Later, or a heads-up notification with the same actions;
  - voice only through the existing TtsSpeaker.
- **Events:**
  - `dose_taken`, `dose_snoozed` and `missed_dose` (including `missed_unseen` after the phone was off) go through the existing CompanionEvent path;
  - new param `dose_time` on both sides; `label` is sent only for family-entered reminders;
  - deterministic ids plus a persistent outbox (retry with backoff, dedupe, purge on consent revoke, WorkManager flush);
  - the dashboard shows template text only, and a "Today on the phone" dose list.
- **Answers:** "which medicine now / next" and "what is it for" come from label, purpose and times through TemplateLines (EN/TA/HI). Every other medicine question gets a decline plus an offer to call the family. No LLM, and the backend never sees the message.
- **Red flags:**
  - detected on the phone before any backend call (`redflag_rules.json`, EN/TA/HI and code-mixed);
  - confirmation dialog first, offering Ambulance 108, Call family, or No; then `ACTION_DIAL` pre-filled;
  - the family gets `red_flag` only when `emergency_sharing` is ON;
  - stop sharing turns `share_with_family` and `emergency_sharing` OFF.
- **Settings:** the Dart medicine list now uses the native engine. Old Dart reminders migrate once (idempotent). The old `saarthi_consent_family_status` flag is deleted, not copied into ConsentStore: it never gated anything, and copying it would have turned sharing on without the disclosure.
- **Demo build:** `demo` build type (initWith release).
  - Fast timings and wake-mechanism switches live in `src/medDemo`, compiled only into debug and demo, and set over adb (DUMP).
  - `verifyNoTeachModeInRelease` rejects the demo names in release; `verifyDemoBuild` rejects Teach/crawl names in demo. Both were proven to fail on a planted violation, then reverted.
- **Manifest:** permissions SCHEDULE_EXACT_ALARM, USE_FULL_SCREEN_INTENT, RECEIVE_BOOT_COMPLETED, VIBRATE and WAKE_LOCK.
  - `MedReminderActivity`, `MedAlarmReceiver` and `MedActionReceiver` are not exported.
  - `MedSystemReceiver` is exported for protected system broadcasts only.
  - No SMS, call-log, contacts, CALL_PHONE or notification-listener permission.
- **Red-flag eval** (regression set written together with the rules, not an independent evaluation): 63 positive, 66 benign, FN 0, FP 2. The two false positives are "I fainted once ten years ago, now I am fine" and "I watched a show about heart attack awareness yesterday".
- Tests: Android `:app:testDebugUnitTest` 726 tests, 0 failed, 1 skipped (baseline 637). Flutter 498 passed, 6 failed (the 6 baseline `settings` goldens; the baseline `chat_screen_test` failure now passes). pytest `--basetemp` 504 passed, 3 failed (baseline `b8a`, `b8b`, alembic). `check_guide_only.sh`, `check_secrets.sh`, `verifyNoTeachModeInRelease` and `verifyDemoBuild` green; `compileDemoKotlin` builds; merged release manifest has no demo entries.
- **Deviations:**
  - The outbox lives in `ai.saarthi.companion` (shared event infrastructure), not in the med package.
  - Family-entered reminders (`medicine_from_family`) are not yet synced from the dashboard to the phone.
  - Settings labels use the existing `pickLang` pattern, not TemplateLines.
  - The Dart pre-check is a broad prefilter. If the native channel fails, the text goes to the backend, which has its own health refusal.
- **Limits:**
  - With the phone off, a missed dose is reported only when the phone wakes again (within 24 h). There is no server watchdog.
  - All 30 TA and 30 HI medicine/red-flag template lines, the TA/HI red-flag phrases and the TA/HI dashboard dose lines are NEEDS NATIVE REVIEW.
- **NOT MEASURED (no device):**
  - MIUI and Samsung alarm delivery for each wake mechanism;
  - full-screen intent on the lock screen;
  - behaviour during a real call;
  - TTS from a cold process;
  - re-arm after a real reboot or time change;
  - outbox delivery on a flaky network.

## Maga migration: revalidation, tracker, Phase 0 and Medicine increment 1 (code DONE-UNVERIFIED on device)

- Date: 2026-12-10. Branch `companion-layer`, not pushed.
- Revalidated both repos: Saarthi at `ca23cd1` (clean apart from the uncommitted deletion of `docs/MAGA_PORT_PLAN.md` and `docs/MAGA_INTEGRATION_REPORT.md`, left untouched), Maga at `b36acdd` (clean, read-only).
- Tracker with all 144 Maga IDs, class, status, Saarthi location, acceptance and phase, plus the phase dependency graph: [docs/companion/MAGA_MIGRATION_TRACKER.md](companion/MAGA_MIGRATION_TRACKER.md). Result: 47 REUSE, 23 IMPROVE, 17 IMPLEMENT, 26 ADAPT, 14 DEFER, 17 EXCLUDE.
- Phase 0: `SAARTHI_MOCK` compose passthrough (opt-in), CI push trigger on `companion-layer`, contracts sections 7 and 9 updated.
- Medicine (`72d47ee`): "I took it" by voice or chat closes the open dose on the phone (A30); "did I take my medicine?" is answered from today's dose log (C16). EN/TA/HI; the 14 new TA/HI lines are NEEDS NATIVE REVIEW.
- Tests: Kotlin companion suites 187 tests, 0 failures (`MedQuestionRouterTest` 13, `MedBridgeTest` 9, `TemplateLinesTest` 5); Flutter `test/companion` 59 passed. `check_guide_only.sh`, `check_secrets.sh` OK. Full Android, Flutter and pytest suites were not re-run for this increment.
- NOT MEASURED: no device run.
- Code review of `72d47ee` found false-"taken" holes (past time, rules without "?", apostrophe-less negations, another medicine named, "take another" marked instead of declined, reply not checked against the engine). Fixed in `2464f32`; Kotlin companion suites 192 tests, 0 failures. The fix tests were written before the code but not run red first.
- E20 "Remind now" was BROKEN: the server clears the poke on poll and no phone code read it, so every press from the dashboard was lost. Fixed in `621f854` (spoken line with the family's label); Flutter `test/companion` 61 passed. Limits: only while the app is open; no card.
- TA/HI lines added in this work (NEEDS NATIVE REVIEW): `med.taken.done`, `med.taken.which`, `med.taken.tap`, `med.status.open`, `med.status.item`, `med.status.taken`, `med.status.missed`, `med.status.nothing`, `family.remind_now`, plus the TA/HI "took", time and negation cue words in `MedQuestionRouter`.
- Next in Phase 1: E04 (the family adds a medicine reminder from the dashboard, delivered on the next poll only with `medicine_from_family` ON).

## Maga parity plan: the 14 "Maga is better" gaps and the family website (code DONE-UNVERIFIED on device)

- Date: 2026-12-11. Branch `companion-layer`, commits `4749370`..HEAD, not pushed. Plan and step log: [docs/companion/MAGA_PARITY_PLAN.md](companion/MAGA_PARITY_PLAN.md).
- Agent: last 2 turns in the intent prompt (B10); reply in the script she spoke (A02).
- Family: several members per household (B31); daily letters stored per day (E12); rule nudges citing their event rows (B21, E22).
- Website: `family-web/` (Next.js, TypeScript, Tailwind) with pairing, parent switcher (E23), day view with dose rings (E03), letters, alerts by SSE, lessons and settings, behind a same-origin allowlisted proxy with CSP. CI job added.
- Voice: neural TTS by clause (B03); son or daughter voice (A09); barge-in, default OFF (A07); 6 s answer window after a yes/no question, never after media (A06); voice yes/no on a lesson invite (A18).
- Onboarding: spoken steps and a voice test (A10, A40 partial: no Settings spotlight).
- Companion: lesson banner over other apps that only opens Saarthi (A38); red flag as a full-screen in-app card (A35).
- Memory: `facts_fts` search over names and relation words, never numbers (C05); superseded versions, forget removes all (C11); DB v2.
- Guide-only kept: nothing taps, types or confirms for her; the banner and cards only open Saarthi or pre-fill the dialer.
- Tests: backend 560 passed (3 baseline failures); Kotlin 755 passed; Flutter 495 passed (36 baseline golden failures, none new); family-web 28 passed. Guards OK.
- NOT MEASURED (no device): first-audio time, son voices, barge-in thresholds, answer window, overlay banner over other apps, SQLite FTS and the v1 to v2 upgrade, volume stream used by the voice test.
