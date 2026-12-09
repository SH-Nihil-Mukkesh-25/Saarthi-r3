# Decision Record

Decisions are recorded here when a spike or check forces a choice that affects the architecture, protocol, or implementation.

## Template

**Date:** YYYY-MM-DD  
**Context:** Why was this decision needed?  
**Decision:** What was decided?  
**Consequence:** What does this change, enable, or risk?

---

## Decisions

### D1 — Reconcile P2 contract schema inconsistencies (03, 04, 06)

**Date:** 2026-11-28  
**Context:** Phase P2 identified four small mismatches between `03`, `04`, and `06`:
1. `StepSpec` in `04 §3` lacked `assist`, while `06 §2.4` included `assist: {type: OPEN_APP, package: ...}`.
2. `04 §1` stated `GUIDE_STEP` includes the remaining plan, while `06 §2.4` put `plan` on the response envelope of `CONFIRM_INTENT`.
3. `activity_hint` appeared in `03 §3.2` but not in `06 §2.4`.
4. `step_index` / `step_total` semantics were unspecified when `open_app` is step 1.

**Decision:**
1. Add optional `assist` (`{type: "OPEN_APP", package: string} | null`) to `StepSpec.json`.
2. Carry `plan` on the `EventResponse` envelope (`{event_seq, directive, plan}`) whenever the plan is created or updated, and include `plan_version` on `GUIDE_STEP` so the device detects version drift without resending the full plan every step.
3. Add optional `activity_hint: string | null` to `ScreenSnapshot.json`.
4. `step_index` is 1-based (`1..step_total`), and `step_total = len(plan.steps)` (so `open_app` counts as step 1 if included in `plan.steps`).

**Consequence:** Both Pydantic models (`backend/app/agent/schemas.py`) and Kotlin models (`ai.saarthi.net.model`) are generated from `docs/schemas/` with zero drift.

### D2 — Gemini model ID and prompt versioning (P6)

**Date:** 2026-11-28  
**Context:** Phase P6 requires locking the Flash-tier model ID and versioning the system prompt.  
**Decision:** Use `gemini-3.5-flash-lite` as the default configurable `GEMINI_MODEL` in `backend/app/core/config.py` for lowest cost and fastest slow-path latency (`< 2.0 s` p50 target), with `gemini-3.8-flash` available as a drop-in env override if complex planning needs higher reasoning capacity (temperature `0.1`, structured JSON output, `5.0 s` plan timeout, `3.0 s` resolve timeout, 1 retry on invalid JSON). System prompt is versioned in `backend/app/agent/prompts/system_v1.py` (`PROMPT_VERSION = "v1"`).  
**Consequence:** Easy to switch between `gemini-3.5-flash-lite` and `gemini-3.8-flash` via `GEMINI_MODEL` env var without code changes.

### D3 — Navigation Knowledge Base Phase 1 schema, pgvector dual-dialect storage, and path costing

**Date:** 2026-11-28  
**Context:** Guided Mode needs an extensible per-app navigation graph (screens as nodes, taps as edges, multilingual labelled destinations) keyed cleanly across app package, version range, OEM, and system language, while keeping `pytest` fast on SQLite in CI and using `pgvector` in Docker/Postgres.  
**Decision:**
1. Model `NavApp`, `NavElement` (`TargetSelector` with an ordered fallback list of `resource_id`, multilingual `text`, `content_desc`, `class_name`, `region_hint`, `index_among_siblings`), `NavScreen`, `NavEdge`, and `NavDestination` in `docs/schemas/Nav*.json`, regenerating both Pydantic v2 models (`backend/app/agent/schemas.py`) and Kotlin DTOs (`Models.kt`) from `scripts/gen_models.py`.
2. Enforce `(package, version_range, oem, system_lang)` uniqueness on `nav_apps` and propagate it across `nav_screens`, `nav_elements`, `nav_edges`, and `nav_destinations` in `backend/app/db/migrations/0002_nav_kb.sql` with `pgvector/pgvector:pg16` (`VECTOR(768)` + HNSW index) in `docker-compose.yml` and an `EmbeddingVector` SQLAlchemy `TypeDecorator` that stores `VECTOR(768)` on PostgreSQL and JSON float arrays on SQLite.
3. Preserve final terminal actions such as `Select Large` on `NavDestination.target_control` so graph edges handle navigation (`s1..s5`) and `dijkstra_path` appends `target_control` (`s6`) to reproduce `font_size_v2.json` 1:1.
4. Compute edge traversal cost as `1.0 + 1.0 / max(verified_count, 1) + 2.0 * fail_count`, skip `status="stale"` edges, and wrap Gemini embeddings (`models/text-embedding-004`) so 429s raise `GeminiRateLimitedError` with optional lexical fallback in `app/nav/search.py`.

