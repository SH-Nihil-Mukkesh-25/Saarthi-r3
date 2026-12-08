# UI Rebuild — Stage 0 Baseline (U0)

Date: 2026-12-08 · Branch HEAD `009d0fc` (c1) · Inspection only — **no UI code changed in Stage 0.**

Working tree at inspection time had uncommitted user edits (left untouched):
`mobile/lib/features/preferences/preferences_screen.dart` (family-consent switch moved up),
`mobile/pubspec.lock`, `GeneratedPluginRegistrant.java`, untracked `logs/`.

Companion docs: [UI_AUDIT.md](UI_AUDIT.md) (screen-by-screen audit with screenshots) and
[BUGS.md](BUGS.md) (defect list with file:line).

---

## 1. Current Flutter screens and components

| Screen | File | Reached from | Notes |
|---|---|---|---|
| Onboarding (6 steps: Welcome+language, Accessibility, Overlay, Mic, Notifications, Ready) | `mobile/lib/features/onboarding/onboarding_screen.dart` | `/` route | Runs once (`onboarding_done_v1`); re-shows only a revoked permission step. |
| Consent ("Your Privacy & Safety") | `mobile/lib/features/onboarding/consent_screen.dart` | end of onboarding | Two switches, both default OFF (trace, blurred screen photo). Read-aloud button. |
| Home | `mobile/lib/features/home/home_screen.dart` | `/home` | Title + History/Settings icons; **3 language pill tabs** (target wants a chip + picker grid); setup card; "Ready to help" chip; headline + subtitle; primary *Ask Saarthi / Tap and speak*; outlined *Message Chat*; tonal *First 15 Phone Skills · Practice*; optional *Continue: …*. **No bottom nav.** |
| Chat (doubles as listening + plan/confirm) | `mobile/lib/features/conversation/chat_screen.dart` | Home | Listening = an inline banner (no orb/waveform). Confirm = plan list inside a chat bubble with *Start Guidance / Cancel*. Offline quick-guide cards. |
| First 15 Phone Skills | `mobile/lib/features/home/starter_curriculum_screen.dart` + `core/starter_curriculum.dart` | Home | 15 seeded tasks in tiers; tapping marks "practiced" immediately. |
| History | `mobile/lib/features/history/history_screen.dart` | Home app-bar icon | Pure display widget; Home passes no data → always empty. |
| Preferences ("Settings") | `mobile/lib/features/preferences/preferences_screen.dart` | Home app-bar icon | Language chips, speech rate, caption script, echo, visual fallback, contact names, family consent, medicine check-ins, simple launcher, server URL diagnostics. |
| Simple launcher (native) | `android/.../launcher/LauncherActivity.kt` | Settings | Native Android activity, not Flutter. |

Shared Flutter pieces: `core/app_theme.dart` (`SaarthiColors`, light theme only), `core/app_language.dart`
(`AppLanguage` en/ta/hi, `pickLang`, `LanguageSelectorSection`), `core/saarthi_bridge.dart` (MethodChannel
`ai.saarthi/host`), `core/backend_api.dart` (all HTTP), `core/med_reminders.dart`. Strings are inline
`pickLang(en:, ta:, hi:)` triples — **no ARB/l10n files**; adding a 4th language touches every call site.
Fonts: none bundled (`pubspec.yaml` has no `fonts:`) — Tamil/Devanagari render with the OEM system fallback.

## 2. Native guidance overlay — current windows

All created by `overlay/OverlayManager.kt`. Window type is `TYPE_ACCESSIBILITY_OVERLAY` when the manager
is owned by `SaarthiAccessibilityService`, else `TYPE_APPLICATION_OVERLAY` (fallback path in
`FloatingOverlayService`, which owns a **second** `OverlayManager`).

