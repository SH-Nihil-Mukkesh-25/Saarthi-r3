# Maga feature migration tracker

Live tracker for every Maga feature ID (A01–F11, 144 in total) from the Maga research package (`MAGA_FEATURE_INVENTORY.md`, `MAGA_ARCHITECTURE.md`, `MAGA_REPOSITORY_MAP.md`, `MAGA_WORKFLOW_TRACES.md`). Those four files are not in this repository; they were supplied in the session that created this tracker.

- **Reference:** `inspiration/maga` at `b36acdd` (read-only, MIT).
- **Target:** `Saarthi-r3`, branch `companion-layer`.
- **Revalidated:** 2026-12-10 at `ca23cd1`. Every Saarthi path below was opened or grepped on that commit; the research documents were not trusted on their own.
- **Earlier port plan:** the `integrate/maga` work (`docs/MAGA_PORT_PLAN.md`, `docs/MAGA_INTEGRATION_REPORT.md`, commits `c48d5c5`, `009d0fc`) is in history. Both files are deleted in the working tree but the deletion is not committed; this tracker does not depend on them.

## How to read it

**Class**
- `REUSE`: Saarthi already does it adequately.
- `IMPROVE`: Saarthi has it but with a gap.
- `IMPLEMENT`: compatible and missing.
- `ADAPT`: a Saarthi-safe equivalent replaces Maga's form.
- `DEFER`: waits on another phase or an owner decision.
- `EXCLUDE`: conflicts with Saarthi's principles (guide-only, consent, on-phone memory, authenticated APIs).

**Status**
- `COMPLETE`: code, automated tests and a recorded real-device run.
- `DONE-UNVERIFIED`: code and automated tests pass; no device evidence.
- `BLOCKED`: waits on a dependency or an owner decision.
- `BROKEN`: a required test or device check fails.
- `DEFERRED`: postponed on purpose.
- `EXCLUDED`: not built, on principle.
- `NOT IMPLEMENTED`: no code yet.

A status for a `REUSE` row describes the existing Saarthi feature, not a Maga port.

**Tier** (Maga full port, `Claude outputs/MAGA_FULL_PORT_PLAN_AND_PROMPT.md`, 2026-12-11)
- `—`: already built before the full port; leave alone.
- `A`: fits Saarthi's rules; release build.
- `B`: opt-in; new consent key or setting, OFF by default; release build.
- `C`: Maga mode; only in the Android `maga` build type (`src/maga/`) and with backend `SAARTHI_MAGA_MODE=1`. Needs the owner's sign-off line in `docs/decisions.md`.

**Device evidence** cited below:
- Scam Shield: `docs/evals/device_runs/companion_2026-12-10.md` (Samsung SM-S721B).
- Family Link and Memory: `docs/evals/device_runs/companion_2026-12-10_family_memory.md` (Samsung). The bugs it found were fixed in `5f899f6` and not re-run, so those rows are DONE-UNVERIFIED.
- Journeys: `docs/evals/device_runs/companion_2026-12-10/baseline_j123_redmi.md` (Redmi). J1-en COMPLETE; J2-en FAIL at step 3/5; J3-en FAIL at step 1/1. These historical results are unchanged.

`K/` = `mobile/android/app/src/main/kotlin/ai/saarthi/`, `L/` = `mobile/lib/`, `B/` = `backend/app/`.

## Dependency graph

```mermaid
flowchart TD
  P0["Phase 0: tracker, contracts, mock compose, CI on companion-layer"]
  P1["Phase 1: Medicine (A29-A32, A30, C16, D04, E04, E20)"]
  P2["Phase 2: Family dashboard (E01-E23, B12, B13, B21, B22, B31)"]
  P3["Phase 3: Voice (A02, A06, A07, A09, A10, A40, B01, B03)"]
  P4["Phase 4: Visual (A16, A47, A48, A11 timing)"]
  P5["Phase 5: Guardian and safety (A34, A35, B07, B08, D10)"]
  P6["Phase 6: Family tasks (A18, A37, A38)"]
  P7["Phase 7: Memory (C05-C17)"]
  P8["Phase 8: Experts as lesson packs (D01, D02, D06, D09, D11)"]
  P9["Phase 9: Experiences (A23-A28, A36)"]
  P10["Phase 10: Integration and regression"]
  P0 --> P1
  P0 --> P5
  P1 --> P2
  P5 --> P2
  P0 --> P3
  P3 --> P6
  P2 --> P6
  P4 --> P6
  P0 --> P4
  P1 --> P7
  P7 --> P8
  P6 --> P9
  P8 --> P9
  P2 --> P10
  P9 --> P10
```

Real dependencies behind the edges:
- E04 (family adds a reminder) needs the native engine from Phase 1 and the `medicine_from_family` consent. It can reuse the `/v1/family/poke/poll` relay that already carries the contact number.
- E03 rings, E19 ticks and E22 nudges need new derived events (B22 `skill_learned` and onboarding steps) that the phone does not send yet.
- E23 parent switcher needs B31 (households with more than one member), which needs a schema change: `FamilyHouseholdRow.install_id` is unique today.
- A38 banner and A18 voice yes depend on Phase 3's answer window (A06) and on the family task flow.
- C08 rank fusion and C06 dense retrieval only pay off once C09 typed kinds hold more than people.
- D-series "experts" become lesson packs (curriculum skills with never-rules); they need Phase 7's typed preferences for ranking.

## A. Android senior app

