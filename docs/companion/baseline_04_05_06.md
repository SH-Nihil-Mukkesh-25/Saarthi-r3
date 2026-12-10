# Baseline before Companion 04/05/06 (Medicine, Library, Read This)

Recorded 2026-12-10, Phase 0 preflight. No feature code was written.

## Branch

- Branch `companion-layer`, HEAD `5f899f6`.
- `origin/companion-layer` also points at `5f899f6`, so the branch **is pushed** (the build prompt said it was not).
- Working tree is **clean**: `git status --short` prints nothing, `git stash list` is empty. The dirty files the build prompt expected are already committed in the 39 commits on top of `voice-upgrade` (`d07d7b2`). Ignored local files only: `.env`, `backend/test.db`, caches, `mobile/test/golden/failures/`.

## Test baselines

| Suite | Command | Result |
|---|---|---|
| Android unit (app) | `./gradlew :app:testDebugUnitTest` | **637 tests, 0 failed, 1 skipped** (113 classes). BUILD SUCCESSFUL |
| Android unit (all modules) | `./gradlew testDebugUnitTest` | BUILD FAILED: third-party plugin `shared_preferences_android` has 12 of 38 tests failing (`java.io.IOException at FileStorage.kt:121`, DataStore tests). Not app code. Use `:app:testDebugUnitTest` as the baseline command. |
| Flutter | `flutter test` | **479 passed, 7 failed.** Failures: 6 goldens in `test/golden/screens_golden_test.dart` (`settings {en,ta,hi} {light,dark}`) and 1 in `test/chat_screen_test.dart` ("Offline voice check shows message, plays clip, and renders tappable offline cards"). The build prompt expected 36 golden failures; the real count is 6 golden + 1 other. |
| Backend | `pytest --basetemp=<writable dir>` | **491 passed, 3 failed.** See below. |
| Guide-only | `scripts/check_guide_only.sh` | OK, exit 0 |
| Secrets | `scripts/check_secrets.sh` | OK, exit 0 |
| Release check | `./gradlew :app:verifyNoTeachModeInRelease` | BUILD SUCCESSFUL. Note: the task is standalone; it is not wired into `assembleRelease`. |

Backend failures present at `5f899f6` (pre-existing, not caused by this work):

- `tests/api/test_family_b8.py::test_b8a_seeded_demo_household_has_no_transcripts_or_screen_text`
- `tests/api/test_family_web_b8b.py::test_b8b_family_html_dashboard_renders_seeded_household_and_privacy_banner` (`assert 'Meena' in ...`: the dashboard HTML no longer contains the seeded name)
- `tests/nav/test_embedding_migration.py::test_alembic_migrations_sqlite_upgrade_and_downgrade` (`no such table: family_households` on `ALTER TABLE family_households ADD COLUMN caregiver_relation`)

Without `--basetemp`, 59 more tests error at setup with `PermissionError: [WinError 5]` on the default pytest temp folder. That is this machine's temp folder permissions, not code.

## Device

- `adb devices`: **no device attached** at the time of this baseline. Model, Android version and SDK are `NOT MEASURED` today.
- Recorded earlier (`docs/evals/device_runs/companion_2026-12-10.md`): Samsung SM-S721B, Android 17. Must be re-read with `getprop` when the phone is connected.
- App `targetSdk` = 36 (Flutter default), `minSdk` = 26.

Rules that apply at targetSdk 36 on Android 14+ (to confirm on the phone in Phase 1):

- `SCHEDULE_EXACT_ALARM`: denied by default for new installs. Both `setExactAndAllowWhileIdle` and `setAlarmClock` need it. The app must send the user to `ACTION_REQUEST_SCHEDULE_EXACT_ALARM`. `USE_EXACT_ALARM` is not in the allowed list and is meant for alarm and calendar apps.
- `USE_FULL_SCREEN_INTENT`: on Android 14+ granted automatically only to calling and alarm apps; otherwise the user grants it at `ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT`. Check with `NotificationManager.canUseFullScreenIntent()`.
- `POST_NOTIFICATIONS`: runtime permission (already in the manifest).

## J1/J2/J3 baselines

- Samsung: `docs/evals/device_runs/companion_2026-12-10.md`, section "J1-en", log `companion_2026-12-10/J1_en_samsung.guidance.log`. **FAIL at step 4/4** (One UI Wi-Fi switch `sesl_switchbar_switch` matches no hint in `wifi_enable_v1` step w4).
- Redmi: `docs/evals/device_runs/j1_2026-12-10.md` is J1-en **COMPLETE on the Redmi**, not the Samsung. `baseline_2026-12-09.md` is also Redmi. J3 was not run in either.
- J2 and J3 have no Samsung baseline yet.

