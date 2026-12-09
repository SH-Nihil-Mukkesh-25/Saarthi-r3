# Device checks for the UI rebuild (U3–U19)

Every item here is **DONE-UNVERIFIED**: the code and its unit/widget tests pass, but the behaviour needs a real phone. Tick each box and note the phone, the Android version and anything odd. Report failures by their ID (e.g. "D-14 fails on Android 12").

## 0. Setup

1. Build and install: `cd mobile && flutter build apk --debug && adb install -r build/app/outputs/flutter-apk/app-debug.apk`. The debug APK built cleanly on 2026-12-08 (U20b).
2. Use two phones if you can: one on **Android 8–9 (API 26–28)** and one on **Android 10+ (API 29+)**. At least one should be Android 12+ (untrusted-touch rules).
3. Start the backend and set its URL in Settings → **Advanced** → Live AI Server URL → Save & Test.
4. Grant Accessibility, Display over other apps, Microphone and Notifications during onboarding.

## 1. Home, language and fonts

- [ ] **D-01 (U3):** switch to Tamil, then Hindi, and start any guide. The overlay text uses Noto: no boxes, and conjuncts are joined (e.g. "क्ष" is one shape). Check on both API 26–28 and API 29+.
- [ ] **D-02 (U4):** Home matches `docs/design/target_ui.png`: title, language chip, "Ready to help" chip, one large Ask Saarthi button, Message Chat, Practice, bottom bar (Home, Learn, History, Settings).
- [ ] **D-03 (U18b):** set phone font size to the largest and display size to large. Every screen still fits; nothing is cut off.
- [ ] **D-04 (U21):** switch the phone to dark mode. Saarthi follows it, and every screen is readable.

## 2. Voice and confirm

- [ ] **D-05 (U5):** tap Ask Saarthi and speak. The bars move with your voice and go flat when you stop. Cancel returns without sending.
- [ ] **D-06 (U6):** say "open it" (no app named): Confirm appears. Say "yes": guidance starts. Repeat and say "no": listening restarts.
- [ ] **D-07 (U6):** say "turn on captions in YouTube": no Confirm; YouTube opens with guidance.
- [ ] **D-08 (U16c):** Settings → turn on "Always check with me before guiding", then ask "open WhatsApp": "I understood this" appears first.

## 3. Guidance overlay (use Settings → "Turn on Wi-Fi")

- [ ] **D-09 (U8, V1–V7 in OVERLAY_ARCHITECTURE.md):** the screen dims except a clear box around the row. The instruction card sits above or below it, and a small controls bar shows Pause, Repeat, Slower, Help and Stop.
- [ ] **D-10 (U8):** tap the highlighted row through the dim: Settings responds. Scroll the list: it scrolls. Tap app content under the instruction card: the app responds.
- [ ] **D-11 (U8):** in Chrome, tap the address bar during a guide: typing works (the keyboard is not blocked).
- [ ] **D-12 (U8):** press Stop. `adb shell dumpsys window windows | grep -c ai.saarthi` shows no overlay windows.
- [ ] **D-13 (U9):** rotate the phone during a step. The box disappears and comes back on the row in its new position. Scroll the target half under the status bar: no box, and "I can't point to it exactly…" appears.
- [ ] **D-14 (U10):** a recipe task shows "Step 1 of 3" and three dots. A live task in an uncrawled app (Clock → "set an alarm") shows "Step 1" and no dots. A long instruction is cut with "…" but spoken in full.
- [ ] **D-15 (U11b):** don't touch the phone during a step. At about 15 s you hear one offer of help. Then nothing more for a minute, and the step does not change.
- [ ] **D-16 (U11c):** Pause: speech stops, the dim and box go, and only Resume and Stop stay. Wait 30 s: silence. Resume: the step is re-checked on the current screen.
- [ ] **D-17 (U11c):** Slower: the step is repeated more slowly, and later lines stay slow. Say "I did it" without doing it: the step stays.
- [ ] **D-18 (U12):** tap Repeat three times. The third time you hear "Look for "Network & internet" at the … of the screen". Help says the same. Open a different Settings page: "This screen is different. That's okay. …"
- [ ] **D-19 (U13):** tap the highlighted row: no green tick until the next screen is confirmed. A long-press recipe step shows "Press and hold…".
- [ ] **D-20 (U13):** when the backend says "done" but the goal is not on screen, you get "I can't confirm it's finished…" and no "You did it!".

## 4. History and Learn

- [ ] **D-21 (U15):** finish "Turn on Wi-Fi", then open History: "Turn on Wi-Fi · Settings · Done · <date>". Start another task and press Stop: a "Stopped" entry appears. Clear history → confirm → the list is empty.
- [ ] **D-22 (U14):** Learn → "Bigger phone text" → go back without finishing: still "Not yet". Finish it: "Practiced", and the count rises by one.

## 5. Settings and Smart sight

- [ ] **D-23 (U16a):** set the speech speed to the slowest. Kill and reopen the app, then start a guide: speech is slower.
- [ ] **D-24 (U16b):** turn Smart sight on: a consent dialog appears. "Not now" leaves it off. "Turn on" turns it on, and it stays on after reopening the app.
- [ ] **D-25 (U16a):** with Smart sight **off**, guide on a screen with few labels. The backend log shows no screenshot upload.
- [ ] **D-26 (U16c):** with Smart sight on, Home shows "Smart sight on". Tapping it opens Settings.
- [ ] **D-27 (U16b):** server fields are hidden until you tap **Advanced**.
- [ ] **D-28 (U21):** finish onboarding with "Allow blurred screen photo" **on**. Settings then shows Smart sight on, and Home shows the chip.

## 6. Floating orb