**Consequence:** Both recipe-imported graphs and future Phase 2 crawled graphs share one schema/query layer, testable identically on SQLite and Postgres+pgvector without touching `plan.py` until Phase 3.

### D4 — Debug-only BFS Crawler, Signature Stability, Content-List Collapsing, and Double PII Guard (Phase 2)

**Date:** 2026-11-28  
**Context:** Crawling live Android Settings and WhatsApp requires strict build isolation, dynamic-text immunity in `ScreenSignature`, avoiding unsafe clicks/mutations, and separating repeated user-content lists from distinct Settings menu rows.  
**Decision:**
1. Keep all crawler classes and `CrawlBroadcastReceiver` strictly inside `mobile/android/app/src/debug/`; expose only a generic `FLAG_DEBUGGABLE`-gated event observer hook in `SaarthiAccessibilityService.kt` (`src/main`) so release builds strip all crawl logic cleanly.
2. Harden `ScreenSignature.compute` with `canonicalLabel(...)` to ignore dynamic view IDs (chat previews, unread counters, dates, battery/clock) and strip timestamps, percentages, relative times, and storage counts before SHA-256 hashing while keeping `Redactor.kt` output intact.
3. Collapse repeated user-content `RecyclerView`/`ListView` siblings (`conversations_list`, `contact_row`, `apps_list`, etc., or repeated rows with timestamps/PII) to index `0` (`structural_only=true`, scrubbed text), while preserving distinct Settings menu rows (`Display`, `Notifications`, `Chats`, `Wallpaper`) so BFS reaches every target setting screen without entering chat threads.
4. Apply a server-side PII guard in `backend/app/nav/ingest.py` (`detect_pii_reason`) rejecting phone numbers, emails, UPI IDs, cards, chat messages, and non-UI Title Case personal names on ingestion before Gemini breadcrumb/description labelling (`lint_speech_text` <= 15 words, `needs_review=True`).

**Consequence:** Safe debug-only graph collection on emulators/test accounts with double client+server PII filtering and verified release exclusion.

### D5 — Navigation KB Phase 3 LangGraph planner integration, OEM fallback, and Flutter client routing

**Date:** 2026-11-29  
**Context:** Phase 3 connects the Navigation KB (`search_destinations` + Dijkstra `load_app_graph`/`dijkstra_path`) directly into the LangGraph runtime (`plan_node`) so planned tasks resolve deterministically from stored graphs before invoking Gemini, while supporting device OEM preferences, live mid-screen replanning, and expanded offline WhatsApp recipes.  
**Decision:**
1. Extend `SessionState` with `oem`, `device_model`, and `nav_destination_id`, populated before graph execution in `backend/app/api/v1/sessions.py` from `Install.device_model` (`infer_oem_from_device_model`) and `Preference.language` (with optional `ui_locale` mapping on `POST /v1/sessions`).
2. Run `plan_from_nav_kb` first inside `plan_node` (`backend/app/agent/nodes/plan.py`), skipping Gemini (`gemini_calls` unchanged) when a destination scores `>= 0.45` and Dijkstra yields a valid path from either the live `screen_signature` or the app entry screen; gracefully fall back to the existing recipe + Gemini path on unseeded DBs or low-confidence matches so existing H3 timeout/clarity guarantees remain intact.
3. Expand WhatsApp offline/KB coverage with `whatsapp.notifications.v1` (`wa.settings.notifications`) and `whatsapp.wallpaper.v1` (`wa.settings.chats.wallpaper`), update `nav_path_to_plan` to generate strict single-language (`en`/`ta`/`hi`/`ta_mixed`) `<= 15`-word steps via `lint_speech_text`, and update `SaarthiBackendApi` (`mobile/lib/core/backend_api.dart`) to forward locale and sync both KB plans and notifications/wallpaper fallback plans.

