# Family Link — L1 inventory (before any change)

Date: 2026-12-10. Branch `companion-layer` at `b4579a8`. Read-only survey; no code changed in L1.

## Server: `backend/app/api/v1/family.py` (router prefix `/v1/family`)

| Endpoint | Auth | Returns today | Notes |
|---|---|---|---|
| `GET /family` (page router, no `/v1`) | none | `backend/app/web/family.html` | Static page. |
| `POST /pair/create` | device JWT | `{family_id, pairing_code (6 digits), pair_uri "saarthi://pair?code=..&id=..", expires_at (+24h)}` | 403 unless `consent_family_status: true`. One household per `install_id`; re-create rotates the code and clears the caregiver token. |
| `POST /pair/claim` | none | `{family_id, caregiver_token "cg_...", caregiver_name}` | Needs `family_id` **and** code. Token stored as SHA-256 hash. Code cleared after claim. No attempt limit. |
| `POST /pair/revoke` | device JWT | `{revoked: true}` | Consent off, token hash, code and poke cleared; deletes `family_reminders` and `safety_events` for the household. Household row kept. |
| `POST /reminders/outcome` | device JWT | `{label, scheduled_hhmm, status}` | Upsert of a dose ring. 403 when consent off. |
| `GET /{family_id}/day` | `X-Caregiver-Token` | `{family_id, caregiver_name, consent_family_status, members[1], dose_rings[], task_outcomes[1], safety_alerts{0,0}, pending_poke_label}` | `language` hardcoded `"en"`; `safety_alerts` hardcoded zeros; `task_outcomes` counts all TaskRuns. Demo id `demo_meena_sundar` returns a canned payload with hardcoded names. |
| `GET /{family_id}/brief` | caregiver | `{family_id, summary, consent_family_status}` | English-only f-string from counts. |
| `POST /{family_id}/remind-now` | caregiver | `{queued, label}` | Sets `pending_poke_label`. |
| `GET /poke/poll` | device JWT | `{pending, label}` | One-shot: clears the label on read. **No phone code calls it today.** |

## Server: `backend/app/api/v1/companion_events.py` (Foundations)

| Endpoint | Auth | Returns |
|---|---|---|
| `POST /{family_id}/events` | device JWT, must own household | `{stored}`; 202 + dropped when consent off; idempotent by event id; publishes to the SSE broker. |
| `GET /{family_id}/events?since=&limit=` | caregiver | `{events: [...]}` newest first, family-visible only. |
| `GET /{family_id}/stream` | caregiver | SSE: `: connected`, `event: companion` frames, heartbeat every 15 s. |

`CompanionEvent` (`backend/app/companion/events.py`): closed `kind` and `severity` enums, dotted
`summary_key`, `params` limited to `count, label, skill_id, task_id, scam_type, source,
consent_key, consent_on`. `skill_id` / `task_id` must match `^[a-z][a-z0-9_]{0,47}$`, which
**rejects curriculum ids with dots** (`wa.video_call`).

## Models (`backend/app/db/models.py`)

- `FamilyHouseholdRow` (`family_households`): `family_id` PK, `install_id` unique, `elder_name`,
  `caregiver_name`, `pairing_code`, `pairing_expires_at`, `caregiver_token_hash`,
  `consent_family_status`, `pending_poke_label`, `pending_poke_at`, `created_at`.
  **One caregiver per household** (single token hash, single name). Multi-member = P2.
  No relation or language column.
- `FamilyReminderRow` (`family_reminders`): `family_id`, `label`, `scheduled_hhmm`, `status`.
- `SafetyEventRow` (`safety_events`, alembic `0007`).
- Tables are created by `Base.metadata.create_all` at startup; alembic revisions exist up to `0007`.

## Phone

- `preferences_screen.dart` `family_consent_switch`: stores a local SharedPreferences flag
  (`MedRemindersStore.setFamilyConsent`). It does not call the server.
- Native `ConsentStore` holds `share_with_family` (default OFF); `PrefsFamilyLink` holds
  family id / name / phone but nothing writes it (no phone-side pairing flow).
- No Dart or Kotlin code calls `/family/pair/create` or `/family/poke/poll`.

## Curriculum

`backend/app/recipes/starter_curriculum.py` and `mobile/lib/core/starter_curriculum.dart`:
15 skills, ids `sys.font_size`, `sys.brightness`, `sys.torch`, `sys.wifi_connect`,
`sys.volume_ring`, `clock.set_alarm`, `contacts.save_number`, `phone.call_contact`,
`wa.font_size`, `wa.voice_message`, `wa.video_call`, `photos.share_to_whatsapp`, `yt.captions`,
`wa.block_contact`, `sys.app_notifications_off`. Each has EN/TA/HI title and prompt.

## Gaps this prompt fills

1. Pairing needs both id and code; QR prompt wants code only → claim by code alone.
2. No caregiver relation/language → new nullable columns.
3. Brief is English f-string → template brief in EN/TA/HI from events.
4. No task channel → `family_tasks` table and phone endpoints, delivered with `poke/poll`.
5. Event ids reject dotted skill ids → widen `skill_id` to allow `.`.
6. Revoke does not touch tasks → purge them too.
