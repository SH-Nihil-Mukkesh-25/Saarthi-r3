# Maga parity plan: the 14 places Maga is better, and the family website

Branch `companion-layer`. Created 2026-12-10, after the Saarthi vs Maga comparison. Feature IDs come from [MAGA_MIGRATION_TRACKER.md](MAGA_MIGRATION_TRACKER.md).

Scope:
- every row of the comparison's "Maga is better" list;
- a family website modelled on Maga's `web/` ("Maga for Family"), in its own folder, `family-web/`.

Rules that still apply to every step:
- Guide-only. No tap, type, gesture or call is made for her.
- Consent stays OFF by default. No transcript, screen text or memory goes to the family.
- Authenticated APIs only. The website uses the caregiver token, and the backend checks it on every route.
- EN/TA/HI. Every new TA/HI line is NEEDS NATIVE REVIEW.
- Each step: tests first, implement, run tests, record it in the log below, then commit only the step's paths.
- No device runs without the owner's go-ahead. Device behaviour stays DONE-UNVERIFIED.

## Steps

| Step | IDs | What | Where | Done when |
|---|---|---|---|---|
| P1 | B10 | The intent prompt gets the last two turns (redacted, capped) so "that one" and "yes, do it" make sense | `backend/app/agent/nodes/intent.py` | pytest shows the turns in the prompt, capped and redacted |
| P2 | A02 | Reply in the language she spoke this turn. The transcript's script decides: Tamil script gives `ta`, Devanagari gives `hi`; Latin text keeps her saved language. Captions follow. Her saved setting is not changed. | `backend/app/api/v1/sessions.py`, new `backend/app/agent/spoken_language.py` | pytest for each switch and for "ok"/Latin text keeping the setting |
| P3 | B31 | More than one family member per household. Each claim adds a caregiver row with its own token hash instead of replacing the last one. Revoke removes them all. A caregiver can leave on their own. | `backend/app/db/models.py`, migration `0011`, `backend/app/companion/family/core.py`, `backend/app/api/v1/family.py` | pytest: two caregivers both read; one leaves, the other still reads; revoke removes both |
| P4 | E12 | Daily letters: one template brief stored per household per day, in the caregiver's language, listed newest first | `backend/app/companion/family/letters.py`, `GET /v1/family/{id}/letters` | pytest: stored once a day (idempotent), template text only |
| P5 | E22 | Nudges with evidence: rules over the last 7 days of derived events, each nudge citing the event rows it came from | `backend/app/companion/family/nudges.py`, `GET /v1/family/{id}/nudges` | pytest per rule; no nudge without rows |
| P6 | E03, E23, website | `family-web/`: Next.js + TypeScript + Tailwind in the Saarthi palette. Pages: home (status sentence, brief, dose rings, day timeline, nudges, Remind now), medicines, alerts (live), lessons, ask, letters, settings, pair. Parent switcher across every parent this browser has paired. API calls go through a same-origin proxy to the backend. | `family-web/` | `npm run build` and lint pass; unit tests for status, rings and the parent store; browser check against a local backend |
| P7 | B03 | Neural voice by clause: the first clause is synthesised and played while the rest is made | `backend/app/integrations/voice/service.py` `/tts/stream`, `K/voice/NeuralVoicePlayer.kt` | pytest for clause splitting in EN/TA/HI; first audio no later than before |
| P8 | A09 | She picks a son or daughter voice. Each language gets a male and a female speaker. Hindi lines where Saarthi speaks of itself agree with the voice. | `backend/app/core/config.py`, preferences, Settings, templates | pytest for speaker choice; template check for both forms |
| P9 | A07 | Barge-in: speaking while Saarthi talks stops its voice. An energy detector watches the microphone during playback, with echo cancelling, and needs a level above the playback leak for 300 ms. Setting "Stop when I speak", default OFF until a device run proves no false stops. | `K/voice/BargeInDetector.kt` (pure), `TtsSpeaker.kt`, `NeuralVoicePlayer.kt` | Kotlin tests for the detector (speech, echo, silence, short noise) |
| P10 | A06, A18 | Answer window: after Saarthi asks a yes/no question, the mic opens once for 6 s; never after media or music. The family lesson invite and the "Shall I call your family?" offer accept a spoken yes or no as well as a tap. | `L/companion/family/family_task_flow.dart`, `L/companion/med/med_intercept.dart` callers, `K/voice/ControlGrammar.kt` | Dart tests: spoken yes starts, spoken no declines, silence leaves the buttons |
| P11 | A10, A40 | Onboarding speaks each step and has a voice test: plays a sample, asks "Can you hear me clearly?", offers Slower and Louder. After accessibility is on, Saarthi's own spotlight shows the next Settings switch. | `L/features/onboarding/` | widget tests for the voice test and spoken steps |
| P12 | A38 | When a family lesson is waiting and Saarthi is not in front, a banner shows over other apps (overlay permission already held). Tapping it opens the invite; nothing starts by itself. | `K/companion/FamilyBanner.kt`, bridge, poller | Kotlin/Dart tests for show, tap and expiry |
| P13 | A35 | A red flag heard through the orb outside the app gets a full-screen card (108 / Call family / No), like the medicine card. Dialer pre-fill only. | `K/companion/med/RedFlagActivity.kt`, voice path | Kotlin tests for routing and the three buttons |
| P14 | C05, C11 | Memory: facts are searched through `facts_fts`; a changed fact is superseded (`valid_to`), never overwritten; "forget" hides every version | `K/companion/memory/` | Kotlin tests for search, supersede and forget |
| P15 | all | Full Android, Flutter and pytest suites; tracker and PROGRESS updated | docs | results recorded below |

