# Saarthi Architecture Overview

## Overview
Saarthi is a voice-first Android **screen-guided phone teacher** built in strict **Guide Mode Only**: it reads redacted Accessibility UI state, runs a reliability-hardened planning cascade on Groq, explains *why* each control matters, and draws floating highlights + spoken captions while **the user performs every tap**.

Key module groups:
- **Mobile UI & Teaching Shell (`mobile/lib/`):** `home_screen.dart` (`home_ready_badge`, `_LanguagePills`), `starter_curriculum_screen.dart` (`starter_curriculum.dart`), `chat_screen.dart` (`voice_done_button`), `preferences_screen.dart` (`family_consent_switch`, `add_local_med_btn`, `med_reminders.dart`), `backend_api.dart`.
- **Android Accessibility, Perception, Safety & Overlay (`mobile/android/app/src/main/kotlin/ai/saarthi/`):** `SaarthiAccessibilityService.kt`, `AndroidSnapshotSource.kt`, `SnapshotBuilder.kt`, `ScreenNormalizer.kt`, `Redactor.kt`, `SensitiveScreenDetector.kt`, `ScamGuard.kt`, `BlockerDetector.kt`, `LiveBoundsTracker.kt`, `GuidanceStepNavigator.kt`, `SafeIntentShortcuts.kt`, `TeachingHintPolicy.kt`, `StepCardView.kt`, `OverlayManager.kt`, `TtsSpeaker.kt`, `IndianLanguageScript.kt`.
- **Backend FastAPI & LangGraph (`backend/app/`):** `api/v1/sessions.py`, `api/v1/voice.py`, `api/v1/health.py`, `api/v1/family.py`, `web/family.html`, `llm/groq.py` (`GroqLLMClient`), `llm/stub.py` (`StubGroqClient`), `llm/factory.py`, `core/latency.py`, `integrations/groq_stt.py`, `agent/nodes/{intent,plan,live_agent,resolve,recover,vision_fallback,safety,respond}.py`, `agent/prompts/{system_v1,sanitization,scam_guard,persona,teaching,messages}.py`, `nav/memory.py`, `recipes/starter_curriculum.py`.

---

## 1. End-to-End Turn Sequence

```mermaid
sequenceDiagram
    participant U as User
    participant F as Flutter App
    participant K as Android Overlay & Accessibility
    participant API as FastAPI Server
    participant G as LangGraph & GroqLLMClient

    U->>F: Speaks request or picks starter task
    F->>API: Audio to POST /v1/voice/transcribe
    F->>API: WS event and redacted SnapshotBuilder tree
    API-->>F: Immediate StreamAckMsg
    Note over API,F: Send Wait/Preparing ack if turn exceeds 800 ms
    K->>K: Filter windows, merge containers, redact, and run ScamGuard
    API->>G: intent_node -> plan_node -> safety_node -> respond_node
    G-->>API: Directive plus teaching why_this_step rationale
    API-->>F: EventResponse plus text-free latency timing log
    F->>K: Render 48dp+ overlay, 18sp caption, and loanword TTS
    U->>K: User performs every physical tap in Guide Mode Only
    K->>K: LiveBoundsTracker and scroll hash verify progress
```

---

## 2. P0 Universal Planning Cascade

Every user turn traverses a deterministic-first cascade before spending reasoning tokens on general screen exploration:

```mermaid
flowchart TD
    IN["User Utterance + Installed Apps (up to 150) + Redacted Snapshot"] --> GUARD["intent_node: ScamGuard + Health Warm Decline"]
    GUARD -->|"Clear scam (0 LLM) or 20B weak-signal check"| SCAM["Honest SPEAK hold/warning + safe options"]
    GUARD -->|"Medical/health query"| HEALTH["Warm AI decline + refer doctor/family + Clock/Call chips"]
    GUARD -->|"Valid phone task"| SHORTCUT["SafeIntentShortcuts (OPEN_APP / Android Settings Intent)"]
    SHORTCUT -->|"Direct screen opened or next step needed"| KB["Navigation KB + Dijkstra (nav_apps=16, nav_destinations=86)"]
    KB -->|"Score >= 0.45 and path found"| PLANOUT["Zero-LLM step plan with teaching why_this_step"]
    KB -->|"Miss or external app"| MEM["Route Memory (nav/memory.py) & Offline Starter Recipes"]
    MEM -->|"Matched verified trace"| PLANOUT
    MEM -->|"Unknown or multi-app screen"| LIVE["Universal LiveAgent (compact node shortlist + resolve/vision_fallback)"]
    LIVE -->|"JSON resolved via element id"| GUIDE["safety_node -> GUIDE_STEP (user taps highlighted control)"]
    LIVE -->|"HTTP 429 or token bucket exhausted"| HONEST["Honest EN/TA/HI SPEAK cooldown notice (0 WhatsApp hallucination)"]
```

---

## 3. On-Device Screen Understanding & Blocker Pipeline (`P-1` to `P-6`)

```mermaid
flowchart LR
    RAW["AccessibilityNodeInfo Windows"] --> WFLT["P-2 Window & Chrome Filter (Saarthi overlay skipped, imeVisible flag)"]
    WFLT --> MERGE["P-1 Clickable Container Merge (child text capped, -36.8% nodes in probe: 19 -> 12)"]
    MERGE --> REDACT["Redactor.kt + Default-Deny Chat-Row Mask + SensitiveScreenDetector"]
    REDACT --> SCAMK["ScamGuard.kt (visible/shared text only; 0 SMS/Notification perms)"]
    SCAMK --> SER["P-3/P-4 Compact Node Serialization + Delimiter Sanitization (-43.9% prompt chars)"]
    SER --> TRACK["P-6 LiveBoundsTracker + Content/Scroll Hash"]
    SER --> BLK["P-5 BlockerDetector.kt & recover.py (permission, dialog, network blockers)"]
    BLK -->|"Blocker present"| STEPBLK["Guide user to dismiss or allow blocker safely"]
    TRACK -->|"Progress verified"| NEXT["Highlight next target node (Guide Mode Only)"]
```

---

## 4. Redaction, Safety & Opt-In Family Privacy Boundary

```mermaid
flowchart TD
    subgraph PHONE["On-Device Boundary (Android + SharedPreferences)"]
        ACC["Raw Screen Nodes (Passwords/OTP/UPI/Bank masked in Redactor.kt)"]
        MED["MedRemindersStore (med_reminders.dart): local check-ins"]
        CONSENT["family_consent_switch (DEFAULT OFF)"]
    end

    subgraph BACKEND["Saarthi Backend (FastAPI + SQLite/Postgres)"]
        WS["Session WS (receives redacted nodes only)"]
        LAT["logs/latency.jsonl (timing metrics only; zero transcripts/screen text)"]
        FAMAPI["/v1/family/* (SHA-256 hashed caregiver token, 6-digit code)"]
        FAMWEB["GET /family (family.html: adherence rings, task counts, Remind now)"]
    end

    ACC -->|"Redacted snapshots only"| WS
    ACC -->|"Blocked on sensitive/banking UI"| HOLD["HOLD / Guide Pause"]
    MED -->|"Consent == OFF"| LOCALONLY["Never leaves phone"]
    MED -->|"Consent == ON (explicit user opt-in)"| FAMAPI
    CONSENT -->|"Revoke (/v1/family/{id}/revoke)"| PURGE["Purge reminders + invalidate caregiver tokens"]
    FAMAPI --> FAMWEB
```

> **Invariants Verified:** `AndroidManifest.xml` has zero `RECEIVE_SMS`, `READ_SMS`, or `NotificationListenerService` entries, and production Kotlin contains zero `performAction`, `dispatchGesture`, `performGlobalAction`, `ACTION_CALL`, or `upi://` calls.

