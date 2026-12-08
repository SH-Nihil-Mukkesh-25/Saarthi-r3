# UI rebuild — final audit (Stage 6)

Branch `ui-rebuild`, 2026-12-08 → 2026-12-09. 42 task commits (U0–U21d), one per task. Each is logged in `docs/PROGRESS.md`.

## Invariants

| Invariant | Status |
|---|---|
| Guide-only (`scripts/check_guide_only.sh`: no performAction / dispatchGesture / performGlobalAction) | Green at every commit |
| On-device redaction | Unchanged. Smart sight screenshots are still blurred on the phone before upload |
| Consent switches default OFF | Smart sight, contact names, family sharing, trace, orb-in-other-apps, Always confirm are all OFF |
| No model-generated coordinates | Ring, scrim, help cues and TalkBack positions all come from accessibility-node bounds (`TargetGeometryValidator` at the `showStep` choke point) |
| No unsourced claims | Onboarding and consent wording checked against code (B-18). Language labels are derived from evidence; all are Beta (owner decision) |
| Live voice pipeline, guidance engine, backend contracts | Preserved. The only backend change is additive: `caption_script` accepts `"devanagari"` (B-22) |
| Truthful wording | "works in many apps", "core tasks work offline". No Wispr mention in the app |

## Before / after

| Area | Before (U0 baseline) | After |
|---|---|---|
| Home | 3-tab language control, no bottom bar, orb covering the main button | Target layout: language chip → picker grid, one primary action, bottom bar (Home, Learn, History, Settings) |
| Voice | Inline banner | Full Listening screen with live waveform |
| Confirm | Always a chat bubble | "I understood this" screen only when unsure or risky (or always, if the user asks); spoken yes/no |
| Guide overlay | One touchable card blocks the app, no dim, "Step n of N" always, manual Next can claim success | Ink scrim with a clear cut-out; non-touchable callout; small controls window (Pause, Repeat, Slower, Help, Stop); honest pill; success only when verified on screen; gesture hints; dark variant |
| Idle / help | Two prompts, "explain again" loops | One offer at 15 s, then silence; Repeat cap → landmark help; reassuring wrong-screen messages |
| History | Always empty | Real on-phone outcomes (Done / Not confirmed / Stopped) with a privacy note |
| Learn | Marked practiced on tap | Labelled seeded set; practiced only when verified |
| Settings | Not saved; Smart sight never reached the phone; developer tools in the main list | Saved; separate Smart sight consent and a Home indicator; Advanced section |
| Orb | Over Saarthi screens; hiding it stopped the guide; unlabelled | Hidden on Saarthi; paused-guide or opt-in only; draggable, clamped, remembered; TalkBack name and actions |
| Fonts / languages | System fonts; Hindi captions Romanized | Bundled Noto everywhere; Hindi in Devanagari |
| Accessibility | Unlabelled buttons, contrast failures, light only | Guideline tests on every screen × 3 languages × light/dark; follows system dark mode; TalkBack hears the target's location |

Tests: Flutter 44 → **430**, Kotlin 238 → **354**, backend **255** (all passing). The debug APK builds.

New regression gates:
- `visual_matrix_test` (234 layout cases);
- 36 reference images in `test/golden/`;
- `talkback_test` (60 guideline cases);
- `app_flow_test` (6 journeys).

## DONE-UNVERIFIED items

Everything that needs a phone is in **`docs/DEVICE_CHECKS.md`** as D-01 to D-38. Each has exact steps and the expected result. By area:

| Area | Items | Tasks |
|---|---|---|
| Fonts, Home, large text, dark mode | D-01 – D-04 | U3, U4, U18, U21b |
| Voice and confirm | D-05 – D-08 | U5, U6, U16c |
| Guide overlay (V1–V7, rotation, pill, idle, pause, slower, help, completion) | D-09 – D-20 | U8 – U13 |
| History and Learn | D-21 – D-22 | U14, U15 |
| Settings and Smart sight | D-23 – D-28 | U16, U21a |
| Floating orb | D-29 – D-34 | U17 |
| TalkBack | D-35 – D-38 | U17b, U19 |

## Known limitations

1. **No device run.** Per the owner's instruction, nothing was run on an emulator or phone after U0. Window behaviour, Android 12+ untrusted-touch rules, real TTS speed and TalkBack are untested.
2. **Reference images are platform-specific.** They were rendered on Windows; another OS may differ by anti-aliasing. The layout matrix is the cross-platform gate. Regenerate with `flutter test test/golden --update-goldens`.
3. **Smart sight indicator** shows on Home and in Settings only, not inside the guide overlay.
4. **Overlay dark mode** is chosen when the card is created; switching modes mid-guide applies from the next card. The option buttons stay gold in both modes.
5. **Languages are all Beta.** None is promoted until a native-speaker review and evaluation are recorded (`language_status.dart`).
6. **Live-agent plans** show "Step n" without a total, because their length is not known.
7. **Legacy (non-v2) guide path:** the paused-guide orb rule relies on v2 pause tracking.
8. **Oversized commits:** U4b (~620 lines) and U16b (~595 lines) exceeded the ~400-line guideline because whole screens were replaced; noted in PROGRESS.
9. **Uncommitted owner files** (`pubspec.lock`, `GeneratedPluginRegistrant.java`, `logs/`) were never staged.