| Window | View | Size | Flags | Touchable? | Line |
|---|---|---|---|---|---|
| Highlight / spotlight | `HighlightCanvasView` (inner class) | MATCH_PARENT | `NOT_TOUCHABLE \| NOT_FOCUSABLE \| LAYOUT_IN_SCREEN \| LAYOUT_NO_LIMITS`, cutout ALWAYS (R+) | No | OverlayManager.kt:557-585 |
| Step card (instruction **and** controls in one window) | `StepCardView` | 340dp max × WRAP_CONTENT | `NOT_FOCUSABLE \| LAYOUT_IN_SCREEN`, cutout SHORT_EDGES | **Yes (whole card)** | OverlayManager.kt:349-371 |
| Floating orb | `MicBubbleView` | 60dp | `NOT_FOCUSABLE \| LAYOUT_IN_SCREEN` | Yes | OverlayManager.kt:186-231 |
| Circle-to-ask | `CircleSelectionView` | MATCH_PARENT | `LAYOUT_IN_SCREEN \| LAYOUT_NO_LIMITS` (focusable, touchable) | Yes — full screen, intentionally modal | OverlayManager.kt:676-719 |

Observations against the target contract (U8):
- **No dim scrim behind a resolved target.** `scrimPaint` is `argb(24, …)` (~9%) and is drawn only when
  there is *no* target and an off-screen arrow is shown (OverlayManager.kt:865-867, 1131-1132). The class
  KDoc claims "~40% black with target cut-out" (OverlayManager.kt:33) — stale.
- Callout and controls share one touchable window (step card has Repeat, Back, Next, Show again,
  Slower, Stop, move-card, options). Target wants (b) non-touchable callout + (c) small touchable controls.
- Ring: 3.2dp gold stroke + 5.4dp dark contrast stroke + glow (OverlayManager.kt:885-896), min 48×48dp box.
- Reduce motion: `GuidanceConfig.reducedMotion` set from system animator/transition scale
  (SaarthiAccessibilityService.kt:1408) and `areAnimationsRemoved()`; honoured by flight/pulse.
- Orb shown after every Saarthi `paused` lifecycle (main.dart:41, home_screen.dart:80) and never hidden on
  resume; orb lives in two managers (a11y service + fallback service).

Accessibility service config (`res/xml/saarthi_accessibility.xml`): events
windowState/windowContent/windowsChanged/viewScrolled/viewClicked/viewLongClicked/viewTextChanged;
flags includeNotImportantViews, reportViewIds, retrieveInteractiveWindows, requestEnhancedWebAccessibility;
`canTakeScreenshot=true`; notificationTimeout 16ms.

## 3. The live voice path (verified from code + eval/REPORT.md §7)

**Speech-to-text (live): Groq Whisper via the backend — not Wispr.**

```
Home "Ask Saarthi" → ChatScreen(startListening) → SaarthiBridge.recordVoiceClip()
  → native VoiceClipRecorder (16 kHz WAV, SaarthiHostApiImpl.kt:388-392)
  → Flutter SaarthiBackendApi.transcribeVoice() → POST /v1/voice/transcribe (backend_api.dart:372-379)
  → backend app/api/v1/voice.py transcribe_voice → app/integrations/groq_stt.transcribe_wav
     (GROQ_STT_MODEL=whisper-large-v3-turbo)
  → text → sendUtterance → plan
```

- `VoiceController`, `WisprStreamer`, `FallbackRecognizer`, `TokenStore`, `/v1/voice/token` are **not
  instantiated anywhere in production code** (grep for constructors finds only class declarations) — dead
  path. eval/REPORT.md §7: "Wispr key unset → 503", "Groq Whisper confirmed live on phone path".
- Text-to-speech: native `TtsSpeaker` (Android TTS) via `SaarthiBridge.speak/speakAndWait`; backend
  `/v1/voice/tts` exists for Indic voices.
- Voice control during guidance: short utterances (≤4 words) go to `SaarthiBridge.handleVoiceCommand` →
  native `ControlGrammar` before reaching the backend (chat_screen.dart:204-207).
- Offline: `SaarthiBridge.isOnline()`; when offline the mic plays an offline prompt and shows offline
  quick-guide cards (chat_screen.dart:103-121, 721-828).
- User-visible text never names Wispr (grep of `lib/` and `res/` clean). Wispr remains in KDoc/dead code
  and `ModelRouter.Route.WisprFlow`.

## 4. Guidance engine (must be preserved)

