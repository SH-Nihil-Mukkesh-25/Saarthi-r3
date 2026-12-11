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
| `dose_time` | `HH:MM`, 24 h, `^([01]\d\|2[0-3]):[0-5]\d$` |

Any other key is rejected. An event never carries message text, numbers or free text. A medicine name appears only as `label` and only for a reminder the family typed themselves (source `family`); a reminder the senior added on the phone sends `dose_time` alone.

## 2. Event endpoints

| Method and path | Auth | Result |
|---|---|---|
| `POST /v1/family/{family_id}/events` | device Bearer | `201 {"stored": true}`. `{"stored": false}` for a duplicate id. `202 {"stored": false}` when the household has no family consent. 403 if the household is not this install's. 400 on a bad body. |
| `GET /v1/family/{family_id}/events?since&limit` | `X-Caregiver-Token` | `{"events": [...]}` with family-visible events only, newest first |
| `GET /v1/family/{family_id}/stream` | `X-Caregiver-Token` | SSE. It opens with `: connected`, sends `: heartbeat` every 15 s, and sends `event: companion` / `data: <event json>`. |

| `POST /v1/family/phone/setup` | device Bearer | Maga port E19. Body `{"steps": {"accessibility", "overlay", "mic", "notifications", "voice_test"}}`, all five booleans, no other keys (400 otherwise). `{"saved": true}`; 404 when this install is not paired. The phone sends it from the family poll when the values change, and again every 30 min. |
| `GET /v1/family/{family_id}/setup` | `X-Caregiver-Token` | `{"steps": {...five booleans...}, "updated_at": ISO or null}`. 403 for another household's token. |

Revoking pairing deletes the household's `safety_events` rows and the setup steps.

The server gate is the household's link (`consent_family_status`, cleared only by `/pair/revoke`), not a per-kind consent. Which kinds leave the phone is decided on the phone (section 8). So a `red_flag` sent with `share_with_family` OFF and `emergency_sharing` ON is stored while the household is linked.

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

## 7. Medicine reminders (phone)

Package `ai.saarthi.companion.med`. Pure Kotlin core; Android adapters are thin.

- **Reminder:** `{id ^[a-z0-9_]{1,48}$, label <= 40 chars (no 4+ digit run, no PAN shape), purpose bp|sugar|thyroid|heart|pain|other|null, times ["HH:MM", 1..6], days 1..7 (ISO), source local|family, active}`.
- **Dose id:** `reminderId@yyyy-MM-ddTHH:mm` (local slot). One dose per slot; a slot is never fired twice.
- **States:** `FIRED`, `ESCALATING`, `SNOOZED` (open) and `TAKEN`, `MISSED`, `CLOSED` (closed). SCHEDULED is implicit: a slot with no dose yet.
- **Timing (`MedTiming`, product defaults):** repeat every 10 min, 3 repeats, missed at T+40; snooze 15 min, at most 2 snoozes; look-back 24 h; closed doses kept 3 days.
- **Phone off:** a slot that passed while the phone was off is reported as `missed_unseen` when the phone next wakes, within the 24 h look-back. There is no server watchdog, so a phone that stays off reports nothing.
- **Wake:** one `AlarmManager` PendingIntent for the earliest due action. Mechanism `alarm_clock` (default), `exact_idle`, or `inexact_idle` (used when exact alarms are not allowed).
- **Re-arm:** on app start, `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`, `TIME_SET` and `TIMEZONE_CHANGED`.
- **Presentation:** a full-screen card (large Taken / Later) when allowed and no call or guidance session is active; otherwise a heads-up notification with the same two actions. During a call or guidance the quiet channel is used and nothing is spoken.
- **Storage:** prefs `saarthi_med_state` (JSON v1). An unreadable entry is dropped; the rest load.
- **Demo switches:** debug and demo builds only (`src/medDemo`). `adb shell am broadcast -a ai.saarthi.med.demo.SET -n ai.saarthi/ai.saarthi.companion.med.demo.MedDemoReceiver --es timing fast|default --es mechanism alarm_clock|exact_idle|inexact_idle`. `verifyNoTeachModeInRelease` fails the release build if any demo name appears in `src/main` or `src/release`.

### Bridge methods (`saarthi/companion`)