| ID | Maga feature | Class | Status | Tier | Saarthi location and tests | Acceptance or gap | Phase |
|---|---|---|---|---|---|---|---|
| A01 | Voice over one WebSocket | REUSE | DONE-UNVERIFIED | — | `B/api/v1/voice.py` (`/listen` WS, `/tts/stream`), `K/voice/StreamingTranscriber.kt` | TTS is streamed HTTP PCM, not the same socket. No change needed. | 3 |
| A02 | Per-turn language detection | IMPROVE | DONE-UNVERIFIED | — | `B/agent/nodes/intent.py` spoken-script language; `tests/agent/test_spoken_language.py` (`9c5726a`) | Script decides: Tamil gives ta, Devanagari gives hi. Romanised Hindi/Tamil keeps the saved language. | 3 |
| A03 | Hindi, Kannada, English | ADAPT | DONE-UNVERIFIED | — | `L/core/app_language.dart`, `B/agent/normalizer.py` (EN/TA/HI and code-mixed) | Saarthi's languages are EN/TA/HI. TA/HI lines NEEDS NATIVE REVIEW. | — |
| A04 | "Hey Maga" wake word | DEFER | DEFERRED | B | none | Always-on mic, battery and model licence need an owner decision before a feasibility spike. | 3 |
| A05 | Tap mic, turn-scoped listen | REUSE | DONE-UNVERIFIED | — | `K/overlay/MicBubbleView.kt`, `K/bridge/SaarthiHostApiImpl.kt` | — | — |
| A06 | Silence endpointing, answer window | IMPROVE | DONE-UNVERIFIED | — | `L/companion/voice_answer.dart` `AnswerWindow` (6 s, never after media); `test/companion/voice_answer_test.dart` (`d975118`) | No device run. | 3 |
| A07 | Barge-in | IMPLEMENT | DONE-UNVERIFIED | — | `K/voice/BargeInDetector.kt`, `BargeInMonitor.kt`; `BargeInDetectorTest` (`ab5c62d`) | Default OFF. Thresholds untuned; no device run. | 3 |
| A08 | Spoken ack after 800 ms | REUSE | DONE-UNVERIFIED | — | `B/api/v1/sessions.py` slow-turn filler, `B/core/config.py` `slow_turn_filler_ms=800`, `/v1/voice/ack` | — | — |
| A09 | Son or daughter voice persona | ADAPT | DONE-UNVERIFIED | — | `B/integrations/voice/persona.py`, `K/voice/NeuralVoicePlayer.kt`, Settings voice choice (`11f1ab3`) | Son voices not listened to; Hindi caption text not gender-fixed (speech only). | 3 |
| A10 | Voice test in onboarding | IMPLEMENT | DONE-UNVERIFIED | — | `L/features/onboarding/voice_test_card.dart`; `test/onboarding_voice_test.dart` (`60fadef`) | Sample, "Can you hear me clearly?", Slower, Louder (system volume panel). Music vs accessibility stream unverified. | 3 |
| A11 | Instruct mode pointing | REUSE | COMPLETE (J1-en, Redmi) | — | `K/overlay/OverlayManager.kt`, `SpotlightGeometry.kt`, `HighlightGate.kt`, StepEngine | Saarthi's verified-step engine is stronger. Maga's "highlight lands mid-sentence" timing to be measured in Phase 4 before adoption. J2/J3 baseline FAIL unchanged. | 4 |
| A12 | Auto mode: Maga taps and types | EXCLUDE | EXCLUDED | C | `scripts/check_guide_only.sh` blocks `performAction`, `dispatchGesture`, `performGlobalAction` | Guide-only. | — |
| A13 | "You do it" | EXCLUDE | EXCLUDED | C | Same gate | Saarthi offers "show me again" and "slower" instead. | — |
| A14 | Notification guard | REUSE | COMPLETE (S5, Samsung) | — | `K/companion/scam/NotificationIntake.kt` (accessibility, allowlisted packages, `scam_read_messages` consent) | No NotificationListenerService. | — |
| A15 | SMS interception | EXCLUDE | EXCLUDED | C | none; A14 covers SMS-app notifications with consent | No `RECEIVE_SMS`. | — |
| A16 | Screen observation, screenshot fallback | REUSE | DONE-UNVERIFIED | — | `K/accessibility/AndroidSnapshotSource.kt`, `K/screen/SnapshotBuilder.kt`, `K/perception/LocalVisualPipeline.kt` | On-device OCR fallback; cloud vision built OFF. | 4 |
| A17 | Draggable orb | REUSE | DONE-UNVERIFIED | — | `K/overlay/MicBubbleView.kt`, `OrbPlacement.kt` | — | — |
| A18 | Ask and confirm cards, tap or voice | IMPROVE | DONE-UNVERIFIED (tap and voice) | — | `L/companion/family/family_task_flow.dart` with voice yes/no (`d975118`) | Scam "call family" offer stays tap-only (may show during a call). | 6 |
| A19 | Captions beside the orb | REUSE | DONE-UNVERIFIED | — | `K/overlay/StepCardView.kt`, `CardPlacement.kt` | Captions sit in the callout near the target. | — |
| A20 | Open an app by name | REUSE | DONE-UNVERIFIED | — | `K/resolve/AppLaunchHelper.kt` | — | — |
| A21 | Global back, home, recents | ADAPT | DONE-UNVERIFIED | — | `K/resolve/BackNavigation.kt` spotlights Back; never presses it | — | — |
| A22 | Call a contact automatically | ADAPT | DONE-UNVERIFIED | — | `K/resolve/SafeIntentShortcuts.kt` (ACTION_DIAL), `K/companion/memory/PersonResolver.kt` | "call <name>" COMPLETE on Samsung; "call my son" was BROKEN there and fixed in `5f899f6`, not re-run. Never ACTION_CALL. | — |
| A23 | YouTube play, auto-tap first result | ADAPT | DONE-UNVERIFIED | — | `backend/app/recipes/seed/saarthi_kb_seed_v1.json` (`yt.search`) | Guided search; she taps play. | 9 |
| A24 | Media controls | DEFER | BLOCKED | B | none | Owner decision: is a media-key event an action taken for her? If yes, EXCLUDE and teach the on-screen controls. | 9 |
| A25 | Photo search by person | ADAPT | DEFERRED | A | only the `photos.share_to_whatsapp` recipe | Guided Google Photos search lesson. | 9 |
| A26 | Maps search and directions | ADAPT | DONE-UNVERIFIED | — | `maps.directions` recipe | Optionally open the Maps search screen through SafeIntentShortcuts; she taps Start. | 9 |
| A27 | Camera "what is this?" | ADAPT | NOT IMPLEMENTED | A | `K/companion/ConsentStore.kt` has the `camera_reading` key only | "Read This" (Companion 06) behind `camera_reading` and `read_explain_cloud`. | 9 |
| A28 | Uber booking | ADAPT | DEFERRED | A | none | Guided ride lesson sent as a family lesson; she taps Book. No booking, no OTP reading. | 9 |
| A29 | Medicine reminder, spoken with a card | REUSE | DONE-UNVERIFIED | — | `K/companion/med/ReminderEngine.kt`, `MedReminderActivity.kt`, `ReminderNotifier.kt`; `ReminderEngineTest` | On-phone engine; works with no connection. Alarm delivery on MIUI/Samsung NOT MEASURED. | 1 |
| A30 | "Taken" by voice | IMPLEMENT | DONE-UNVERIFIED | — | `K/companion/med/MedQuestionRouter.kt` (`TAKEN`), `MedBridge.kt`; tests `saidTakenWhileADoseIsOpenMarksThatDose`, `saidTakenWithTwoOpenDosesMarksOnlyTheNamedOneOrAsksWhich`, `negationsQuestionsAndClosedDosesNeverMarkTaken`, `routeTakenClosesTheOpenDoseAndSendsTheTakenEvent`, Dart `med_intercept_test` (`72d47ee`) | Only for a plain first-person claim about now while a dose is open: never on negation, a question, a rule, another time or another person; "another/again" is declined; a named medicine that is not open is never closed; the bridge confirms only what the engine closed (`2464f32`, after review). Gap: with several open doses the status line names only the latest. | 1 |
| A31 | Snooze | REUSE | DONE-UNVERIFIED | — | `ReminderEngine.later` (15 min, max 2) | Maga has none. | 1 |
| A32 | Missed-dose escalation | REUSE | DONE-UNVERIFIED | — | `ReminderEngine` (repeat ×3, missed at T+40), `MedEvents.kt`, event outbox | No WebSocket dependency. Phone-off limit documented (no server watchdog, owner decision 7). | 1 |
| A33 | Scam warning spoken, family alerted | REUSE | DONE-UNVERIFIED | — | `K/companion/scam/ScamShield.kt`, `ScamBannerOverlay.kt` | Speech and banner COMPLETE (S9, Samsung); the family event (S10) was not run on a device. | 5 |
| A34 | Emergency detection in speech | REUSE | DONE-UNVERIFIED | — | `K/companion/med/RedFlagDetector.kt`, `assets/companion/redflag_rules.json`; `RedFlagDetectorTest` | Asks her first, dial-prefill only. Two known false positives (past tense, TV mention) to fix in Phase 5. | 5 |
| A35 | Urgent full-screen card | IMPROVE | DONE-UNVERIFIED (in-app) | — | `L/companion/med/red_flag_card.dart` full-screen card (`1c19c95`) | Orb voice always lands in the app, so the card is in-app. A lock-screen native card is not done. | 5 |
| A36 | Proactive routine offers | ADAPT | DEFERRED | B | `MemoryModel.kt` has a ROUTINE kind only | Opt-in offers of a lesson or music, never an action; needs a consent decision. | 9 |
| A37 | Family-sent tasks | ADAPT | DONE-UNVERIFIED | — | `B/companion/family/tasks.py`, `L/companion/family/family_task_flow.dart` | Lessons only, her yes first. Invite and accept COMPLETE on Samsung; the poller-blocked bug was fixed in `5f899f6`, not re-run. | 6 |
| A38 | Task banner on her phone | IMPROVE | DONE-UNVERIFIED | — | `K/companion/FamilyTaskBanner.kt`, `L/companion/family/task_banner.dart` (`1c19c95`) | Banner over other apps; Open only brings Saarthi to front. No device run. | 6 |
| A39 | Live screen JPEG to family | EXCLUDE | EXCLUDED | C | events only (`B/api/v1/companion_events.py`) | No screen content leaves the phone. | — |
| A40 | Voice-guided onboarding with an arrow | IMPLEMENT | DONE-UNVERIFIED (partial) | A | `L/features/onboarding/onboarding_screen.dart` speaks each step (`60fadef`) | Saarthi's own spotlight inside Android Settings NOT DONE. | 3 |
| A41 | Family screen on her phone behind a PIN | EXCLUDE | EXCLUDED | C | the family uses the web dashboard with a hashed caregiver token | The fixed PIN is rejected. | — |
| A42 | Mic foreground service | REUSE | DONE-UNVERIFIED | — | `K/overlay/FloatingOverlayService.kt` | Service type is `specialUse`; check in Phase 3 whether the `microphone` type is needed on Android 14+. | 3 |
| A43 | Snooze other apps' notifications | EXCLUDE | EXCLUDED | C | would need NotificationListenerService | Medicine reminders already go quiet during a guide. | — |
| A44 | Foreground app and media state | IMPROVE | NOT IMPLEMENTED (media) | B | `K/device/DeviceContextProvider.kt` (foreground package) | Media state without a listener permission is limited; scope it in Phase 3. | 3 |
| A45 | QR pairing | REUSE | DONE-UNVERIFIED | — | `L/companion/family/family_pair_screen.dart`, `/v1/family/pair/*` | QR COMPLETE on Samsung; re-registration after restart was BROKEN and fixed in `5f899f6`, not re-run. | — |
| A46 | Home quick buttons | REUSE | DONE-UNVERIFIED | — | `L/features/home/home_screen.dart` | — | — |
| A47 | Blocker recovery | ADAPT | DONE-UNVERIFIED | — | `K/resolve/BlockerDetector.kt` | Detects and spotlights "Not now"; she taps. | 4 |
| A48 | Stale node-id resolution | REUSE | DONE-UNVERIFIED | — | `K/resolve/StepResolver.kt`, `LiveBoundsTracker.kt`, `K/overlay/TargetGeometryValidator.kt` | — | 4 |

