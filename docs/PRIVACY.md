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
| Smart sight (`visual_fallback = true`, default `false`) | **Yes**: screen pictures for local perception stay on the phone (Phase 3: Circle-to-Ask no longer uploads images) | **No pictures** | Pictures are processed in memory on the phone and discarded. |
| Cloud Vision (separate consent, default OFF; server switch `VISION_CLOUD_ENABLED`, default `false`) | A crop around on-device candidates is redacted on the phone first: every OCR-detected text line and accessibility text/input region is pixelated (no word is treated as safe); if text may have been missed, an engine is not verified, or the screen is sensitive/secure, **nothing is sent** | **Only when consent, server switch and a verified redaction engine all allow it**: one blurred JPEG crop (≤ 768 px, ≤ 300 KB) with numbered boxes, candidate ids, already-redacted accessibility labels, and the step target text; sent to Saarthi, then to Groq (model `qwen/qwen3.8-27b`) | Image held in memory for the call only, never stored or logged; counts, tokens and cost estimates are kept per day. **Live transmission is disabled** until a real on-device OCR/redaction engine is independently verified (allowlist `VISION_REDACTION_ENGINES_ALLOWED` is empty). Redaction is automatic and can miss things. |
| Local Medicine Reminders (`med_reminders.dart`) | **Yes** (`SharedPreferences` / local phone schedule) | **Only** dose status (`taken`/`due`/`snoozed`) if `consent_family_status = true` | Prescriptions, symptoms, and conversations never leave device. |
| Opt-in Family Status View (`/family`, default `false`) | Opt-in only; revocable any time (`POST /v1/family/pair/revoke`) | **Only** dose rings, safe task counts & safety hold badge | Passwordless `saarthi://pair` 6-digit code; SHA-256 caregiver token; zero transcripts or screen text ever exposed. |

## 2. User Controls & Per-Device Deletion
- **Trace Logging** (`consent_trace`), **Smart sight** (`visual_fallback`), **Cloud Vision** (`vision_consent`, explicit agreement to a versioned disclosure) and **Family Status Sharing** (`consent_family_status`) default to **OFF**. Revoking Cloud Vision takes effect on the phone at once, even offline, and the server re-checks consent on every request.
- Device deletion also removes Cloud Vision consent and per-device vision usage counters.
- **Per-device deletion:** `DELETE /v1/devices/me` and `DELETE /v1/devices/me/data` delete the `Install` record (cascading `Preference`, `Consent`, `Session`, `TaskRun`), and delete all `TraceLogRow` entries for that `install_id`.

## 3. DPDP Act 2023 Legal-Review Flags
> [!IMPORTANT]
> The following items require formal legal counsel sign-off prior to public launch in India:
1. **Verifiable Consent & Elder Caregiver Flows:** Confirm notice language (EN/TA/HI) satisfies Section 5 itemized notice requirements under India's Digital Personal Data Protection Act, 2023.
2. **Cross-Border Subprocessor Addendum:** Sarvam (STT/TTS), ElevenLabs (fallback STT/TTS) and Groq (Cloud Vision, Qwen 3.8 27B) endpoints must be verified for India data residency or covered by approved DPDP cross-border transfer terms.
3. **Data Principal Rights & Grievance Officer:** Populate Data Protection / Grievance Officer contact details in the Play Store privacy policy URL and in-app Consent screen before production release.