- [ ] **D-29 (U17a, B-03):** press the phone's Home button, then reopen Saarthi. No orange orb appears on any Saarthi screen.
- [ ] **D-30 (U17a):** with the default settings, leave Saarthi and open WhatsApp: no orb.
- [ ] **D-31 (U17a):** start a guide, then switch to another app (the guide pauses): the orb appears. Tap it: you are back in the target app, and the guide resumes.
- [ ] **D-32 (U17a, B-04):** during a guide, open Saarthi and go back: the guide is still running.
- [ ] **D-33 (U17c):** turn on "Saarthi bubble in other apps" and leave Saarthi: the orb appears at the right edge. Tap it: Saarthi opens and the orb disappears.
- [ ] **D-34 (U17b):** drag the orb to the left edge, then leave and reopen WhatsApp: it is still on the left. Rotate the phone: it stays fully on screen.

## 7. TalkBack

- [ ] **D-35 (U19a):** with TalkBack on, swipe through Home, Learn, History, Settings and Chat. Every button is read with a name (Chat mic: "Speak"; send: "Send").
- [ ] **D-36 (U19c):** start "Bigger phone text". TalkBack reads the step, the instruction and where to tap ("… at the bottom right of the screen").
- [ ] **D-37 (U8/U19c):** swipe to each control (Pause, Repeat, Slower, Help, Stop). Each is read in the chosen language. Swiping does not land on the dim layer.
- [ ] **D-38 (U17b):** focus the orb. It reads "Saarthi. Double-tap to open Saarthi." In the actions menu, "Move to the other side" moves it across.

## 8. Visual intelligence (Phases 4, 4.5 and 5)

Target phones: Redmi Note 9 Pro Max, Android 12 (API 31, overlay-free capture path) and, if available, one Android 14+ phone (window capture path). Smart sight **on**, Cloud Vision **off**. Use test accounts only. Never run these on banking, payment, chat or password screens, except D-42, which uses a secure screen on purpose. Record each result with the phone, Android version and number of runs in `docs/evals/PERCEPTION_EVAL.md` §4.

To reach the visual path, guide to a target whose accessibility node is missing or unlabelled, so the escalation ladder reaches its VISION rung.

- [ ] **D-39 (4.5):** a VISION-rung screenshot contains no Saarthi pixels (no scrim, ring, card, controls or bubble). *Use the Phase 5c debug capture tool (`eval/perception/README.md` §2) on a debug build: capture several guided screens on Android 11–13 and inspect each PNG. NOT MEASURED until done.*
- [ ] **D-40 (4.5):** record the screen (`adb shell screenrecord /sdcard/d40.mp4`) through a VISION rung. Count the frames in which Saarthi's overlay is invisible. Note the duration in ms and whether an older person would notice it.
- [ ] **D-41 (4.5):** tap Saarthi's Pause and Repeat buttons repeatedly while a capture runs. Note how many taps were lost. A lost tap must never trigger anything in the target app.
- [ ] **D-42 (4):** with Smart sight on, reach the VISION rung on a screen that blocks screenshots (a test-account banking login, or any `FLAG_SECURE` screen). Guidance halts with the sensitive-screen message.
- [ ] **D-43 (4.5):** stay on one step whose target is never found for 60 s while recording the screen. The overlay disappears at most 3 times for that step.
- [ ] **D-44 (4):** while a visual highlight is shown, scroll the list, then rotate the phone. The highlight disappears at once each time. It is never drawn at the old position.
- [ ] **D-45 (5):** memory and battery. Run `adb shell dumpsys batterystats --reset`, then a 10-minute guided session. Afterwards run `adb shell dumpsys meminfo ai.saarthi` (note TOTAL PSS) and `adb shell dumpsys batterystats ai.saarthi` (note estimated power use). Repeat with Smart sight off for comparison.
- [ ] **D-46 (5):** installed size. Install the arm64 **release** APK, then open Settings → Apps → Saarthi → Storage. Note app size, data size and the APK file size.
- [ ] **D-47 (4):** on an Android 8–10 phone (API 26–29), with Smart sight on, guide to an unlabelled target. The overlay never flickers, and guidance falls through to the existing honest-failure help.
- [ ] **D-48 (OCR / P10):** first-download flow: enable Smart sight on Wi-Fi with `saarthi.ocrModelBaseUrl` configured. Confirm HTTPS-only download, zero query parameters, SHA-256 verification before load, and no download triggered before consent or over cellular when Wi-Fi-only is ON.
- [ ] **D-49 (OCR / P10):** offline OCR after download: switch phone to Airplane Mode and guide to an unlabelled English/Tamil/Hindi control. Confirm `PpOcrV5Engine` runs offline from `noBackupFilesDir/ocr/`.
- [ ] **D-50 (OCR / P10):** OCR latency p50 / p95: enable 5c debug timings (`PERCEPTION_TIMINGS_ON`), run guided steps, and collect `tools/device/measure.ps1 -OutDir <private-dir>` (`ocr_ms_p50`, `ocr_ms_p95`, `total_ms_p50`, `total_ms_p95`).
- [ ] **D-51 (OCR / P10):** memory peak & trim release: capture `dumpsys meminfo ai.saarthi` (`TOTAL PSS` & `Native Heap`) before, during OCR, and after `onTrimMemory(TRIM_MEMORY_RUNNING_LOW)`.
- [ ] **D-52 (OCR / P10):** thermal and battery across 10 consecutive guided sessions: collect `dumpsys batterystats --charged ai.saarthi` via `tools/device/measure.ps1` and check device temperature / frame drops (`gfxinfo`).
- [ ] **D-53 (OCR / P10):** consent revoke & delete models: tap Delete Models or turn Smart sight OFF; verify WorkManager job is cancelled and `noBackupFilesDir/ocr/` is empty.