## B. Backend and AI

| ID | Maga feature | Class | Status | Tier | Saarthi location and tests | Acceptance or gap | Phase |
|---|---|---|---|---|---|---|---|
| B01 | Turn pipeline, guard and context in parallel | IMPROVE | DONE-UNVERIFIED | — | `B/agent/graph.py`, `B/api/v1/sessions.py` | Runs in sequence; measure before parallelising. | 3 |
| B02 | Streaming STT with fallback | REUSE | DONE-UNVERIFIED | — | `B/integrations/voice/listen.py`, `stt.py` | — | — |
| B03 | TTS chain, clause streaming, cache | IMPROVE | DONE-UNVERIFIED | — | `B/integrations/voice/text.py` `split_clauses`, `service.py`; `tests/voice/test_tts_clauses.py` (`de3acd3`) | Neural voice now streamed by clause. First-audio time NOT MEASURED. | 3 |
| B04 | LLM gateway with fallback | REUSE | DONE-UNVERIFIED | — | `B/llm/groq.py`, `factory.py` | Groq only (no OpenAI/Bedrock). | — |
| B05 | Fixed-rule intents before the LLM | REUSE | DONE-UNVERIFIED | — | `B/agent/nodes/intent.py`, `L/companion/med/med_intercept.dart`, `memory_intercept.dart` | Dose check added in `72d47ee`. | — |
| B06 | Tool calling | ADAPT | DONE-UNVERIFIED | — | `B/agent/schemas.py`, `K/resolve/SafeIntentShortcuts.kt` | Allowlisted screen-opening intents only. | — |
| B07 | Guard: rules, then LLM on a weak signal | REUSE | COMPLETE (S3, Samsung) | — | `K/companion/scam/ScamRuleEngine.kt`, `/v1/scam/check` | Diff Maga's rule list (digital arrest, relative in trouble, `.apk`, raw-IP links, enter-PIN-to-receive) against ScamRuleEngine in Phase 5. Tier 2 was not reached on the device. | 5 |
| B08 | Negation and mild symptoms | IMPROVE | DONE-UNVERIFIED | — | `redflag_rules.json` `unless` lists | Fix the two eval false positives; add past-tense handling. | 5 |
| B09 | Safety gate for payment and secure screens | REUSE | DONE-UNVERIFIED | — | `K/safety/SensitiveScreenDetector.kt`, `B/safety/policy.py` | Stronger than Maga. | — |
| B10 | Situation awareness | IMPROVE | DONE-UNVERIFIED | — | `B/agent/recent_turns.py`; `tests/agent/test_recent_turns.py` (`4749370`) | Last 2 turns, redacted and capped, in the intent prompt. No live-model eval. | 3 |
| B11 | Conversation episodes to memory | DEFER | DEFERRED | B | none | Only on the phone, behind `memory_save`; Memory M2+ is post-finale. | 7 |
| B12 | Daily summary to family | ADAPT | DONE-UNVERIFIED (pull) | — | `B/companion/family/brief.py` | Template brief on request; a stored daily letter is E12. | 2 |
| B13 | Alerts: severity, dedupe, rate limit, Telegram | IMPROVE | DONE-UNVERIFIED | — | `B/companion/events.py`, `K/companion/EventOutbox.kt` | Add a server rate limit per household. Telegram is E17. | 2 |
| B14 | Translation for the family | ADAPT | DONE-UNVERIFIED | — | `brief.py` templates in the caregiver's language | No free text reaches the family, so there is nothing to translate. | — |
| B15 | Per-stage latency log | REUSE | DONE-UNVERIFIED | — | `B/core/latency.py`, `scripts/latency_report.py` | The server logs `stt` and `turn_total` only. | 3 |
| B16 | AgentEye tracing | ADAPT | DONE-UNVERIFIED | — | `B/core/tracing.py` (OpenTelemetry, attribute allowlist) | No external SaaS tracing. | — |
| B17 | Server proactive loop | ADAPT | DONE-UNVERIFIED | — | phone engines (`ReminderEngine`, `HelpPolicy`) | Reminders never depend on the server. | — |
| B18 | Authentication | REUSE | DONE-UNVERIFIED | — | `B/core/auth.py` (device JWT, hashed caregiver token) | Maga has none. | — |
| B19 | Pairing code create and claim | REUSE | DONE-UNVERIFIED | — | `/v1/family/pair/create`, `/claim`, `/revoke` | Rate-limited claim, single-use code. | — |
| B20 | Family "ask" with a trace | REUSE | DONE-UNVERIFIED | — | `B/companion/family/ask.py` | Closed verdict with cited event rows. | — |
| B21 | Brief and rule nudges with evidence | IMPLEMENT | DONE-UNVERIFIED | — | rule nudges in the backend; `tests/companion/test_family_nudges.py` (`2a22267`) | Rules over 7 days of derived events; each nudge cites its rows. | 2 |
| B22 | Onboarding progress to family | IMPLEMENT | DONE-UNVERIFIED (lessons) | A | `K/companion/LessonEvents.kt` (+ `LessonEventsTest`), sent from `SaarthiAccessibilityService.showCompletionAndScheduleDismiss` | A VERIFIED lesson sends `skill_learned` with the curriculum id only (no label, no app), through the outbox (share_with_family). Onboarding steps: see E19 (a setup snapshot, not events, so steps done before pairing still show). | M3 |
| B23 | Family task kinds | IMPROVE | DONE-UNVERIFIED | A | `B/companion/family/tasks.py` (lessons), `B/companion/family/medicine.py` (reminders, E04) | — | M3 |
| B24 | Ride lifecycle | EXCLUDE | EXCLUDED | C | none | Booking on a third party's approval and reading her OTP. | — |
| B25 | Keyless mock mode | IMPROVE | DONE-UNVERIFIED | — | `B/llm/stub.py`, `B/core/config.py` `saarthi_mock` | Compose should default to mock (F01). | 0 |
| B26 | Warm-up | REUSE | DONE-UNVERIFIED | — | `B/main.py` lifespan, `warm_startup_lines` | — | — |
| B27 | Memory prefetch on partial transcript | DEFER | DEFERRED | B | none | Memory resolution is local and fast; revisit when C05 retrieval exists. | 7 |
| B28 | Family photo store | DEFER | BLOCKED | B | none | Owner decision: should family photos be stored on the server? | 9 |
| B29 | Activity log | REUSE | DONE-UNVERIFIED | — | `K/history/TaskOutcomeLog.kt`, family event timeline | — | — |
| B30 | Consent rows | REUSE | COMPLETE (S7 opt-in, Samsung) | — | `K/companion/ConsentStore.kt` (six keys, default OFF) | Revoke clearing on the device NOT MEASURED. | — |
| B31 | Households with several members | IMPLEMENT | DONE-UNVERIFIED | — | caregiver rows with own token hash; `tests/companion/test_family_members.py` (`a35540f`, `0648a15`) | Several family members per household; each can be removed alone. | 2 |
| B32 | Per-user settings | REUSE | DONE-UNVERIFIED | — | `B/api/v1/preferences.py`, `K/settings/NativeSettings.kt` | — | — |

