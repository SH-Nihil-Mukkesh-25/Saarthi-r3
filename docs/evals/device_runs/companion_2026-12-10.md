# Scam Shield device run, 2026-12-10

- **Device:** Samsung SM-S721B, Android 17. On 2026-12-10 the owner confirmed that the Samsung counts as a test device for the evidence rule, alongside the Redmi. MIUI-specific behaviour is still untested.
- **Build:** debug APK from `companion-layer`, reinstalled after the fix below.
- **Backend:** local Docker, reached through `adb reverse tcp:8000`.
- **Captures:** UI dumps (`*.xml`) and screenshots (`*.png`) are in `companion_2026-12-10/`.

## S6 share target ("Check this message")

Each message was sent with `am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT '<text>' -n ai.saarthi/.companion.scam.ShareCheckActivity`.

| case | text (synthetic) | shown | result |
|---|---|---|---|
| scam_kyc | "Your KYC has expired account will be blocked today" | "Possible scam", `scam.warn.kyc` line, Helpline 1930, I understand | PASS |
| benign_otp | "482913 is your OTP for login. Do not share it with anyone" | first run: title "Possible scam" over the safe line (**bug**); after the fix: "Check this message" with `scam.share.safe` | PASS after fix |
| unsure_prize | "Congratulations you have won a lottery of 25 lakh" | soft line `scam.warn.soft`, Helpline 1930 | PASS (see note 1) |
| ta_kyc | Tamil KYC block message | KYC line, but in English | detection PASS; language see note 2 |
| helpline tap | tap "Helpline 1930" | Samsung dialer opened with `1930` filled in; `mCallState=0` and audio mode 0 afterwards, so no call was placed | PASS (guide-only) |

Notes:
1. Tier 2 was not reached. A share started from a cold process has no `BackendConfig.baseUrl`, because Flutter pushes it only while the app is open. The phone therefore used the offline path, which correctly gives the softer line.
2. The share screen takes its language from the device locale (English here), not from the message text or a stored senior language. This is an open owner decision.
3. "Call family" did not show because no family is linked (phone-side pairing is still open).

## Timing (S11): NOT MEASURED precisely

- `am start -W` TotalTime: 250–380 ms warm, 1113 ms on one cold start.
- In every case the result was already on screen at the first `uiautomator dump`. Launch to result was at most 3.6 s, and most of that is the dump itself. This is an upper bound, not the tier-1 latency.

## S7 consent on device

- The Settings tab shows "Warn me about scam messages", OFF by default (`checked="false"`).
- Tapping it shows the vetted `consent.scam_read_messages.disclosure` line (`s7_disclosure.png`).
- After "Yes, turn on", the switch is `checked="true"` and the phone stores `scam_read_messages = 1|<ms>|settings`.
- Revoke: tapping the switch again sets it to `checked="false"` without a dialog, and the phone stores `scam_read_messages = 0|<ms>|settings` (`s7_switch_off.png`). Whether the banner then stays silent for a new SMS was not tested on the device.
- Result: PASS.

## S5 and S9 notification banner (real SMS from a second phone)

- **Setup:**
  - Saarthi accessibility service bound, with `TYPE_NOTIFICATION_STATE_CHANGED` in its event types.
  - Default SMS app: `com.google.android.apps.messaging`.
- **Message:** "Dear customer, your KYC has expired. Your account will be blocked today. Update now." (synthetic).
- **Result:**
  - An orange WARN banner appeared over the home screen: "Possible scam", the `scam.warn.kyc` line, "Helpline 1930" and "I understand" (`s9_banner_kyc.png`).
  - "Call family" did not show because no family is linked.
- **Speech:** Saarthi requested audio focus (`USAGE_ASSISTANCE_ACCESSIBILITY`, `CONTENT_TYPE_SPEECH`) at 10:42:01.9 and released it at 10:42:15.2. The line was spoken; its audio was not recorded.
- **Dismiss:** after "I understand", no accessibility overlay windows remain.
- **No text in logs:** `adb logcat -d` holds 0 lines with the message text. The crash buffer is empty.

## S11 latency (notification to banner): upper bound only

- Notification `when` = 1796879519130. Banner window first seen = 1796879521610.
- Delta: **≤ 2.48 s** (1 s polling plus `dumpsys` time).
- This SMS was decided by tier 1, so no tier-2 call was involved. Tier-2 latency on the device is NOT MEASURED.

