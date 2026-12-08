# UI Audit

Baseline: 2026-12-08, HEAD `009d0fc` + uncommitted preferences edit. Defect IDs refer to [BUGS.md](BUGS.md).
Screenshots: `docs/ui_audit/baseline/`. The "after" column is filled in at Stage 6.

## Method and coverage (honest)

- Device: Android emulator `Medium_Phone_API_36.1` (API 36, 1080×2400, 420 dpi), software GPU
  (`-gpu swiftshader_indirect`; the default GPU mode crashes on this host). Debug APK built from the working tree.
- Captured: onboarding welcome (EN), consent (EN), Home (EN) and the floating-orb reproduction, all at
  default font, default display size and light mode.
- **Not run: the rest of the language × font × display × light/dark matrix.** The scripted matrix was stopped
  at the owner's request ("no need to run emulator for each step; I will test manually at the end"). Its first
  attempt was also invalid: restarting the accessibility service raced with app launch. Every skipped combination
  is a Stage 5 (U18) item: Home, Settings, Chat, History, Skills, Onboarding and Consent ×
  {EN, TA, HI} × {font default, font 2.0} × {display default, display largest} × {light, dark}.
- Static audit: all Flutter screens and the native overlay were read in full, checked against the
  target design, and given a computed WCAG contrast check (BUGS B-15).

## Screen-by-screen

| Screen | Baseline screenshot | Matches target? | Defects |
|---|---|---|---|
| Onboarding — Welcome | `01_onboarding_welcome_en_default_light.png` | Partly. Language is a chip row (OK for onboarding); good type scale. | B-09 ("Not now" does nothing), B-18 |
| Consent | `03_consent_en_default_light.png` | Yes in spirit; both switches OFF. Title in the app bar is not bold, unlike other screens. | B-06/B-07 (consent never reaches native, and Settings cannot revoke it) |
| Home | `04_home_en_default_light.png` | Close: title + History/Settings icons, ready chip, headline, Ask / Message / Practice. **Missing:** bottom nav (Home, Learn, History, Settings); language is a 3-tab segmented control, not a chip that opens a picker grid; the subtitle is 2 lines at default font. | B-03, B-10, B-16, B-17 |
| Home after leaving and returning | `06_home_after_return_bubble_bug.png` | **No.** The orb covers the primary CTA's arrow and the Message Chat border. | **B-03** (reproduced), B-04, B-13 |
| Listening | — (inline banner in Chat) | No. Target: a full screen with a large mic orb, pulsing rings, a live waveform, "Listening…", a hint and Cancel. | B-14, B-15 ("Done" white on amber 3.16:1) |
| Confirm | — (plan bubble in Chat) | No. Target: "I understood this:" + the task in large text, "Yes, help me do this", "Change request", voice yes/no, and a confidence gate. | B-21 |
| Language picker | — (tabs/chips) | No. Target: a grid of native-script names with an evidence-based status per language. | — |
| Learn / Skills | static | Partly: a list of 15 seeded tasks; no pictures or voice; not labelled "seeded". | B-08 (marked practiced on tap) |
| History | static | No: always empty. | **B-05**, B-15 (icon colours) |
| Settings | static | No: developer diagnostics mixed with elder settings; switches are not persisted; no Smart sight indicator. | **B-06**, B-07, B-20, B-23 |
| Guided step overlay | static (no device run) | Partly: an amber ring with a contrast outline and an arrow/cursor flight. **No dim scrim around the target**; callout and controls are in one touchable card; the pill always shows "Step n of N"; manual Next can claim completion. | **B-01**, **B-02**, B-11, B-12 |
| Floating orb | `06_…` | No: shown over Saarthi's own screens, no label, fixed default position. | B-03, B-04, B-13 |

## Typography and colour (static)

- No bundled fonts (B-19). System Roboto/Noto fallback rendered Tamil and Devanagari correctly in the
  welcome-screen chips (`01_…`), but this varies by OEM.
- Body text is ≥ 18sp for main copy; hints and secondary text are 15–17sp (B-16).
- Contrast failures: see B-15. These pass: ink on cream 15.4:1, muted on cream 6.15:1, white on deep brown
  6.75:1, and the gold ring's dark outline on white 16.6:1.

## After the rebuild (U21d, 2026-12-09)

Every defect above is now closed in BUGS.md. The rebuild was checked with tests and reference images, not on a phone. Device steps are in `docs/DEVICE_CHECKS.md`.

| Screen | Now | Evidence |
|---|---|---|
| Onboarding — Welcome | "Not now" opens Home in limited mode (B-09). The wording is truthful ("works in many apps") (B-18). | onboarding_test, consent_screen_test |
| Consent | Theme colours, readable in dark mode. The Smart sight choice is saved on the phone. | talkback_test, consent_screen_test |
| Home | Matches the target: language chip opens the picker grid, bottom navigation, one primary action. The orb never covers it (B-03). | home_screen_test, goldens `home_*` |
| Listening | Full screen with mic orb, rings, live waveform, hint, "I'm done speaking" and Cancel. | listening_view_test, goldens `listening_*` |
| Confirm | "I understood this:" screen with a confidence/risk gate and voice yes/no. | confirm_test, goldens `confirm_*` |
| Language picker | Grid of native-script names. Each language shows a status derived from evidence; all are Beta (owner decision). | language_picker_test, language_status_test |
| Learn | Labelled as a seeded starter set. A skill counts as practiced only after a verified outcome. | learn_screen_test, goldens `learn_*` |
| History | Real on-phone outcomes in words, privacy note, clear with confirmation. | history_screen_test, goldens `history_*` |
| Settings | Saved settings. Smart sight has separate consent and a Home indicator. Server tools are under Advanced. Orb is opt-in. | settings_screen_test, goldens `settings_*` |
| Guided step overlay | Ink scrim with a clear cut-out. Separate callout and controls windows. Honest step pill. No manual Next. Verified-only success. Dark variant. TalkBack hears where the target is. | Kotlin tests (Spotlight, GuidanceControls, CalloutText, CompletionGate, OverlayColors, TalkBackCue) |
| Floating orb | Hidden on Saarthi screens. Shown during a paused guide, or opt-in. Draggable, clamped, remembers its spot, labelled for TalkBack. | OrbPolicyTest, OrbA11yTest, OrbPlacementTest, app_flow_test |

Typography and colour: bundled Noto fonts in all Flutter components and in the overlay. No text below 18 sp. Contrast checks run in both themes for every screen (talkback_test) and for the overlay (OverlayColorsTest). The app follows the system dark mode.