## C. Memory engine

| ID | Maga feature | Class | Status | Tier | Saarthi location and tests | Acceptance or gap | Phase |
|---|---|---|---|---|---|---|---|
| C01 | One store per person | ADAPT | COMPLETE (M1.1, Samsung) | — | `K/companion/memory/MemoryStore.kt` (`saarthi_memory.db` on the phone) | Behind `memory_save`. | — |
| C02 | Shared household namespace | DEFER | DEFERRED | B | none | Only family-entered items relayed to the phone; never server memory. | 7 |
| C03 | Background LLM fact extraction | EXCLUDE | EXCLUDED | C | none | No server extraction of her speech. An on-phone rule extractor may come in Phase 7. | — |
| C04 | Entities and aliases across scripts | REUSE | COMPLETE (M1.2, Samsung) | — | `MemoryNormalizer.kt`, `PersonResolver.kt`; `MemoryNormalizerTest`, `PersonResolverTest` | — | — |
| C05 | Keyword retrieval (FTS) | IMPROVE | DONE-UNVERIFIED | — | `K/companion/memory/MemoryStore.kt` `search`, `facts_fts`; `MemoryStoreTest` (`ad1db81`) | Names and relation words only, never numbers. SQLite FTS5/FTS4 not run on a device; no UI caller yet. | 7 |
| C06 | Dense retrieval | ADAPT | DONE-UNVERIFIED (server, when shared) | B | `B/companion/context_engine/` (Maga engine port: BM25, e5/hash dense, PPR graph, RRF + intents); `tests/companion/context_engine/test_engine.py` 23/23 | Server side only, behind `memory_family_share`; e5 ONNX when cached, hash fallback otherwise. On-phone dense still deferred. | M1 |
| C07 | Graph retrieval (PPR) | ADAPT | DONE-UNVERIFIED (server, when shared) | B | `B/companion/context_engine/` (Maga engine port: BM25, e5/hash dense, PPR graph, RRF + intents); `tests/companion/context_engine/test_engine.py` 23/23 | As C06. | M1 |
| C08 | Rank fusion and intent budgets | ADAPT | DONE-UNVERIFIED (server, when shared) | B | `B/companion/context_engine/` (Maga engine port: BM25, e5/hash dense, PPR graph, RRF + intents); `tests/companion/context_engine/test_engine.py` 23/23 | As C06. | M1 |
| C09 | Typed profile kinds | IMPROVE | DONE-UNVERIFIED | A | `K/companion/memory/MemoryStore.kt` (`upsertItem`, `items`, `searchItems`; + `MemoryItemsTest`), `MemoryBridge.kt` (`memory.saveItem`, `memory.items`, `memory.searchItems`), `MemoryShareSync.kt`; `L/companion/memory/memory_bridge.dart` (+ `memory_items_test.dart`) | Place, routine (HH:MM) and like, kept like people: memory_save gate, versions, forget, FTS; six-digit runs refused. Shared with the family (as place/routine/preference) only with `memory_family_share`. | M3 |
| C10 | Saved places | IMPLEMENT | DONE-UNVERIFIED (store) | A | as C09 (`EntityType.PLACE`, `address`) | Store, bridge and family sharing done. NOT DONE: a way to enter one (spoken "remember my temple is in Mylapore" needs new vetted EN/TA/HI template lines; family relay needs a route). | M3 |
| C11 | Supersede, never overwrite | IMPLEMENT | DONE-UNVERIFIED | — | `valid_to`/`supersedes` in `MemorySchema.kt` v2; `MemoryStoreTest` (`ad1db81`) | Forget removes every version. v1 to v2 upgrade not run on a device. | 7 |
| C12 | Forget a fact | REUSE | COMPLETE (M1.5, Samsung) | — | `MemoryStore.forget`, `L/companion/memory/memory_intercept.dart` | Revoke wipe NOT MEASURED on the device. | — |
| C13 | Context X-ray | ADAPT | DONE-UNVERIFIED (page only) | B | "How Saarthi remembers" on `family-web/app/remembers/page.tsx`; `GET /v1/family/{id}/context-traces` | Shows traces only when turns are recorded, which is Maga mode (M6); empty note otherwise. | M2 |
| C14 | Memory graph for the family | ADAPT | DONE-UNVERIFIED | B | `GET /v1/family/{id}/memory/graph`; `family-web/app/memory/page.tsx`, `app/remembers/page.tsx`, `components/memory/`, `lib/memory.ts` (+ `memory.test.ts`), proxy allowlist (`lib/proxy.test.ts`) | Only facts she saved, only with `memory_family_share` ON (default OFF). Browser-checked at 1280 and 375 on a throwaway backend. | M2 |
| C15 | Family fact editor | ADAPT | DONE-UNVERIFIED (partial) | A | `/contact-number`, `/profile` in `B/companion/family/router.py` | The family edits only what they entered. | 2 |
| C16 | Today's dose status in context | ADAPT | DONE-UNVERIFIED | — | `MedQuestionRouter` status answer; test `didITakeAnswersFromTodaysDoseLogOnly` (`72d47ee`) | Answered on the phone from the dose log; never given to the LLM. | 1 |
| C17 | Action references ("that video again") | IMPLEMENT | DONE-UNVERIFIED | A | `L/companion/lesson_again.dart` (+ `test/companion/lesson_again_test.dart`), rewrite in `chat_screen.dart` `_sendMessage` | "That lesson again" (EN/TA/HI, TA/HI NEEDS NATIVE REVIEW) becomes the prompt of the newest VERIFIED curriculum lesson from TaskOutcomeLog; otherwise the text goes on unchanged. On the phone only. | M3 |
| C18 | Memory benchmarks | IMPLEMENT | DONE-UNVERIFIED | A | `eval/memory/resolver_cases.json` (30 cases EN/TA/HI), `MemoryResolverBenchTest.kt` writes `eval/memory/RESULTS.md` | EN 12/12, HI 9/9, TA 8/9 (Tamil-script name with a vowel-ending suffix, "மீனாவுக்கு", still missed). The bench found "the doctor" unresolved in all three languages and Hindi पोते: added to `AliasSeeds`. Gate: at least 80% per language. TA/HI cases NEED NATIVE REVIEW. | M3 |
| C19 | Assistant lines never extracted | REUSE | DONE-UNVERIFIED | — | no extraction exists | Keep as an invariant test when any extraction lands. | 7 |