**Consequence:** Known WhatsApp and Android Settings tasks resolve in single-digit milliseconds with zero LLM planning calls, adapt to mid-task screen context and OEM differences with `"generic"` fallback, and work seamlessly offline in English, Tamil, and Hindi.

---

### D6 — Groq Stack Reliability, Token Buckets, and Honest `429` Handling (`B0`)

**Date:** 2026-12-07  
**Context:** Our `A2` live probe (`scripts/multi_app_probe.py --live`) showed Groq `429` rate limits (`9` `429`s across `48` calls) causing `intent_node` to silently return HTTP `200` `fast_path_only`, falsely dropping multi-app tasks into WhatsApp/Settings recipes.  
**Decision:**
1. Keep the low-cost Groq stack (`openai/gpt-oss-20b`, `openai/gpt-oss-120b`, `qwen3.8-27b`, and `groq:whisper-large-v3-turbo`) with zero paid OpenAI, ElevenLabs, or AWS adoption.
2. Add `_ModelBucket` per-model TPM/RPM tracking, `_parse_retry_after`, cooldown management, and `_run_with_model_failover` in `backend/app/llm/groq.py` plus per-turn usage counters on `/v1/health` (`metrics_snapshot`).
3. Never drop a rate-limited request into unrelated hardcoded recipes: emit an honest EN/TA/HI `SpeakDirective` (`backend/app/agent/nodes/plan.py`, `prompts/messages.py`) verified across `10/10` injected `429` drills.  
**Consequence:** Transient bursts degrade gracefully across Groq tiers and speak candid wait guidance when all tiers hit cooldown, eliminating silent WhatsApp hallucinations.

### D7 — Universal Screen Understanding, Container Merging & Blocker Recovery (`B1: P-1..P-6`)

**Date:** 2026-12-07  
**Context:** Raw Android Accessibility dumps waste tokens on nested chrome, unmerged clickable cards, status/IME noise, and prompt-injection text inside arbitrary apps, while missing transient dialogs and scroll stalls.  
**Decision:**
1. On device (`ScreenNormalizer.kt`, `SnapshotBuilder.kt`, `Redactor.kt`), tag windows and collapse the soft keyboard into an `imeVisible` flag while skipping Saarthi's own overlay (`P-2`), and merge child labels into clickable/editable containers before `Redactor` (`P-1`, reducing probe nodes `19 -> 12`, `-36.8%`).
2. Serialize compact one-line nodes with element-id grounding (no model pixel coordinates) and delimit untrusted screen text in `prompts/sanitization.py` (`P-3`, `P-4`, shrinking prompt size `724.4 -> 406.4` chars `-43.9%` on `tasks_50`).
3. Add `BlockerDetector.kt` + `recover.py` (`P-5`) and `LiveBoundsTracker.kt` scroll/content hashing (`P-6`), plus `nav/memory.py` route memory and `SafeIntentShortcuts.kt` `m5` safe app-opening intents.  
**Consequence:** Arbitrary apps serialize cleanly under tight token budgets and recover from permission/dialog blockers without ever auto-tapping.

### D8 — Guide-Mode Teaching Layer (`B2: T1..T5`)

**Date:** 2026-12-07  
**Context:** Elderly learners retain smartphone skills better when Saarthi explains *why* a step matters and fades scaffolding on repeat practice rather than acting like a generic command assistant.  
**Decision:**
1. Attach short `why_this_step` rationales (`prompts/teaching.py`, `StepCardView.kt`) (`T1`), fade repetition scaffolding via `TeachingHintPolicy.kt` (`T2`), add safe non-actuating try-it-yourself replay (`T3`) and completion recap with `Show again` / `Slower` controls (`T4`), and ship a verified `15`-task EN/TA/HI Starter Curriculum (`starter_curriculum.py`, `starter_curriculum.dart`, `starter_curriculum_screen.dart`) (`T5`).  
**Consequence:** Every guided session builds learner confidence across WhatsApp, Clock, Settings, Camera, Phone, Maps, and UPI/safety awareness while keeping `100%` of physical taps with the user.

### D9 — Keyless Mock Mode, Text-Free Latency Logs & Elder UI Audit (`B3–B4`)

