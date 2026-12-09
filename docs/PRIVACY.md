# Saarthi AI — Privacy & Data Flow (DPDP Act 2023 Readiness)

## 1. On-Device vs. Cloud Data Flow
All cloud processing is hosted in **Mumbai, India (`asia-south1`)**.

| Data Category | Stays On-Device | Sent to Cloud (`asia-south1`) | Retention / Notes |
|---|---|---|---|
| Raw screen text, phone numbers, UPI IDs, emails, cards, Aadhaar | **Yes** (`Redactor.kt`) | **Never** | Masked locally (`[phone]`, `[upi]`, `[email]`, `[card]`, `[account]`) before leaving device. |
| Passwords, OTPs, banking/UPI apps, `FLAG_SECURE` screens | **Yes** (`SensitiveScreenDetector.kt`) | **Zero screen content** (only `SENSITIVE` halt signal) | Overlay closes immediately; never waits on network. |
| Scam call state (`READ_PHONE_STATE`) | **Yes** (`ScamGuard.kt`) | **Never** | Local pause/warn prompt during active call + payment/remote-access app. |
| Redacted `ScreenSnapshot` / `ScreenDiff` | Prepared on device | **Yes** (TLS/WSS) | Ephemeral Redis session TTL (30 min) for live guidance; discarded after session. |
| Voice audio | Captured on device | **Yes** (TLS/WSS to Saarthi, then Sarvam; ElevenLabs only if Sarvam fails) | Streamed for speech-to-text and live captions; held in memory for the turn only, never stored by Saarthi. Per-phone daily cap. |
| Words Saarthi speaks (Natural voice, default on) | Off in Settings > Natural voice: phone voice only, nothing sent | **Yes** (guidance text only, never screen content) to Sarvam; ElevenLabs only if Sarvam fails | Synthesized audio cached on the backend by a hash of the text; the phone keeps recent clips in memory only. |
| Opt-in Trace Logs (`consent_trace = true`, default `false`) | Opt-in only | **Yes** (redacted steps only) | Passed through `assert_trace_pii_free`; user can delete anytime. |
| Opt-in Vision Fallback (`visual_fallback = true`, default `false`) | Content regions blurred & downscaled on device | **Yes** (temporary JPEG for single turn) | **Deleted immediately** after Gemini call; never stored in traces or DB. |
| Local Medicine Reminders (`med_reminders.dart`) | **Yes** (`SharedPreferences` / local phone schedule) | **Only** dose status (`taken`/`due`/`snoozed`) if `consent_family_status = true` | Prescriptions, symptoms, and conversations never leave device. |
| Opt-in Family Status View (`/family`, default `false`) | Opt-in only; revocable any time (`POST /v1/family/pair/revoke`) | **Only** dose rings, safe task counts & safety hold badge | Passwordless `saarthi://pair` 6-digit code; SHA-256 caregiver token; zero transcripts or screen text ever exposed. |

## 2. User Controls & Per-Device Deletion
- Both **Trace Logging** (`consent_trace`), **Visual Guide Fallback** (`visual_fallback`), and **Family Status Sharing** (`consent_family_status`) default to **OFF**.
- **Per-device deletion:** `DELETE /v1/devices/me` and `DELETE /v1/devices/me/data` delete the `Install` record (cascading `Preference`, `Consent`, `Session`, `TaskRun`), and delete all `TraceLogRow` entries for that `install_id`.

## 3. DPDP Act 2023 Legal-Review Flags
> [!IMPORTANT]
> The following items require formal legal counsel sign-off prior to public launch in India:
1. **Verifiable Consent & Elder Caregiver Flows:** Confirm notice language (EN/TA/HI) satisfies Section 5 itemized notice requirements under India's Digital Personal Data Protection Act, 2023.
2. **Cross-Border Subprocessor Addendum:** Sarvam (STT/TTS), ElevenLabs (fallback STT/TTS) and Gemini API endpoints must be verified for India data residency or covered by approved DPDP cross-border transfer terms.
3. **Data Principal Rights & Grievance Officer:** Populate Data Protection / Grievance Officer contact details in the Play Store privacy policy URL and in-app Consent screen before production release.