| Method | Args | Returns |
|---|---|---|
| `med.list` | none | `{reminders: [{id, label, purpose, times, days, source, active}], doses: [{reminderId, slot, time, state}]}` |
| `med.upsert` | `{id?, label, purpose?, times: ["HH:MM"], days?, source?, active?}` | `{ok: true, id}` or `{ok: false, errors: [...]}` |
| `med.remove` | `{id}` | `true` |
| `med.migrate` | `{items: [{id, label, hhmm}]}` | count added. Idempotent: ids already present are skipped. |
| `med.route` | `{text, lang}` | `{kind: red_flag\|answer\|decline\|taken\|none, text, ruleId, offerFamily, family}`. For `taken` the phone has already closed the dose (same path as the card's Taken button, so `dose_taken` is sent as usual). |
| `med.redFlagAction` | `{action: ambulance\|family\|no, lang}` | `{dialed, text}` |
| `med.dialFamily` | none | `true` if the dialer opened with the linked family number |
| `med.flush` | none | `true` (kicks the event outbox) |
| `med.status` | none | `{wakeMechanism}` |

Dialling is `ACTION_DIAL` only, to `108` or the linked family number. A number from Dart is never used.

## 8. Medicine events and the outbox

| Outcome | kind | severity | summary_key | params |
|---|---|---|---|---|
| Taken | `dose_taken` | info | `med.dose.taken` | `dose_time`, `label` (family source only) |
| Later | `dose_snoozed` | info | `med.dose.snoozed` | same |
| Missed | `missed_dose` | high | `med.dose.missed` | same |
| Missed while the phone was off | `missed_dose` | high | `med.dose.missed_unseen` | same |
| Red flag, senior chose ambulance or family | `red_flag` | high | `redflag.raised` | none |

- **Gate on the phone:** `red_flag` leaves only when `emergency_sharing` is ON. Every other kind needs `share_with_family` ON. A family link is required for both.
- **Stop sharing** (voice or Settings) sets both `share_with_family` and `emergency_sharing` OFF.
- **Event id:** `UUID.nameUUIDFromBytes("med|<doseId>|<kind>|<n>")`, so a retry or a replay after process death cannot create a second row.
- **Outbox** (prefs `saarthi_event_outbox`):
  - de-duplicates by event id;
  - retries with backoff 30 s × 2^n, capped at 30 min;
  - drops items older than 7 days, and keeps at most 200;
  - remembers the last 500 delivered ids.
  - Turning a consent OFF purges the queued events that consent covered.
  - A WorkManager job (`companion_event_outbox`, network required) flushes it.
- **Send result:** 2xx (including 202) is delivered. 401, 408, 429, 5xx, an IO error, or a missing base URL or token is retried. Anything else, or a gate that is off, is dropped.

## 9. Medicine questions and red flags (phone only)

- `MedIntercept` runs in chat before the backend. A message it handles is never sent to the server.
- **Order:**
  1. red flag;
  2. setup phrases ("add a reminder") pass through;
  3. "did I take it?" answered from today's dose log (open, taken, missed);
  4. "I took it" closes a dose only while one is open, never on a negated sentence or a question, and only when exactly one open dose fits (by name when one is said); otherwise it asks which;
  5. which medicine now / next;
  6. what a medicine is for;
  7. any other medicine question gets a decline plus an offer to call the family.
- Answers come only from the reminder's label, purpose, times and the dose log through TemplateLines keys `med.answer.*`, `med.taken.*`, `med.status.*`, `med.decline*` and `redflag.*`. No LLM writes a word.
- **Red-flag rules:** `assets/companion/redflag_rules.json`, covering chest pain, heart attack, breathing, stroke, unconscious, bleeding, seizure, poisoning, allergy, self harm and explicit emergency.
  - Text is normalised first: lowercase, NFD, nukta removed, chandrabindu folded to anusvara, punctuation to spaces.
  - Matching is word-start, with per-rule and global `unless` lists.
- **On a hit:** a dialog asks first, offering Ambulance (108), Call family, or No. A yes opens the dialer pre-filled. Nothing is ever dialled automatically.
- **Datasets:** `src/test/resources/redflag/positive.txt` and `benign.txt`. `RedFlagDetectorTest` reports false negatives and false positives separately to `build/redflag_eval/report.txt`.