`K/` = `mobile/android/app/src/main/kotlin/ai/saarthi/`, `L/` = `mobile/lib/`.

Order: P1–P5 (backend) first, because the website (P6) needs P3–P5. P7–P13 are phone work. P14 memory. P15 last.

## Defaults chosen in this plan

- Barge-in ships OFF (P9). Speaker echo can stop Saarthi mid-sentence, and that can only be ruled out on a phone.
- The website proxies to the backend, so no CORS change is needed. The backend URL comes from `SAARTHI_API_URL`.
- The old `backend/app/web/family.html` stays. The new site lives beside it, and nothing is deleted.

## Log

Each step is recorded when it finishes: date, commit, tests and their results, and anything left open.

| Step | Status | Commit | Tests | Notes |
|---|---|---|---|---|
| P1 B10 | DONE-UNVERIFIED (tests only) | see git log `feat(agent): recent turns` | `tests/agent/test_recent_turns.py` 5 passed; `tests/agent` + `tests/api` 188 passed, 2 failed (both on the baseline list) | Only her own turns are stored (`role: user`), so the block has her words, not Saarthi's. Numbers masked with `redact_for_companion`, 120 chars a line, last 2 turns. |
| P2 A02 | DONE-UNVERIFIED (tests only) | see git log `feat(agent): reply in the spoken script` | `tests/agent/test_spoken_language.py` 11 passed | Script decides: 2+ Tamil letters and no Devanagari give `ta`, and the reverse gives `hi`. Latin text keeps the saved language, as does `ta_mixed` with Tamil script. If an install has no preference row, the per-turn copy carries into the next Latin turn. Every install made through `POST /v1/sessions` has a row. `test_invariant6_consent_and_pii_gate_enforced` failed once in 4 full runs and passed alone and in the other 3. It is flaky, not caused by this step. |
| P3 B31 | DONE-UNVERIFIED (tests only) | see git log `feat(family): several family members` | `tests/companion/test_family_members.py` 7 passed; `tests/companion` + `tests/api` + `tests/agent` 299 passed, 2 failed (baseline) | `family_households.caregivers` (JSON, migration `0011`) holds up to 5 members, each `{id, h, name, relation, lang}`. A household paired before this keeps its member in `caregiver_token_hash` and still works. New routes: `GET /v1/family/{id}/members` (names and relations only) and `POST /v1/family/{id}/leave`. `/day`, `/brief`, `/skills`, `/ask` use the reading member's own name and language. Behaviour change: showing a new pairing QR on the phone no longer unlinks the existing member; it adds one. The phone's "Turn off" still removes every member. |
| P4 E12 | DONE-UNVERIFIED (tests only) | see git log `feat(family): daily letters` | `tests/companion/test_family_letters.py` 5 passed, `test_family_brief.py` still green; suites 304 passed, 2 failed (baseline) | `family_letters` (migration `0012`) stores counts and skill ids per IST day, never text, so each member reads it in their own language. A day is stored once it ended more than 24 h ago, because the phone outbox can deliver late; until then it is computed live. 14 days shown, 30 kept, revoke deletes them. `GET /v1/family/{id}/letters?lang=`. The brief and the letters share `day_summary` and `day_counts`. Tests were written before the code but not run red first. |
| P5 E22 | DONE-UNVERIFIED (tests only) | see git log `feat(family): nudges with evidence` | `tests/companion/test_family_nudges.py` 9 passed | Rules over the last 7 days, most urgent first. Health warning (any), the same medicine missed twice, 2+ scams, 2+ lessons declined, and no phone activity for 48 h after earlier activity. Each nudge lists up to 10 cited event rows (`id`, `kind`, `ts`). Template text in EN/TA/HI; TA/HI need native review. `GET /v1/family/{id}/nudges?lang=`. |
| P3–P5 review fixes | DONE-UNVERIFIED (tests only) | see git log `fix(family): review fixes for members and letters` | `test_family_members.py` 10 passed; suites 316 passed, 2 failed (baseline) | A security review of P3–P5 found no authz bypass or token leak. It did find three MEDIUM issues, all fixed. (1) Writes to the member list now lock the household row (`with_for_update`), so two claims, or a claim and a leave, cannot lose each other's change. (2) A new QR now adds a member instead of replacing the old one, so a claim is announced on the phone straight away, with or without a profile, and the phone can list members and remove one (`GET /v1/family/pair/members`, `POST /v1/family/pair/members/{id}/remove`, device auth). (3) Two `/letters` calls storing the same day no longer fail with a 500. Open: the phone UI does not show the member list yet; the routes exist. The pairing code still lives 24 h and works once. |
| P6 E03, E23, website | DONE-UNVERIFIED (local browser check, not deployed) | see git log `feat(family-web)` | `npm test` 26 passed (parents store, status line, day marks, event words, proxy allowlist, SSE frames); `eslint`, `tsc` and `next build` clean. Browser check against a local backend from this branch (SQLite, mock mode, 2 seeded households): pair by code with profile; home cards for 2 parents; switcher; day view with rings, arc, nudges and "Why?" evidence; Remind now; letters; alerts with a live event arriving without reload; lessons send; settings with members; mobile layout at 375 px. The proxy returned 404 for `pair/create`, `pair/revoke`, `poke/poll`, `devices/register` and `pair/members`, and 403 for `/day` without a token. | `family-web/`: Next.js 16, Tailwind 4 and lucide icons, no component kit. Saarthi palette. All calls go through a same-origin allowlisted proxy that forwards only the caregiver token. Links are kept in localStorage, up to 8 parents. CI job `family-web` added. Seen in the check: with SQLite, an event sent with a +05:30 offset is read back 5.5 h late, because SQLite stores no zone; events sent in UTC (the live test) show correctly. The interface is English only. Ask needs a real LLM key: in mock mode it answers "no record". The pairing claim limiter sees the proxy's address (see README). Adding medicines from the site is still E04. |