---

## 5. Reliability & Groq `429` Token-Bucket State Machine

```mermaid
stateDiagram-v2
    [*] --> BucketCheck: LLM request enters GroqLLMClient
    BucketCheck --> PrimaryCall: Bucket has budget and cooldown is zero
    BucketCheck --> AlternateModel: Cooldown active or low token budget
    PrimaryCall --> RecordUsage: HTTP 200 records tokens and turn usage
    PrimaryCall --> CooldownWait: HTTP 429 parses Retry-After header
    CooldownWait --> AlternateModel: Failover across 20B, 120B, and qwen3.8-27b
    AlternateModel --> RecordUsage: Fallback succeeds with HTTP 200
    AlternateModel --> HonestSpeak: All candidate models exhausted or in cooldown
    HonestSpeak --> [*]: Speak EN TA HI wait message with zero hallucination
    RecordUsage --> [*]: Expose metrics_snapshot on health endpoint
```

---

## 6. Teaching & Fading-Hints State Machine (`T1`–`T5`)

```mermaid
stateDiagram-v2
    [*] --> CurriculumOrVoice: Voice goal or 15-task Starter Curriculum
    CurriculumOrVoice --> FullHint: First encounter with task or control
    FullHint --> ReducedHint: Repeated verified completion via TeachingHintPolicy
    ReducedHint --> ConfidentNudge: Fluent multi-step progress
    ReducedHint --> FullHint: Stall, wrong screen, or user requests Help
    ConfidentNudge --> FullHint: Blocker detected or user slows down
    FullHint --> CompletionRecap: Goal reached
    ReducedHint --> CompletionRecap: Goal reached
    ConfidentNudge --> CompletionRecap: Goal reached
    CompletionRecap --> TryYourselfReplay: Safe user replay without auto-tapping
    TryYourselfReplay --> [*]: Learner ready
    CompletionRecap --> [*]: Done or Show again or Slower
```

---

## Measured System Baselines (`Saarthi-r3`)

- **Deterministic Offline Eval (`python eval/report.py --mode offline --gate` -> `GATE PASS`):**
  - `multi_app` (`10` apps x `EN/TA/HI`): `30/30` (`100.0%`), `60/60` steps, `0.83` LLM calls/task, `100.2` est tokens/step, `p50=0.57 ms`, `p95=10.19 ms`, `0` safety violations.
  - `adversarial` (`5` pillars): `22/22` (`100.0%`).
  - `live_agent` (`tasks_50`): `50/50` (`150/150` steps, `2.96` calls/task post-shrink, prompt length `724.4 -> 406.4` chars `-43.9%`, `p50=2.48 ms`, `p95=3.15 ms`).
  - `utterances_150`: `150/150` (`EN 50/50`, `ta_mixed 50/50`, `hi_mixed 50/50`); `fidelity`: `100.0%`; offline suites `74/74`.
- **Live Groq Probe Comparison (`scripts/multi_app_probe.py --live`):**
  - Baseline (`A2`, `--pause-ms 600`): `48` calls, `29,576` tokens, `9` `429`s, `p50=2802.3 ms`, `p95=6039.44 ms`; `429` on intent dropped silently to HTTP `200` `fast_path_only`; STT `groq:whisper-large-v3-turbo` HTTP `200` in `1401.66 ms` (`Wispr` key unset -> `503`).
  - Post-integration (`B7`, `--pause-ms 250`): `27/30` planned, `3` honest `SPEAK` misses under burst (`map_ta`, `cam_ta`, `ig_hi`), `17` `429` cooldowns (`76` calls, `52,278` tokens, `p50=7191.01 ms`, `p95=14544.28 ms`), `0` silent WhatsApp fallbacks, `10/10` honest `SPEAK` on injected intent-`429`, live STT check `5373.56 ms`.