## D. Expert system

| ID | Maga feature | Class | Status | Tier | Saarthi location and tests | Acceptance or gap | Phase |
|---|---|---|---|---|---|---|---|
| D01 | Expert card schema | ADAPT | DONE-UNVERIFIED | A | `B/app/companion/experts/` `catalog.py` (pydantic, `yaml.safe_load`, extra=forbid) | Lesson pack: skills are KB recipes or spoken tips, never-rules, refuse lines EN/TA/HI, eval cases in the card. Tier C cards load only with SAARTHI_MAGA_MODE=1 (none shipped). | M4 |
| D02 | Per-parent routing | ADAPT | DONE-UNVERIFIED | A | `PUT /v1/family/{id}/experts/{name}`, `expert_settings` column (migration 0015) | Packs on/off per household, OFF by default. | M4 |
| D03 | Health expert with citations | EXCLUDE | EXCLUDED | C | `med.decline*` templates | Saarthi gives no medical answers; label-only answers stay. | — |
| D04 | Never skip or double a dose | ADAPT | DONE-UNVERIFIED | — | `MedQuestionRouter` decline; tests `otherMedicalQuestionsAreDeclinedWithAnOfferToCallFamily`, `negationsQuestionsAndClosedDosesNeverMarkTaken` | Any dose-amount question is declined with a family call offer. | 1 |
| D05 | Rides expert | ADAPT | DONE-UNVERIFIED | A | `B/app/companion/experts/` `cards/ride.yaml` | Find the way (maps.directions), auto or cab, ride safety tips; never books or pays. 10 eval cases pass. TA/HI NEEDS NATIVE REVIEW. | M4 |
| D06 | YouTube expert | ADAPT | DONE-UNVERIFIED | A | `B/app/companion/experts/` `cards/youtube.yaml` | Find video, captions, follow channel (yt.* recipes), ads tips; refuses Premium and paying. 12 eval cases pass. | M4 |
| D07 | Groceries expert | DEFER | DEFERRED | B | none | Payment-adjacent; the Life-admin Library is deferred until approved. | 9 |
| D08 | Finance (bank SMS) | EXCLUDE | EXCLUDED | C | none | Reading bank SMS. | — |
| D09 | Expert Maker | ADAPT | DONE-UNVERIFIED | A | `POST /v1/family/{id}/experts/draft` | Returns a draft card as YAML; never stored or published. Skills must be existing lessons. A person adds words, titles and TA/HI before publishing. | M4 |
| D10 | Blind evaluation | IMPROVE | NEEDS OWNER | A | `eval/scam/blind/README.md` (protocol), `cases.template.jsonl` | Protocol and shape only. The set must be collected and labelled by people outside the build team; the coding agent must not write it. | M3 |
| D11 | Expert use log | ADAPT | DONE-UNVERIFIED | A | `POST /v1/family/phone/experts/{name}/used`, `GET .../experts/{name}/uses` | Counts only, only while the pack is on, capped. The phone does not call it yet. | M4 |

