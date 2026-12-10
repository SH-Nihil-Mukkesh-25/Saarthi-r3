# J1/J2/J3 baseline on the Redmi before Companion 04/05/06 (2026-12-10)

This is the "no regression" reference for every later phase of Companion 04/05/06. Nothing here was fixed.

## Setup

- Phone: Redmi Note 9 Pro Max (`excalibur_in`), Android 12 / SDK 31, MIUI `V130` (`V13.0.1.0.SJXINXM`), security patch 2022-08-01. This is the evidence phone for Phases 1 to 11 (owner decision, 2026-12-10).
- Build: debug APK (arm64) from `ec9ab68` (`companion-layer`), installed with `adb install -r`. After the install the app showed onboarding again. The agent tapped "Allow Notifications" and "I Understand & Agree", leaving the two toggles on that screen at their defaults (off). The home screen then showed "Smart sight on" from stored preferences.
- Backend: local Docker (`saarthi-r3-backend-1`), reached through `adb reverse tcp:8010 tcp:8010` and `tcp:8000 -> tcp:8010`. `/v1/health/ready` = ok.
- Phone settings for testing: stay awake on USB, auto-rotate off (portrait), logcat main buffer raised to 16 MiB (`adb logcat -G 16M`) after J1. Bluetooth on (owner's choice). Wi-Fi off before J1 and turned off again after it.
- Input: typed into Message Chat with `adb shell input text`. The agent acted as the user with `adb shell input tap`, tapping only what the guide highlighted or said. Speech-in was not tested.

## Touch guard

A run is void if a hardware touch happened during it. Two independent checks, both blind to `adb input` taps:

1. `adb shell -tt getevent -lt /dev/input/event3` (`fts_ts`, the touchscreen) for the whole run. The `-tt` pty matters: without it getevent buffers its output and a short run shows an empty file even when touches happened.
2. The `fts_ts` interrupt count in `/proc/interrupts` before and after the run. Calibration: one `adb input tap` added 0 interrupts, 30 s idle added 0.

## Results (English, one counted run each)

| Run | Request | Result | First failing step | Guard | Evidence |
|---|---|---|---|---|---|
| J1-en (run J1c) | Turn on Wi-Fi | **COMPLETE.** Settings opened on its first page, "Tap WLAN" boxed the WLAN row (2/4), the tap opened the WLAN page, "Tap the WLAN switch" boxed the switch (4/4), the tap turned it on, `VERIFYING->COMPLETED reason=goal_post` at 20:23:20, `wifi_on=1`. | none | 0 touches, IRQ +0 | [J1c_en.guidance.PARTIAL.log](baseline_j123_redmi/J1c_en.guidance.PARTIAL.log) |
| J2-en | set an alarm for 6:30 am | **FAIL at step 3/5.** No confirm screen: Clock opened on the Alarm tab. Step 2/5 "Tap Alarm" boxed the whole bottom tab bar while Alarm was already selected; tapping Alarm advanced (`reason=advance`). Step 3/5 "Tap Add alarm" boxed the + button; the tap opened the Add alarm sheet, but the guide stayed on "Tap Add alarm" and boxed the sheet title "Add alarm" (not a control). `still_here` for 50 s with no replan or help. Stopped by the tester; the sheet was closed with X, so no alarm was saved. | 3/5 (verification after the tap) | 0 touches, IRQ +0 | [J2_en.guidance.log](baseline_j123_redmi/J2_en.guidance.log) |
| J3-en | Scan a Wi-Fi QR code | **FAIL at step 1/1.** The request became the one-step device shortcut "Tap Settings" (1/1) with the box on the Settings page title (same as root cause 1 in `baseline_2026-12-09.md`). Tapping the title changed nothing; `still_here` for 35 s. The unlabelled target was never reached. | 1/1 (highlight on the page title) | 0 touches, IRQ +0 | [J3_en.guidance.log](baseline_j123_redmi/J3_en.guidance.log) |

J3 definition (it was not defined before): the target is the QR-scan icon at the top right of the MIUI WLAN page, an `ImageView` at [922,124][1035,237] with no text, no content description and no resource id. Completion is the scanner opening; nothing is scanned or joined. The Clock alarm on/off checkboxes (`clock_onoff`) are also unlabelled but were not used, because toggling them changes the owner's real alarms.

Tamil and Hindi runs were not part of this baseline (about 30-minute cap).

## Runs not counted

| Run | What happened | Why not counted |
|---|---|---|
| J1 void attempt | The tester's text match for "Send" hit the suggestion "Send a photo on WhatsApp". | Tester error. |
| J1a-en | Settings had been left scrolled down, so WLAN was off screen. The guide showed "This screen is different… swipe in from the left edge" (`RECOVER_BACK reason=known_subscreen`) on Settings home and never asked to scroll. After Back, the overlay sat on step 2/4 with no box. | The guard was not reliable yet (buffered getevent, empty file), and the scroll state was left over from earlier phone use. Kept as a finding: a scrolled Settings home is treated as an unknown sub-screen. [log](baseline_j123_redmi/J1a_en.guidance.log) |
| J1b-en | A hardware touch at 20:19:50.04 (x=491, y=1478) tapped WLAN on Settings home while step 1 was guiding; the guide skipped ahead at 20:19:50.101. | VOID: the owner touched the phone. [log](baseline_j123_redmi/J1b_en_VOID.guidance.log), [guard](baseline_j123_redmi/guard_J1b_VOID.txt) |

## Logging note

The phone's main logcat buffer was 256 KiB. It rotated before the J1c dump, so only the lines printed live during J1c were kept (marked PARTIAL). The buffer was then raised to 16 MiB and J2/J3 logs were streamed to file for the whole run.

## Artifacts kept outside Git

Screen recordings (`J1a_en.mp4`, `J1b_en_VOID.mp4`, `J1c_en.mp4`, `J2_en.mp4`, `J3_en.mp4`) and screenshots are in `C:\Users\Nihil\saarthi_private\device_runs\companion_2026-12-10\`, because the Clock screens show the owner's personal alarms and labels.

## Comparison with earlier baselines

- J1-en: COMPLETE here and in `j1_2026-12-10.md` (Redmi). Unchanged.
- J2-en: `baseline_2026-12-09.md` failed at step 2 (whole tab bar boxed, no advance after tapping the selected Alarm tab). Here step 2 advances and the failure moves to step 3/5.
- J3: no earlier run.
