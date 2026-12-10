# Scam Shield device run, 2026-12-10

- **Device:** Samsung SM-S721B, Android 17. This is **not the Redmi**, so these runs do not meet the evidence rule for COMPLETE and MIUI behaviour is untested.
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

## Not run on this device

- **S5/S9 notification banner:** needs Saarthi's accessibility service re-enabled after the reinstall, "Warn me about scam messages" turned on, and a real SMS or WhatsApp message from another phone.
- **SCAM_HIGH:** scam message plus a call or a remote-access app.
- **J1–J3:** must be re-run on the Redmi (MIUI journeys).

Privacy: the screenshots are cropped below the status bar. The dialer capture is cropped to the number field, and its UI dump was deleted because it held a call-log suggestion from the tester's phone.
