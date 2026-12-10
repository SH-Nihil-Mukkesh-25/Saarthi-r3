# Companion layer contracts

Branch `companion-layer`. These are the shapes the phone, backend and family page share. Change a shape here first, then change the code and the contract tests together.

## 1. CompanionEvent

- **Server:** `backend/app/companion/events.py`.
- **Phone:** `mobile/android/.../companion/CompanionEvent.kt`.
- **Validation:** the same on both sides.

```json
{
  "id": "uuid (36 chars)",
  "ts": "2026-12-10T09:30:00Z",
  "kind": "scam_flagged | scam_high | dose_taken | dose_snoozed | missed_dose | red_flag | task_sent | task_accepted | task_declined | task_done | read_done | skill_learned | pairing_connected | consent_changed",
  "severity": "info | warn | high",
  "summary_key": "dotted lower_snake, 2..5 parts, <= 64 chars, e.g. scam.flagged.kyc",
  "params": { "closed keys only, see below" },
  "family_visible": true
}
```

`params` must arrive as a JSON object, never as a string. The allowed keys are:

| key | value |
|---|---|
| `count` | int 0..10000 |
| `label` | string 1..40 chars, no 4+ digit run, no PAN shape |
| `skill_id` | curriculum id, `^[a-z][a-z0-9_]{0,23}(\.[a-z][a-z0-9_]{0,23}){0,2}$` (e.g. `wa.video_call`) |
| `task_id` | `^[a-z][a-z0-9_]{0,47}$` |
| `scam_type` | `otp, kyc, prize, digital_arrest, remote_access, upi_collect, phishing_link` |
| `source` | `sms, whatsapp, screen, share, call` |
| `consent_key` | one of the six consent keys |
| `consent_on` | bool |

Any other key is rejected. An event never carries message text, numbers, medicine names or free text.

## 2. Event endpoints

| Method and path | Auth | Result |
|---|---|---|
| `POST /v1/family/{family_id}/events` | device Bearer | `201 {"stored": true}`. `{"stored": false}` for a duplicate id. `202 {"stored": false}` when the household has no family consent. 403 if the household is not this install's. 400 on a bad body. |
| `GET /v1/family/{family_id}/events?since&limit` | `X-Caregiver-Token` | `{"events": [...]}` with family-visible events only, newest first |
| `GET /v1/family/{family_id}/stream` | `X-Caregiver-Token` | SSE. It opens with `: connected`, sends `: heartbeat` every 15 s, and sends `event: companion` / `data: <event json>`. |

Revoking pairing deletes the household's `safety_events` rows.

## 3. Scam check (tier 2)

`POST /v1/scam/check` with a device Bearer token.

Request:

```json
{"redacted_text": "<= 1000 chars", "source": "sms|whatsapp|screen|share", "tier1_score": 0.0, "lang": "en|ta|hi"}
```

Response:

```json
{"scam_type": "kyc|...|null", "confidence": 0.0, "tier": "llm|fallback", "fallback": "timeout|unavailable|invalid|cap|null"}
```

Rules for the request and response:
- The phone sends only `Redactor.redactForCompanion` output. The `CompanionRedactedText` type enforces this.
- The server redacts again and truncates to 600 chars.
- LLM: the Groq fast tier with a 2.5 s timeout, capped at `SCAM_TIER2_DAILY_PER_INSTALL` calls (default 30).
- The LLM returns a category only, never words the senior hears.
- Logs carry request id, verdict, tier and latency only.

## 4. Bridge `saarthi/companion` (MethodChannel)

| Method | Args | Returns |
|---|---|---|
| `getConsents` | none | `{consent_key: bool}` for all six keys. Default false. |
| `setConsent` | `{key, on: bool, source: "settings"\|"voice"}` | `true` if saved. `false` for an unknown key, a non-bool value or an unknown source. |
| `getDisclosure` | `{key, lang}` | the vetted disclosure line, or null |
| `setFamilyLink` | `{familyId, name, phone}` | `true`. A phone number that is not 6–15 digits is dropped. |

Consent keys: `scam_read_messages`, `share_with_family`, `emergency_sharing`, `camera_reading`, `medicine_from_family`, `memory_save`. Every key starts OFF. Turning `scam_read_messages` from ON to OFF clears the Scam Shield de-dup cache, the last flag, the remote-access state and the banner.

## 5. TemplateLines

- Location: `mobile/android/app/src/main/assets/companion/templates.<en|ta|hi>.json`.
- Shape: `{"key": {"text": "...", "review": "ok" | "NEEDS NATIVE REVIEW"}}`.
- Placeholders use the form `{family}`.
- Every key exists in all three languages, with the same placeholders. `TemplateLinesTest` checks this.

## 6. Scam Shield on the phone

- **Notification intake:** only `TYPE_NOTIFICATION_STATE_CHANGED` from WhatsApp, WhatsApp Business and the default SMS app. The event is dropped before its text is read if the package is not allowlisted or `scam_read_messages` is OFF. The share target works with that consent OFF.
- **Tier 1:** `ScamRuleEngine.assess(redactForCompanion(text))`. A score of 60 or more is SCAM, 30 to 59 is UNSURE (sent to tier 2), and anything lower is PASS.
- **SCAM_HIGH:** scam text AND (an active call OR a remote-access app in the foreground) within 10 minutes, in either order.
- **De-dup:** SHA-256 of the redacted text, kept in memory for 1 hour.
- **Follow-ups:** `ACTION_DIAL` only, to the family number if linked and to `1930`.