`resolve/` StepResolver, PathVerifier, EscalationLadder, PostconditionEvaluator, LiveBoundsTracker,
HysteresisGate, PlanAheadExecutor, SafeIntentShortcuts, BlockerDetector, BackNavigation;
`session/` GuidanceSessionController, GuidanceStateMachine (18 states, IDLE…ABORTED), SessionCoordinator,
TeachingHintPolicy, SessionResumeStore, GuidanceMetrics; `screen/` SnapshotBuilder, Redactor,
RedactedSnapshot, ScreenSignature, VisionFallbackHelper (numbered marks → phone-computed regions);
`safety/` SafetyGuard, SensitiveScreenDetector, ScamGuard. Timers in `resolve/GuidanceConfig.kt`
(settle 350/1500ms, idle stage 1 = 10s, stage 2 = 25s, off-app grace 4s).

Mapping of the target 10-step cycle (U11) onto existing states — to be formalised in
GUIDANCE_CYCLE.md (Stage 1), not implemented yet:

| Target | Existing |
|---|---|
| Listen | Flutter ChatScreen `_listenOnce` (no native state) |
| Understand | backend `sendUtterance` → `GuidancePlan` |
| Confirm | chat bubble *Start Guidance* (always shown; no confidence gate) |
| Open | `LAUNCHING` |
| Analyse | `LOCATING` (tree) → `ESCALATING` (vision, consent-gated) |
| Guide | `GUIDING` / `SCROLL_HINT` |
| Wait | `GUIDING` + idle stages |
| Reanalyse | `SETTLING` → `VERIFYING` |
| Continue | `VERIFYING → GUIDING` (advance) |
| Complete | `COMPLETED` |

## 5. Privacy / guide-only invariants (status at baseline)

- `scripts/check_guide_only.sh` → **OK** (no performAction / dispatchGesture / performGlobalAction in
  `src/main` or `src/release`).
- Redaction on-device: `screen/Redactor.kt` → `RedactedSnapshot` before any backend call.
- Consent defaults: consent-screen switches OFF; Settings visual fallback, contact names, family consent OFF.
  Native `visualFallbackEnabled` is never set true by any code path (always off — see BUGS.md B-07).

## 6. Existing tests (baseline run 2026-12-08)

- **Flutter** (`mobile/test`, 8 files): `flutter test` → **44 passed, 1 failed** —
  `preferences_history_test.dart:23` `scrollUntilVisible` "Too many elements". Caused by the uncommitted
  preferences edit: the test passes on a clean HEAD export.
- **Kotlin JVM** (`android/app/src/test`, 47 files incl. replay harness, overlay geometry, state machine,
  voice, safety): `:app:testDebugUnitTest` → **238 tests / 46 classes, 0 failures** (Gradle up-to-date
  results for unchanged Kotlin sources). A full `testDebugUnitTest` also runs third-party plugin tests:
  `shared_preferences_android` 12/38 fail (plugin's own DataStore tests, not Saarthi code) — run `:app:` only.
- **Backend** (`backend/tests`): not run in Stage 0 (no backend change planned).
- No Flutter golden tests, no integration_test, no instrumentation (androidTest) tests exist.

## 7. What is reusable for the rebuild

| Keep as-is | Reuse with UI changes | Replace / add |
|---|---|---|
| Entire resolve/session/screen/safety engine; backend contracts; MethodChannel API; redaction; ControlGrammar; TtsSpeaker; VoiceClipRecorder→Groq path | `SaarthiColors`→tokens; `CardPlacement`/`AssistantPlacement` (safe bounds, clamp, snap); `HighlightGate`; `LiveBoundsTracker`; `MicBubbleView` drag/snap; StepCardView button handlers; `VoiceWaveformView` (native RMS) for the Flutter listening orb via `pushVoiceRms`; offline cards; StarterCurriculum data; consent screen | Bottom nav shell; dedicated Listening + Confirm screens; language picker grid with evidence-based status; scrim with cutout; split callout/controls windows; step pill "Step n" vs "n of N"; gesture arrows; idle offer; success animation; History data source; Settings persistence; bundled fonts; dark theme |

## 8. Emulator runs

See UI_AUDIT.md §Method for the device matrix actually executed and every skipped combination.