## E. Family web dashboard

The dashboard is `B/web/family.html` (vanilla HTML/JS, EN/TA/HI, caregiver token in `localStorage`); routes are in `B/api/v1/family.py`, `B/companion/family/router.py` and `B/api/v1/companion_events.py`.

| ID | Maga feature | Class | Status | Tier | Saarthi location and tests | Acceptance or gap | Phase |
|---|---|---|---|---|---|---|---|
| E01 | Parent overview and status sentence | REUSE | DONE-UNVERIFIED | — | `family.html` header and brief | — | 2 |
| E02 | Daily brief | REUSE | DONE-UNVERIFIED | — | `B/companion/family/brief.py`, `GET /v1/family/{id}/brief` | Template text only. | 2 |
| E03 | Day arc with dose rings | IMPROVE | DONE-UNVERIFIED | — | `family-web/` day view renders dose rings (`389db4d`) | Local browser check only; not deployed. | 2 |
| E04 | Medicine management by the family | IMPLEMENT | DONE-UNVERIFIED (add) | A | `B/companion/family/medicine.py` (`POST /v1/family/{id}/medicine`, relay on `poke/poll`, migration 0014; `test_family_medicine.py`), `L/companion/family/family_link_api.dart` `FamilyMedicine`, `app_shell.dart` saves via `med.upsert` source `family`; `family-web/components/add-medicine.tsx` | Server relays once and forgets; phone saves a FAMILY reminder, which rings only with `medicine_from_family` ON. Same label rule (no long digit runs). Edit by id is supported by the API; the website offers add only. Browser-checked website to poll; no device run. | M3 |
| E05 | Ask about the parent | REUSE | DONE-UNVERIFIED | — | `ask.py`, `POST /v1/family/{id}/ask` | — | — |
| E06 | Family tasks with progress | REUSE | DONE-UNVERIFIED | — | `tasks.py` | Lessons only. | 6 |
| E07 | Live screen view | EXCLUDE | EXCLUDED | C | privacy pill on the page | — | — |
| E08 | Ride card with OTP | EXCLUDE | EXCLUDED | C | none | — | — |
| E09 | Memory graph and facts | ADAPT | DONE-UNVERIFIED | B | `family-web/app/memory/page.tsx`, `app/remembers/page.tsx`, `components/memory/`, `lib/memory.ts` (+ `memory.test.ts`), proxy allowlist (`lib/proxy.test.ts`) | Graph + list with Hide, EN/TA/HI (TA/HI NEEDS NATIVE REVIEW); 403 "sharing is off" note when consent OFF. | M2 |
| E10 | Conversation history | EXCLUDE | EXCLUDED | C | none | No transcripts reach the family. | — |
| E11 | Alerts and history | REUSE | COMPLETE (L5 SSE, Samsung) | A | `companion_events.py` (`before` paging, M2), `#alerts`, `#highBanner`; `family-web/app/history/page.tsx`, `lib/history.ts` (+ test) | Sticky banner NOT MEASURED on the device. M2 adds the website History page (by day, filters, Show older); that page is DONE-UNVERIFIED, browser-checked at 1280 and 390. | M2 |
| E12 | Daily letters | IMPLEMENT | DONE-UNVERIFIED | — | stored daily letters; `tests/companion/test_family_letters.py` (`55fb6c2`); `family-web/app/letters` | One template brief per household per day, newest first. | 2 |
| E13 | Expert catalog and toggles | ADAPT | DONE-UNVERIFIED | B | `family-web/app/lessons/packs/page.tsx`, `components/packs/`, `lib/packs.ts` (+ `packs.test.ts`), proxy allowlist | Lesson-pack catalog with per-parent on/off (default OFF), what each pack teaches and refuses, and a draft-only pack maker. Browser-checked at 1280 and 390 on a throwaway backend. Commit b38973d. | M4 |
| E14 | Family settings, parent management | IMPROVE | DONE-UNVERIFIED | A | profile route; `POST /v1/family/{id}/leave` (`tests/companion/test_family_members.py`); `family-web/app/settings/page.tsx` "Stop following" | Disconnect was already on the website (B31 work); her settings stay on the phone. Parent's name still comes from the phone's elder name (the 2026-12-11 test saw "Elder"). | 2 |
| E15 | QR and six-digit pairing | REUSE | COMPLETE (L2, Samsung) | — | `family_pair_screen.dart`, `/v1/family/pair/*` | — | — |
| E16 | Chat dock: ask or task | IMPROVE | DONE-UNVERIFIED | A | `family-web/components/dock/`, `lib/dock.ts` (+ `dock.test.ts`), `components/shell.tsx` | One box on every page except pairing. Rules send questions to ask and teach requests to a lesson offer; the family member taps "Send lesson" before anything is sent. History per parent in sessionStorage. Browser-checked at 1280 and 390 on a throwaway backend. | M2 |
| E17 | Telegram alerts | DEFER | BLOCKED | B | none | Owner decision on a third-party channel; Web Push (L10) is the alternative. | 2 |
| E18 | Demo and presentation mode | IMPROVE | DONE-UNVERIFIED | — | phone `demo` build type; dashboard demo household hardcoded in `family.py` | — | 2 |
| E19 | Onboarding ticks | IMPLEMENT | DONE-UNVERIFIED | A | `B/companion/family/setup.py` (+ `tests/companion/test_family_setup.py`), migration 0016; `L/companion/family/setup_report.dart` (+ `test/companion/setup_report_test.dart`), `app_shell.dart`, voice test `onHeard`; `family-web/components/setup-ticks.tsx`, `lib/setup.ts` (+ test), proxy allowlist | Five yes/no steps (Maga's ONBOARD_STEPS) reported while paired, on change and every 30 min; ticks on `/pair`. Revoke clears them. Browser-checked at 1280 and 390 on a throwaway backend. | M3 |
| E20 | Remind now | IMPROVE | DONE-UNVERIFIED | — | `POST /v1/family/{id}/remind-now`, `/v1/family/poke/poll`, `L/companion/family/family_poller.dart`; tests `remind now from the family is spoken with the cleaned label (E20)`, `a blank remind-now label says nothing` | Was BROKEN: the server cleared the poke on poll and no phone code read it, so every press was lost. Fixed in `621f854`: the phone speaks `family.remind_now` with the family's label. Gaps: only while the app is open (15 s poll); no card. | 1 |
| E21 | Context X-ray page | ADAPT | DONE-UNVERIFIED (page only) | B | section of `family-web/app/remembers/page.tsx` | See C13. | M2 |
| E22 | Nudges with evidence | IMPLEMENT | DONE-UNVERIFIED | — | same as B21; "Why?" on each nudge in `family-web/` (`2a22267`, `389db4d`) | Evidence shown on request. | 2 |
| E23 | Parent switcher | IMPLEMENT | DONE-UNVERIFIED | — | `family-web/lib/parents-context.tsx` switcher (`389db4d`, `e15d9e9`) | One token per parent, kept in the browser. | 2 |

## F. Developer infrastructure

| ID | Maga feature | Class | Status | Tier | Saarthi location and tests | Acceptance or gap | Phase |
|---|---|---|---|---|---|---|---|
| F01 | Docker Compose with keyless mock | IMPROVE | DONE-UNVERIFIED | — | `docker-compose.yml` passes `SAARTHI_MOCK` through (default `false`); `docker compose config -q` passes | Opt-in: `SAARTHI_MOCK=1 docker compose up`. Turning mock on automatically when no key is set would change `config.py` behaviour that existing tests rely on, so it was not done. A keyless `docker compose up` run is NOT MEASURED. | 0 |
| F02 | Contracts doc | REUSE | DONE-UNVERIFIED | — | `docs/contracts.md` | Updated for `med.route` kind `taken`. | 0 |
| F03 | Offline test suites | REUSE | DONE-UNVERIFIED | — | `backend/tests`, `mobile/test`, Android unit tests | Baselines in `docs/companion/baseline_04_05_06.md`. | — |
| F04 | Benchmarks with results | REUSE | DONE-UNVERIFIED | — | `eval/REPORT.md`, `scripts/latency_report.py` | — | — |
| F05 | Terminal persona harness | IMPLEMENT | DONE-UNVERIFIED | A | `scripts/persona_chat.py` (+ `backend/tests/test_persona_chat.py`) | Interactive or `--say` scripted turns through the real intent/answer nodes; offline stub LLM by default, `--live` for the configured client. | M3 |
| F06 | Key checker that never prints keys | REUSE | DONE-UNVERIFIED | — | `scripts/doctor.sh`, `doctor.ps1`, `scripts/check_secrets.py` | — | — |
| F07 | Android setup and adb driver | REUSE | DONE-UNVERIFIED | — | `scripts/dev_phone.ps1` | — | — |
| F08 | CI | IMPROVE | DONE-UNVERIFIED | — | `.github/workflows/ci.yml` push trigger now includes `companion-layer` | YAML parses; no CI run observed (the branch was not pushed in this work). | 0 |
| F09 | Videos as code | EXCLUDE | EXCLUDED | C | none | Out of scope for the product. | — |
| F10 | Fictional seed family | IMPROVE | DONE-UNVERIFIED | — | demo payload in `family.py` (Meena, Sundar, Karthik) | Seed through the database, not a hardcoded response. | 2 |
| F11 | Decision log | REUSE | DONE-UNVERIFIED | — | `docs/decisions.md` | — | — |

## Totals

| Class | Count |
|---|---:|
| REUSE | 46 |
| IMPROVE | 24 |
| IMPLEMENT | 17 |
| ADAPT | 26 |
| DEFER | 14 |
| EXCLUDE | 17 |
| **Total** | **144** |

| Status | Count |
|---|---:|
| COMPLETE | 9 |
| DONE-UNVERIFIED | 84 |
| BLOCKED | 3 |
| BROKEN | 0 |
| DEFERRED | 13 |
| EXCLUDED | 17 |
| NOT IMPLEMENTED | 18 |
| **Total** | **144** |

## Change log

| Date | Commit | IDs | Change |
|---|---|---|---|
| 2026-12-11 | M3 C09/C10 | C09, C10 | Typed memory items (place, routine, like) on the phone with the person rules; bridge and Dart API; family snapshot carries them. Kotlin companion 226 passed; Flutter memory_items 2. Entry UI for places still open. |
| 2026-12-11 | M2 history | E11, E14 | Website History page (events by IST day, Medicines/Safety/Lessons filters, Show older via new `before` cursor on the events route; proxy allows `before`). E14 recorded: disconnect already shipped. Backend events API 28; family-web 55. |
| 2026-12-11 | M3 E19 | E19, B22 | Phone setup ticks: `POST /v1/family/phone/setup` (device JWT) and `GET /v1/family/{id}/setup` (caregiver; 403 wrong household); phone `SetupReporter` on the family poll; ticks on `/pair`. Pairing copy fixed to the real phone path (Settings, Connect family) from the 2026-12-11 real-user test. Backend companion 192; Flutter companion 84 + onboarding/shell 80; family-web 52. No device run. |
| 2026-12-11 | M2 E16, M4 E13 | E13, E16 | Chat dock on every page (ask or lesson offer by rules, confirm before sending); lesson-pack page from b38973d recorded. family-web 50 tests, tsc, eslint, next build clean. Browser pass at 1280/390 against a throwaway SQLite backend. |
| 2026-12-11 | M4 backend | D01, D02, D05, D06, D09, D11 | Lesson packs (youtube, ride), per-household on/off (default OFF), use counts, Expert Maker drafts; 403 for the wrong household on every family route. Security review: no CRITICAL/HIGH; row lock, card cache and use cap added. Commit a6c1950. |
| 2026-12-11 | M3 D10 | D10 | Blind-set protocol and template; the set itself needs the owner. |
| 2026-12-11 | M3 C18 | C18 | Memory resolver benchmark EN/TA/HI; doctor and पोते aliases added after it found them missing. |
| 2026-12-11 | M3 F05 | F05; A25, A28 deferred | Persona harness script. A25/A28 deferred: the KB seed is pinned at 35 tasks with at least 10 utterance variants per language bucket and must be verified on a device before use, so new lessons need the utterance pipeline and a device run. |
| 2026-12-11 | M3 C17 | C17 | "That lesson again" resolves on the phone to the last verified lesson. Flutter companion 79; chat/shell/flow 32. |
| 2026-12-11 | M3 E04 | E04, B23 | Family adds a medicine reminder on the website; server relays it once on poke/poll; phone saves it as a FAMILY reminder. Backend companion 174; Flutter companion 76; family-web 35. |
| 2026-12-11 | M3 B22 | B22 | Phone sends `skill_learned` when a lesson is verified; website already words it "Learned: ...". Android unit suite 769 passed. No device run. |
| 2026-12-11 | M2 | C13, C14, E09, E21 | Website Memory pages (graph, facts with Hide, how-it-remembers) behind `memory_family_share`; proxy allows the memory routes and DELETE of one fact; fact text names her, never the install id; phone snapshot no longer sends contact numbers (the server's number guard refused them). family-web 35 tests; backend companion 168; Kotlin companion 211. Browser check on a throwaway backend; no device run. |
| 2026-12-11 | `fd26dec`..M1 | C06, C07, C08, C14 | Maga full port M1: context engine ported to `backend/app/companion/context_engine/` (split under 800 lines); family memory routes behind new consent `memory_family_share` (default OFF; migration 0013); phone `MemoryShareSync` sends snapshots, consent off and revoke wipe the server file; Settings toggle. Backend companion 168 passed; Kotlin companion 211 passed; Flutter `test/companion` 75 passed. No device run. |
| 2026-12-11 | M0 | F-series | Maga full port, Phase M0: `maga` Android build type with `src/maga/` and `BuildConfig.MAGA_MODE`; backend `SAARTHI_MAGA_MODE` (default off); `scripts/check_release_permissions.sh`; Tier column added to every row. |
| 2026-12-11 | `4749370`..`ad1db81` | B10, A02, B31, E12, B21, E22, E03, E23, B03, A09, A07, A06, A18, A10, A40, A38, A35, C05, C11 | Maga parity plan P1–P14 (`docs/companion/MAGA_PARITY_PLAN.md`), plus the `family-web/` website. All DONE-UNVERIFIED: tests only, no device run. Backend 560 passed (3 baseline failures); Kotlin 755 passed; Flutter 495 passed (36 baseline golden failures); family-web 28 passed. |
| 2026-12-10 | `621f854` | E20 | "Remind now" was silently dropped on the phone; now spoken. Flutter `test/companion` 61/61. |
| 2026-12-10 | `2464f32` | A30, D04 | Review fixes: false-taken holes (time, rules, negations, other person, other medicine), another-dose decline, engine-confirmed reply. Kotlin companion 192 tests, 0 failures. |
| 2026-12-10 | `4bf500a` | F01, F02, F08 | Tracker created (144/144 IDs, checked by script); `SAARTHI_MOCK` compose passthrough; CI on `companion-layer`; `docs/contracts.md` sections 7 and 9 updated for `taken`. |
| 2026-12-10 | `72d47ee` | A30, C16, D04 | "I took it" closes the open dose on the phone; "did I take it?" is answered from today's log. Kotlin `MedQuestionRouterTest` 13/13, `MedBridgeTest` 9/9, `TemplateLinesTest` 5/5; Flutter `test/companion` 59/59. No device run. |

## Owner decisions needed

1. A24: is a media-key event (pause, next) an action Saarthi may take for her, or must she tap the on-screen control?
2. A04: may a wake-word spike run (always-on mic, battery, model licence)?
3. B28: may family photos be stored on the server for her photo lessons?
4. E17: may alerts go to Telegram, or only Web Push and the dashboard?
5. A36: which consent key covers proactive routine offers?
6. `docs/MAGA_PORT_PLAN.md` and `docs/MAGA_INTEGRATION_REPORT.md` are deleted in the working tree but not committed. Keep the deletion or restore them?