## Paths (section R)

Every path listed in section R exists. Additions found:

- `SaarthiAccessibilityService.kt` is at `mobile/android/app/src/main/kotlin/ai/saarthi/accessibility/`.
- Redactor: `mobile/android/app/src/main/kotlin/ai/saarthi/screen/Redactor.kt`; server mirror `backend/app/companion/sensitive.py`.
- Build types: only `debug` and `release` exist.

## Findings for later phases

- **YesNoPrompt source (Phase 2a):** `askFamilyTaskDialog` in `mobile/lib/companion/family/family_task_flow.dart:68`, wired in `mobile/lib/features/shell/app_shell.dart:91`. It gets the line from `CompanionBridge.getLine`, speaks it with `SaarthiBridge.speak`, and shows an `AlertDialog` with "Not now" / "Yes" buttons. Tap only; no timeout; no voice yes/no.
- **Redaction (Phase 10a):** `redactForCompanion` masks OTP/PIN near their words (EN/TA/HI), PAN, Luhn-valid cards, Aadhaar, 9-18 digit account runs, then any remaining run of 4+ digits. It does **not** mask names or addresses (only their digit runs, for example a PIN code). Its catch-all also masks amounts such as `1240` and years such as `2026`, so a Read This explain request must carry amount and date as structured fields, not inside redacted text.
- **Transcript intercept site (Phase 6c):** `mobile/lib/features/conversation/chat_screen.dart:246`, inside the send path, after the L6 stop-sharing check and before the message goes to the agent. `MemoryIntercept.mightHandle(text)` then `liveMemoryIntercept(...).handle(text)`.
- **Event poster:** `CompanionEventPoster.post` sends nothing unless `share_with_family` is ON. A `red_flag` gated on `emergency_sharing` alone would be dropped by the poster today.
- **Medicine store:** `MedRemindersStore` keeps its own consent flag `saarthi_consent_family_status` in SharedPreferences, separate from `ConsentStore`'s `medicine_from_family`. Used by `preferences_screen.dart` and `sharing_control.dart`.
- **Templates:** 36 keys in each of EN, TA, HI.
- **Manifest today:** INTERNET, ACCESS_NETWORK_STATE, READ_PHONE_STATE, RECORD_AUDIO, FOREGROUND_SERVICE, FOREGROUND_SERVICE_MICROPHONE, FOREGROUND_SERVICE_SPECIAL_USE, POST_NOTIFICATIONS, REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, SYSTEM_ALERT_WINDOW. No NotificationListenerService.

## Owner decisions (2026-12-10, after Phase 0)

1. Demo phone: the Samsung. Device runs only when announced; a `getevent` guard voids any run with a stray touch.
2. Dashboard URL arrives before Phase 3. Until it is paired, anything needing the dashboard is DONE-UNVERIFIED.
3. Add a `demo` build type (`initWith(release)`). Make the forbidden-token check a dependency of `assembleRelease` and of the demo build; prove it fails on a deliberate violation, then revert.
4. Library skills: two starter-curriculum skills that are not payment or banking, avoid the Wi-Fi switch step, and have a verified Samsung completion (existing or one clean run each). Ids go to the owner before Phase 8.
5. No native reviewers yet. Every new TA/HI line stays NEEDS NATIVE REVIEW and is listed in each report.
6. `read_explain_cloud` approved.
7. No server missed-dose watchdog. The phone-off limit is stated in the report.
8. `red_flag` posts when `emergency_sharing` is ON even if `share_with_family` is OFF (per-event gate in the poster; server ingest must accept it). "Stop sharing with my family" also turns `emergency_sharing` OFF; `emergency_sharing` OFF stops `red_flag`. Tests for all three.
9. Dart medicine consent moves to `ConsentStore` `medicine_from_family`. Idempotent migration (run twice, same result); the old flag gates nothing afterwards.
10. Pre-existing failures are left alone. pytest runs with `--basetemp`. The counts above are the baseline.
11. Phase 1 changes: measure whether `setAlarmClock` needs the exact-alarm grant (denied, then granted) and measure the full-screen-intent grant; build Settings guidance only for what the measurements require. Before any production change, one clean run each of J1, J2, J3 on the Samsung, recorded in `docs/evals/device_runs/companion_<date>/baseline_j123_samsung.md` (about 30 minutes, failures recorded, not fixed).
12. Phase 9: extraction runs on the unredacted on-phone text before redaction. Only the extracted struct plus a few minimised redacted keyword lines may go to the cloud, and only with `read_explain_cloud` ON. Test that extraction sees the original digits and the request body has no name, address or ID digits.
13. Event dedupe by event id on both sides (Phase 2b).