**Date:** 2026-12-07  
**Context:** Local demos and CI cannot depend on live Groq keys, slow turns over `800 ms` leave elderly users wondering if the app froze, and audit checks found sub-`48dp` targets and `< 4.5:1` orb contrast.  
**Decision:**
1. Add `SAARTHI_MOCK=1` (`StubGroqClient` in `app/llm/stub.py`), text-free `core/latency.py` + `scripts/latency_report.py`, and an `800 ms` WebSocket slow-turn filler ack in `sessions.py` after `StreamAckMsg`.
2. Enforce `>= 48dp` secondary controls, `>= 56dp` primary CTAs (`2.0x` `textScaler` safe), `18sp` / `4`-line overlay captions, WCAG `>= 4.5:1` `ORB_GRADIENT_START/END` tokens (`SaarthiOverlayTheme.kt`), TalkBack `home_ready_badge`, and non-transcript `Continue:` goal shortcut (`home_screen.dart`).  
**Consequence:** Deterministic zero-key demos/evals run in milliseconds and meet elder accessibility and contrast baselines.

### D10 — Non-SMS Scam Guard, Warm AI Persona & Indic TTS Loanwords (`B5–B6`)

**Date:** 2026-12-07  
**Context:** Elderly users face digital-arrest, fake-KYC, `.apk`, and QR/OTP scams on visible chat/web screens and ask medical questions that a phone guide must decline safely without requesting intrusive SMS permissions.  
**Decision:**
1. Add EN/TA/HI `ScamGuard.kt` and `scam_guard.py` operating strictly on spoken, shared, or currently visible screen nodes (zero `RECEIVE_SMS`, `READ_SMS`, or `NotificationListenerService` permissions), escalating ambiguous weak signals only to `fast` (`20B`) `scam_check`.
2. Add AI-transparent `prompts/persona.py` + medical warm-decline rules offering phone-teaching chips (*Set medicine alarm in Clock*, *Call a family member*) and add phonetic Tamil/Devanagari UI loanword mapping (`IndianLanguageScript.formatForTts`) right before `TtsSpeaker` playback.  
**Consequence:** Clear scams and medical queries resolve safely without WhatsApp misrouting, while Play-sensitive background permissions stay completely absent.

### D11 — Passwordless `/family` Dashboard & Consented Local Medicine Reminders (`B8`)

**Date:** 2026-12-07  
**Context:** Families want reassurance on medication check-ins and task completions without invading the elder user's privacy with transcripts, screen text, or caregiver passwords.  
**Decision:**
1. Store medicine reminders locally in `MedRemindersStore` (`mobile/lib/core/med_reminders.dart`) with `family_consent_switch` defaulted `OFF` (`PreferencesScreen`).
2. Serve passwordless 6-digit / `saarthi://pair` pairing, SHA-256 caregiver token auth, aggregate-only `/v1/family/{id}/day` + `GET /family` (`family.html`), caregiver `remind-now` pokes, seeded fictional demo `demo_meena_sundar`, and instant `/revoke` purge.  
**Consequence:** Privacy holds strictly by default (`docs/PRIVACY.md`), and opted-in families see only dose rings, task counts, and safety hold counts.





### D12 — Owner approval of voice providers (closes roadmap D14 `APPROVAL NOT RECORDED`)

**Date:** 2026-12-09  
**Context:** The architecture audit and `docs/SAARTHI_VISUAL_INTELLIGENCE_MASTER_ROADMAP.md` row D14 recorded `APPROVAL NOT RECORDED` for the Groq→Sarvam STT and ElevenLabs changes on `voice-upgrade`.  
**Decision:**
1. The owner's request of 2026-12-09 reads: "Set up and activate Sarvam STT, Sarvam TTS and ElevenLabs TTS". This records owner approval of exactly three providers: **Sarvam STT**, **Sarvam TTS**, **ElevenLabs TTS**.
2. On 2026-12-09 the owner, asked "Approve ElevenLabs Scribe as an STT fallback, or restrict ElevenLabs to TTS only?", answered **"Approve Scribe fallback"**. ElevenLabs Scribe STT therefore stays second in the default `STT_PROVIDER_ORDER=sarvam,elevenlabs`.
3. No other provider is approved by this entry. Wispr is not approved and is not integrated.  
**Consequence:** Roadmap D14 is closed for these four uses only. DPDP / cross-border review (roadmap D15) is still open and is not affected.