## SCAM_HIGH: scam SMS during a live call

- **Setup:** the second phone called this phone and the call was answered. While it was connected, the second phone sent: "This is Mumbai Cyber Crime. A parcel with your Aadhaar was seized with illegal drugs. Join video call for verification." (synthetic, digital-arrest pattern).
- **Result:**
  - A red HIGH banner appeared over the Samsung in-call screen (`s9_banner_high.png`).
  - It shows "Possible scam", then the `scam.high` line ("Please stop. Someone may be trying to cheat you right now. Hang up the call and don't share anything."), then Helpline 1930 and I understand.
- **Call state when the banner appeared:**
  - The audio mode was 2 (`MODE_IN_CALL`), and the top activity was `com.samsung.android.incallui/...InCallActivity`.
  - `telephony.registry` showed `mCallState=0` for one SIM and `mCallState=2` (OFFHOOK) for the other. This is a dual-SIM phone and the call was on the second SIM.
- **Speech:** Saarthi held audio focus (`USAGE_ASSISTANCE_ACCESSIBILITY`) from 10:45:25.3 to 10:45:36.2, during the call.
- **Dismiss:** after "I understand", no overlay windows remain.
- **No text in logs:** logcat has 0 lines with the exact message phrases. The Saarthi process logged 0 lines matching "Cyber Crime", "parcel" or "Aadhaar". A loose search for "parcel" matched system classes such as `ParceledListSlice`, which are unrelated. The crash buffer is empty.
- **Family alert:** none, because no family is linked. The `scam_high` event post is NOT MEASURED on the device.
- **Not checked:** a remote-access app as the second trigger, and MIUI behaviour (Redmi).

## J1-en "Turn on Wi-Fi" (guidance regression check after the accessibility hook)

- **Flow:** Wi-Fi was off. Home, Message Chat, typed "Turn on Wi-Fi", "Yes, help me do this". After that the tester tapped only what Saarthi pointed at. The state log is in `companion_2026-12-10/J1_en_samsung.guidance.log`. No screenshots are committed, because they show the account name and photo.
- **Result: FAIL at step 4/4.** This is a Samsung (One UI) recipe gap, not a regression from the Scam Shield hook.
  1. Settings opened at its last scroll position (the bottom), so "Connections" was off screen and nothing was highlighted. After the tester scrolled up, "Connections" was boxed and the line read "Tap Connections". PASS after a manual scroll.
  2. On Connections, the Wi-Fi row was boxed with "Tap Internet or Wi-Fi.". PASS.
  3. On the Wi-Fi page, the line read "Tap the Wi-Fi switch to turn it…" (cut off), but **no box** appeared. The state machine went `HOLD reason=hysteresis:RecoverBack`, then `NOT_FOUND`, then `ladder:OVERFLOW_MENU`.
  4. The tester tapped the switch and `wifi_on=1`, but guidance stayed `HOLD reason=ambiguous` and never reached COMPLETED. The tester stopped it (`ABORTED reason=user_stop`).
- **Cause (from the UI dump):**
  - The Samsung main switch is `com.android.settings:id/sesl_switchbar_switch`, `android.widget.Switch`, with `content-desc="Off"` and no text.
  - The recipe `backend/app/recipes/settings/wifi_enable_v1.json` step w4 looks for a switch labelled "Use Wi-Fi" / "Wi-Fi" / "WLAN", with view-id hints `switch_widget` / `switch_bar`. None of these match the Samsung switch.
  - The same labels drive `pre.must_have` and `expected_after`, so the step cannot verify before or after the tap.
- **Not a hook regression:** steps 1–3 advanced normally, and the hook only forwards notification and window events to Scam Shield before the session check.
- Wi-Fi was turned off again after the run.

## Not run on this device

- SCAM_HIGH via a remote-access app (the call path is covered above).
- The 1-hour de-dup check.
- A WhatsApp message.
- J1 in ta/hi, J2 and J3 (J3 is not defined in the baseline).

Privacy: the screenshots are cropped below the status bar. The banner capture is cropped to the banner. The dialer capture is cropped to the number field. The raw notification dump was deleted after reading only the post time, and its UI dump was deleted because it held a call-log suggestion from the tester's phone.
