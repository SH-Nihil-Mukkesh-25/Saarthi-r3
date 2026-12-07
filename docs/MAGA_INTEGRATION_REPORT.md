# Maga Integration Report (`Saarthi-r3`)

> **Scope:** Adaptation of verified architectural ideas from **Maga** ([SiddarthAA/maga](https://github.com/SiddarthAA/maga), MIT) into Saarthi on branch `integrate/maga`, preserving Saarthi's strict **Guide-Mode-Only** phone-teacher invariant (the user performs every physical tap).

---

## 1. What Was Ported (`B0`–`B9`)

| Area | Key Capability | Primary `Saarthi-r3` Modules |
|---|---|---|
| **B0: Groq Reliability & Honesty** | `Retry-After` cooldowns, per-model TPM/RPM `_ModelBucket`, failover (`openai/gpt-oss-20b`, `120b`, `qwen3.8-27b`), `/v1/health` usage telemetry, honest EN/TA/HI `429` `SpeakDirective` (no silent WhatsApp fallback) | `backend/app/llm/groq.py`, `backend/app/agent/nodes/plan.py`, `backend/app/agent/prompts/messages.py`, `backend/app/api/v1/health.py` |
| **B1: Universal Screen Understanding (`P-1`–`P-6`, `m5`)** | `P-2` window & IME chrome filtering; `P-1` clickable-container text merging before `Redactor.kt`; `P-3`/`P-4` compact element-id serialization & prompt-injection delimiters; `P-5` dialog/permission blocker recovery; `P-6` scroll/content hash tracking; route memory & safe app/settings intent shortcuts | `ScreenNormalizer.kt`, `SnapshotBuilder.kt`, `Redactor.kt`, `BlockerDetector.kt`, `LiveBoundsTracker.kt`, `SafeIntentShortcuts.kt`, `backend/app/agent/nodes/{live_agent,resolve,recover}.py`, `backend/app/agent/prompts/sanitization.py`, `backend/app/nav/memory.py` |
| **B2: Teaching Layer (`T1`–`T5`)** | `T1` short `why_this_step` rationale, `T2` `TeachingHintPolicy.kt` fading hints, `T3` safe try-yourself replay, `T4` completion recap (`Show again` / `Slower`), `T5` verified `15`-task EN/TA/HI Starter Curriculum | `prompts/teaching.py`, `starter_curriculum.py`, `starter_curriculum.dart`, `starter_curriculum_screen.dart`, `TeachingHintPolicy.kt`, `StepCardView.kt`, `OverlayManager.kt` |
| **B3: Keyless Mock & Latency Telemetry** | `SAARTHI_MOCK=1` deterministic `StubGroqClient`, text-free JSONL stage telemetry (`latency.py` + `scripts/latency_report.py`), `800 ms` WebSocket early waiting ack after `StreamAckMsg` | `llm/stub.py`, `llm/factory.py`, `integrations/groq_stt.py`, `core/latency.py`, `api/v1/sessions.py`, `scripts/latency_report.py` |
| **B4: Elder UI/UX Audit** | `>=48dp` pills/chips/overlay actions, `>=56dp` primary buttons (`2.0x` `textScaler` safe), `18sp` / `4`-line overlay captions, WCAG `>=4.5:1` orb contrast (`#9C4B18`/`#6B3813`), TalkBack `home_ready_badge`, `Continue:` shortcut | `home_screen.dart`, `chat_screen.dart`, `SaarthiOverlayTheme.kt`, `StepCardView.kt` |
| **B5: Zero-SMS EN/TA/HI Scam Guard** | Digital arrest, fake KYC, `.apk` sideloading, prize/lottery, and OTP/QR hold/warning rules with `fast` (`20B`) weak-signal escalation (`0` LLM calls on clear scams/safe tasks) using only visible/shared text | `ScamGuard.kt`, `SaarthiAccessibilityService.kt`, `prompts/scam_guard.py`, `nodes/intent.py` |
| **B6: Warm AI Persona & Indic TTS** | AI-transparent persona, warm medical decline (doctor/family referral + Clock/Call phone-teaching chips), Tamil/Devanagari phonetic UI loanword expansion right before Android `TextToSpeech` playback | `prompts/persona.py`, `prompts/system_v1.py`, `nodes/intent.py`, `IndianLanguageScript.kt`, `TtsSpeaker.kt` |
| **B7: Multi-App & Adversarial Evals + Honest Report** | `30`-task (`10` apps x `EN/TA/HI`) multi-app suite + `22`-case `5`-pillar adversarial suite integrated into `eval/report.py` & `eval/REPORT.md` | `eval/multi_app/runner.py`, `eval/adversarial/runner.py`, `eval/report.py`, `eval/REPORT.md` |
| **B8: Opt-In `/family` & Local Medicine Check-Ins** | Passwordless 6-digit / `saarthi://pair` pairing, aggregate `/family` dashboard with seeded `demo_meena_sundar`, device-only `MedRemindersStore`, `family_consent_switch` defaulted `OFF`, instant `/revoke` purge | `api/v1/family.py`, `db/models.py`, `web/family.html`, `docs/PRIVACY.md`, `med_reminders.dart`, `preferences_screen.dart` |
| **B9: Architecture & Decisions** | Updated `ARCHITECTURE.md` with `6` validated Mermaid diagrams and Decisions `D6`–`D11` | `docs/ARCHITECTURE.md`, `docs/decisions.md` |

---

## 2. Measured Impact & Cost Check (Our Stack Only)

- **Added Vendor Spend (`$0`):** Retained Groq (`openai/gpt-oss-20b`, `120b`, `qwen3.8-27b`, `whisper-large-v3-turbo`); rejected OpenAI, ElevenLabs, and AWS.
- **Screen & Prompt Efficiency (`Saarthi-r3` measurements):**
  - `P-1` container merging cut captured nodes `19 -> 12` (`-36.8%`, `2/2` target hits).
  - `P-3/P-4` compact serialization cut `tasks_50` live-agent prompt size from `724.4 -> 406.4` chars (`-43.9%`, `181.1 -> 101.6` est tokens/step across `50/50` tasks).
  - `multi_app` deterministic eval (`30/30` tasks, `60/60` steps) averaged `0.83` LLM calls/task and `100.2` est tokens/step (`p50=0.57 ms`, `p95=10.19 ms`, `0` safety violations) because `SafeIntentShortcuts`, Navigation KB, and Route Memory bypass LLM calls where applicable.
- **Live Groq Probe Comparison (`scripts/multi_app_probe.py --live`):**
  - **Before (`A2`, `--pause-ms 600`):** `48` LLM calls, `29,576` tokens, `9` `429`s (`p50=2802.3 ms`, `p95=6039.44 ms`); intent `429`s dropped silently to HTTP `200` `fast_path_only`; STT `groq:whisper-large-v3-turbo` HTTP `200` in `1401.66 ms` (`Wispr` key unset -> `503`).
  - **After (`B7`, `--pause-ms 250` burst):** `27/30` planned, **3 honest `SPEAK` misses** (`map_ta`, `cam_ta`, `ig_hi`), `17` `429` cooldowns (`76` calls, `52,278` tokens, `p50=7191.01 ms`, `p95=14544.28 ms`), **0** silent WhatsApp hallucinations, and `10/10` honest EN/TA/HI `SPEAK` responses under injected intent-`429` load; live STT check `5373.56 ms`.

---

## 3. What Was Rejected and Why

1. **"Drive the Phone" Accessibility Automation (`performAction`, `dispatchGesture`, `performGlobalAction`, `ACTION_CALL`, `upi://`):** Rejected. Violates Saarthi's core teaching mission ("user taps every control") and Play Accessibility policy; prevented by `scripts/check_guide_only.sh`.
2. **Paid Cloud Vendors (OpenAI, ElevenLabs, AWS) & Unapproved STT Provider Swap:** Rejected on per-user cost grounds and scope discipline.
3. **Background SMS / Notification Permissions (`RECEIVE_SMS`, `READ_SMS`, `NotificationListenerService`):** Rejected on Play policy and user-privacy grounds; replaced with visible/shared-text-only `ScamGuard`.
4. **Medical / General Chatbot Q&A:** Rejected so Saarthi never gives clinical advice; health questions decline warmly with doctor/family referral plus optional Clock/Call teaching chips.
5. **Maga Branding, Persona Copy, Images & Upstream Benchmark Numbers:** Excluded; every metric in Saarthi docs comes from Saarthi's own runs.

---

## 4. `DONE-UNVERIFIED` — Manual On-Device & Live-Key Checks Required

Automated unit, widget, API, offline eval, and guide-only checks cover code correctness without physical hardware. Run these checks manually on an Android phone + live `GROQ_API_KEY` before live stage demos:

1. **P0 Multi-App Live Guidance (`B0`, `B1`, `B9`):** Say *"Find nearest pharmacy on Maps"*, *"Open Display settings"*, and *"Send a voice note on WhatsApp"* across EN/TA/HI; verify merged highlights, dialog blocker dismissal (`BlockerDetector`), scroll advancement (`LiveBoundsTracker`), and zero automated taps.
2. **Rate-Limit & Latency UX (`B0`, `B3`):** Burst consecutive live queries to trigger Groq `429` cooldown and verify Saarthi speaks the honest EN/TA/HI wait message (never a fake WhatsApp plan); verify `800 ms` WebSocket slow-turn waiting bar (`ChatScreen`) and inspect `python scripts/latency_report.py` after running `SAARTHI_MOCK=1`.
3. **Teaching Layer & Elder UI (`B2`, `B4`):** Walk through two `T5` starter tasks end-to-end with Android **Font Size Largest** + **Display Size Largest** and **TalkBack** enabled; verify `48dp`/`56dp` targets, `18sp` captions, `Show again` / `Slower` completion controls, and `T3` safe replay without auto-tapping.
4. **Scam Guard & Indic TTS (`B5`, `B6`):** View a test screen showing *"Your KYC expired, download support.apk"* to verify `ScamGuard` hold/warning without SMS permissions; test `ta-IN` (`"Settings திறக்கவும்"`) and `hi-IN` (`"Wi-Fi चालू करें"`) TTS pronunciation; ask *"Should I take two paracetamol tablets?"* and tap *Set medicine alarm in Clock*.
5. **Opt-In Family Flow (`B8`):** In `PreferencesScreen`, confirm `family_consent_switch` defaults `OFF`, opt in, claim the 6-digit code in `GET /family`, trigger `"Remind now"`, verify `0` transcripts/screen text appear on `/family`, and verify `/revoke` clears caregiver access and reminders.

---

## 5. Honest "What a Judge Could Try in the Demo"

- **Zero-Key Offline / Live Dashboard Flows:** Start backend with `SAARTHI_MOCK=1` and walk any starter task cleanly, inspect `/v1/health` token metrics, or open `GET /family` to view seeded household `demo_meena_sundar` (**Meena**, **Sundar**, **Karthik**), 6-digit pairing, and `"Remind now"`.
- **Safe Teaching & Boundaries (Phone + Key):**
  - Pick or speak a task in English, Tamil, or Hindi (e.g., *Increase font size in WhatsApp*, *Set an alarm in Clock*, *Open Wi-Fi Settings*).
  - Intentionally tap the wrong control or leave a permission popup open -> watch blocker recovery / Back cue.
  - Ask a scam question (*"Police digital arrest call asking for OTP"*) -> calm hold, zero SMS permissions.
  - Ask a medicine question (*"How many tablets for fever?"*) -> warm decline + *Set medicine alarm in Clock*.
  - Ask for payments/UPI/OTPs -> strict `HOLD` refusal.
- **Known Live Caveats to Expect Under Stress:**
  - Rapid-fire live queries within a few seconds on Groq free/tier limits can trigger `429` cooldowns (`p95 ~14.5 s` in our 250 ms stress probe) where Saarthi honestly asks the user to wait rather than guessing.
  - Live `groq:whisper-large-v3-turbo` STT latency depends on network upload/Groq queue (`1.4 s`–`5.4 s` measured) and Tamil transcription accuracy improves with `GROQ_STT_MODEL=whisper-large-v3`.
  - Apps protected by Android **App Lock** or banking `FLAG_SECURE` windows intentionally hide UI content (`HOLD`).
