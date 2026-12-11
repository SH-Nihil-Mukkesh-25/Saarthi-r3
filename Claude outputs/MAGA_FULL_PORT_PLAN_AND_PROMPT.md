# Maga → Saarthi: full port plan and coding prompt

Date: 2026-12-11. Branch: `companion-layer` (Saarthi-r3). Reference: `D:\Hachaton_projects\ScalerXwispr_Harrington\nihil_rerpo\inspiration\maga` (MIT, © 2026 Siddartha Aralakuppe Yogesha).

Goal from the owner: every Maga feature comes into Saarthi as an **extra feature**. Take Maga's code directly where it fits. The family website gets Maga's pages and copy, in Saarthi's own look (ivory, terracotta, sage, serif display). Memory comes over too, including the memory graph on the website.

Part 1 is the plan. Part 2 is a prompt to paste into a fresh coding session.

---

## Part 1: The plan

### 1.1 Where things stand (do not redo)

`docs/companion/MAGA_MIGRATION_TRACKER.md` tracks all 144 Maga feature IDs. Status on 2026-12-11:

| Status | Count | Meaning for this plan |
|---|---:|---|
| COMPLETE / DONE-UNVERIFIED | 93 | Already in Saarthi. Leave alone; only device checks are owed. |
| NOT IMPLEMENTED | 18 | Build now (Tier A). |
| DEFERRED / BLOCKED | 16 | Build now, behind a setting (Tier B). |
| EXCLUDED | 17 | The owner now wants these too. Build in a separate `maga` build flavor, OFF by default (Tier C). |

Already done and reused as the base: medicine engine and reminder card, "taken" by voice, scam shield, red-flag card, QR pairing, family events and SSE alerts, daily letters, nudges, several family members, parent switcher, `family-web/` (home, today, medicines, alerts, lessons, ask, letters, settings, pair), on-phone memory store with FTS and versions, son/daughter voice, barge-in, answer window, clause-streamed TTS.

### 1.2 Three tiers

- **Tier A, normal Saarthi.** Fits Saarthi's rules as they are (guide-only, consent OFF by default, no transcripts to the family). Ships in the release build.
- **Tier B, opt-in.** Needs a new consent key or setting, OFF by default. Ships in the release build.
- **Tier C, "Maga mode".** Breaks a current Saarthi rule: the app acts for her, reads SMS, sends memory or transcripts to the server, or gives health answers. Lives only in a new Android product flavor `maga` and a backend flag `SAARTHI_MAGA_MODE=1`. The release flavor never compiles it in. `scripts/check_guide_only.sh` keeps guarding the release source set and skips only `src/maga/`.

Why a flavor and not a switch: `RECEIVE_SMS`, and `performAction` / `dispatchGesture` used for automation, get a Play Store app rejected. Leaving them out of the release APK keeps Saarthi publishable while the demo APK has everything.

### 1.3 The memory decision

Maga keeps memory on the server (`server/context/engine.py`, one SQLite file per person: FTS5 BM25, aliases, multilingual-e5 ONNX vectors, personalised PageRank, rank fusion). Saarthi keeps memory on the phone (`MemoryStore.kt`).

Plan: port Maga's engine **verbatim** into the backend as `backend/app/companion/context_engine/`. It is fed in two ways:
1. **Tier B, `memory_family_share` consent (OFF by default):** the phone syncs facts she saved (people, medicines, places, routines) to the server engine. The website Memory, Remembers and X-ray pages read from it. The phone store stays the source of truth: forget on the phone deletes on the server, and revoke wipes the server file.
2. **Tier C, Maga mode:** turns and episodes also go to the engine (Maga's `extract.py` LLM extraction), like Maga does.

Without the consent, the Memory page shows only what the family entered (C15), with an empty-state line explaining why.

### 1.4 Code-copy rules

- Copy Maga files, then adapt names: `tenant/user` → `family_id/install_id`, `maga` → `saarthi`, OpenAI/ElevenLabs/Sarvam calls → Saarthi's existing clients (`backend/app/llm/factory.py`, `backend/app/integrations/voice/`).
- Every copied file starts with: `Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.` Add `THIRD_PARTY_NOTICES.md` at the repo root with the full MIT text.
- No Maga branding, logo, banner, fonts or media. Product name stays Saarthi.
- Website copy: reuse Maga's sentences with "Maga" replaced by "Saarthi". Every visible string goes into `family-web/lib/words.ts` with EN/TA/HI; new TA/HI lines are marked NEEDS NATIVE REVIEW.
- Website look: Saarthi palette and components only (`family-web/app/globals.css` `@theme`, `components/bits.tsx`, `shell.tsx`). Do not bring shadcn, `@base-ui/react` or Maga's `globals.css`. Rebuild Maga's `components/ui/*` look with Tailwind on Saarthi tokens.

### 1.5 Phases

Each phase lists Maga source → Saarthi target, then what "done" means. Order follows dependencies.

#### Phase M0: foundation (small)
- `THIRD_PARTY_NOTICES.md`; `maga` product flavor in `mobile/android/app/build.gradle(.kts)` with a `src/maga/` source set and `BuildConfig.MAGA_MODE`; `SAARTHI_MAGA_MODE` in `backend/app/core/config.py` (default false); `check_guide_only.sh` skips `src/maga/` only.
- Tracker: add a "Tier" column and a change-log row.
- Done: both flavors build; `check_guide_only.sh` passes; the release APK has no `RECEIVE_SMS` (assert with `aapt dump permissions` in a script).

#### Phase M1: context engine on the backend (Tier B)
- Source: `maga/server/context/engine.py`, `extract.py`, `embed.py`, `server/context/tests/`.
- Target: `backend/app/companion/context_engine/{engine,extract,embed}.py`, data dir `backend/data/context/<family_id>/<install_id>.db`. Split `engine.py` (1970 lines) into modules under 800 lines: `store.py`, `retrieve.py`, `graph.py`, `doses.py`, `traces.py`.
- Embedder: try the e5 ONNX model; if absent, fall back to the existing hash embedder and log it once.
- New routes (caregiver token + household check on each): `GET /v1/family/{id}/memory`, `DELETE /v1/family/{id}/memory/{fid}`, `GET /v1/family/{id}/memory/graph`, `GET /v1/family/{id}/context-traces`. Phone route: `POST /v1/family/phone/memory/sync` (device JWT; 403 unless `memory_family_share` is on).
- Phone: `MemoryBridge.kt` pushes saved facts on change through the `EventOutbox` pattern; forget and revoke push deletes. Consent key added to `ConsentStore.kt` (OFF) and Settings.
- Tests: port Maga's engine tests; add auth tests (wrong household 403, consent off 403), forget-propagates, revoke-wipes.
- Done: pytest green; a fact saved on the phone appears in `GET /memory` and disappears after forget.

#### Phase M2: website, Maga pages in Saarthi style (Tier A/B)

| Maga source | Saarthi target | Data |
|---|---|---|
| `app/memory/page.tsx`, `graph.tsx`, `kinds.ts` | `/memory` | M1 graph + facts; add `react-force-graph-2d` (dynamic import, no SSR) |
| `app/remembers/page.tsx` | `/remembers` | M1 facts grouped by kind, delete button |
| `app/xray.tsx` | `/memory/xray` | M1 context traces ("what Saarthi looked at") |
| `app/history/page.tsx` | `/history` | existing family events, paged |
| `app/conversations/page.tsx` | `/conversations` | Tier C only; hidden unless the backend reports maga mode |
| `app/experts/*` (catalog, detail, maker) | `/lessons/packs`, `/lessons/packs/[name]`, `/lessons/packs/new` | M4 lesson packs |
| `app/setup/page.tsx` | extend `/pair` with onboarding ticks | M3 onboarding events |
| `app/day.tsx`, `ui.tsx` | diff against `components/parent-day.tsx`, `day-path.tsx`; port missing slot logic from `lib/maga.tsx` (`slots`, `dueOf`, `dayStatus`) | existing `/day` |
| `app/tasks.tsx`, `components/chat/task.tsx` | `/lessons` task list with progress, approve, cancel | existing tasks API + M6 |
| `components/chat-dock.tsx` | `components/chat-dock.tsx` on every page: one box, rules decide ask vs lesson (E16) | existing `/ask`, `/tasks` |
| `components/trip.tsx` | `components/trip.tsx`, Tier C only | M6 ride task |
| `components/demo-flow.tsx` | `components/demo-flow.tsx` behind `?demo=1` | seed household (F10) |
| `app/settings/page.tsx` | extend `/settings`: disconnect (E14), pronoun, alert prefs | existing routes |

- Add each page to `NAV` in `components/shell.tsx` and to the proxy allowlist in `lib/proxy.ts` and its test.
- Tests: vitest for each new `lib/` helper (port `doses.check.ts`, `tidy.check.ts` to vitest); `tsc`, `eslint`, `next build` clean.
- Done: every page renders against the demo household at 1280 px and 390 px with no console errors.

#### Phase M3: phone gaps that fit Saarthi (Tier A)

| ID | What | Maga source | Saarthi target |
|---|---|---|---|
| B22, E19 | Phone sends `skill_learned` and onboarding-step events; website shows ticks | `server/api/app.py` onboarding routes, `Onboarding.kt` | `CompanionEvent.kt`, `events.py`, `/pair` |
| A40 | Saarthi spotlight on the next Android Settings step during onboarding | `Onboarding.kt` arrow | `onboarding_screen.dart` + `OverlayManager` |
| E04, B23 | Family adds or edits a medicine reminder; reaches the phone on next poll when `medicine_from_family` is on | `app.py` profile routes, `web/app/medicines/page.tsx` | `family/router.py`, `/poke/poll`, `ReminderSource.FAMILY`, `/medicines` form |
| C09, C10 | Typed memory kinds (routine, preference, place) and saved places | `engine.py` kinds | `MemoryModel.kt`, `MemoryStore.kt` |
| C17 | "That lesson again" resolves to the last verified task | `engine._past_actions` | `ControlGrammar.kt`, `TaskOutcomeLog.kt` |
| C13 | On-phone "what I remembered" view | `xray.tsx` | new Flutter screen in `mobile/lib/companion/memory/` |
| C18 | Memory resolver benchmark EN/TA/HI | `bench/context/` | `eval/memory/` |
| A25, A26, A28 | Guided lessons: photo search by person, Maps directions, Uber ride (she taps Book) | `Tools.kt`, `experts/cards/ride.yaml` | recipe JSON in `backend/app/recipes/seed/` |
| A27 | "What is this?" camera read, behind `camera_reading` | `Tools.kt` camera, `brain.py` vision | `LocalVisualPipeline.kt` + consent |
| F05 | Terminal persona harness against the stub backend | `server/brain/personas/maga.toml`, `tools/` | `scripts/persona_chat.py` |
| D10 | Blind human eval set for scam and red flag | `server/brain/guard_eval.py` | `eval/scam/blind/` |

#### Phase M4: experts as lesson packs (Tier A) plus Q&A experts (Tier C)
- Source: `server/experts/{runtime,build,create,evaluate,cases,actions}.py`, `cards/*.yaml`.
- Target: `backend/app/companion/experts/`, same YAML card schema. `youtube.yaml` and `ride.yaml` become lesson packs (skills, never-rules, eval cases). Routes: `GET /v1/experts`, `GET /v1/experts/{name}`, `POST /v1/experts/draft` (Expert Maker: draft only, a human publishes), `GET /v1/experts/{name}/uses` (counts only).
- Per-parent on/off (D02) stored per household.
- Tier C: `health.yaml`, `groceries.yaml`, `finance.yaml` load only in maga mode. Keep Maga's health never-rules: never skip or double a dose; red flags raise an alert.
- Tests: port `server/experts/tests`; run Maga's `cases.py` against the ported runtime with the stub LLM.

#### Phase M5: Tier B opt-ins

| ID | What | Setting (default OFF) |
|---|---|---|
| A04 | "Hey Saarthi" wake word using Maga's on-device KWS assets (`android/app/src/main/assets/kws`) | `wake_word`; battery note in Settings |
| A24, A44 | Media pause/next by voice; media state from the foreground app | `media_keys` |
| A36 | Proactive routine offers (lesson or music), never an action | `proactive_offers` |
| B11, B27 | Episodes to phone memory; prefetch on partial transcript | `memory_save` (exists) |
| C06, C07, C08 | Dense, graph and fused retrieval on the phone, or via M1 when shared | `memory_save` |
| B28 | Family photo store for photo lessons | `family_photos`; `GET /v1/family/{id}/photos` |
| E17 | Telegram alerts | caregiver opt-in with their own bot token, encrypted at rest |
| E13 | Lesson-pack catalog toggles on the website | — |

#### Phase M6: Tier C, Maga mode (flavor `maga` only)

| ID | What | Maga source | Target |
|---|---|---|---|
| A12, A13, A21 | Auto mode: Saarthi taps and types after her spoken yes; "you do it" | `MagaA11yService.kt` (`performAction`, `dispatchGesture`), `Tools.kt` | `src/maga/kotlin/ai/saarthi/maga/AutoActor.kt`; a confirm card before every action; never on screens `SensitiveScreenDetector` flags |
| A15, D08 | SMS intake for scam check; bank SMS summary | `Services.kt` `SmsReceiver` | `src/maga/.../SmsIntake.kt`; `RECEIVE_SMS` in the maga manifest only |
| A43 | Snooze other apps' notifications | `Services.kt` `GuardianListener` | maga-flavor `NotificationListenerService` |
| A39, E07 | Live screen JPEG to the family | `app.py` `/v1/tasks/{tid}/screen` | Redactor first; visible only during an approved task |
| A41 | Family screen on her phone | `Family.kt` | per-install random PIN, not Maga's fixed PIN |
| B24, E08 | Ride lifecycle with OTP card | `server/api/tasks.py`, `components/trip.tsx` | `backend/app/companion/maga/rides.py` |
| C03, C14, E09, E10, E21 | Server extraction, memory graph from turns, conversation history, X-ray of turns | `extract.py`, `session.py` | M1 engine in maga mode |
| D03 | Health expert with citations | `cards/health.yaml` | M4 maga cards |

Tier C needs a written owner sign-off line in `docs/decisions.md` before the phase starts.

#### Phase M7: verify and record
- Full suites: backend `pytest`, Android unit (both flavors), Flutter tests, `family-web` vitest + `tsc` + `eslint` + `next build`.
- Website browser pass against the demo household.
- Device runs only when the owner says go (Samsung SM-S721B counts as an evidence device).
- Tracker: every ID gets a Tier and a status; change log updated.

### 1.6 Risks

- The e5 ONNX model is large. Keep it out of git; download at build or use the hash fallback.
- Server memory is a privacy change. The consent wording must say plainly that the family will see what Saarthi remembers.
- Auto mode on payment or OTP screens stays blocked by `SensitiveScreenDetector`, even in maga mode.
- Golden tests fail on Windows fonts (about 0.03% pixel diff); not a regression from this work.
- Known baseline failures: backend `test_b8a`, `test_b8b`, alembic sqlite migration, one invariant test that passes alone.

---

## Part 2: The coding prompt

Paste everything inside the fence into a new Claude Code session opened at `D:\Hachaton_projects\ScalerXwispr_Harrington\nihil_rerpo\Saarthi-r3`.

````text
You are porting every remaining feature of the Maga app into Saarthi as extra features.

Repos
- Target (edit): D:\Hachaton_projects\ScalerXwispr_Harrington\nihil_rerpo\Saarthi-r3, branch companion-layer. Do not switch branches. Do not push.
- Reference (read only): D:\Hachaton_projects\ScalerXwispr_Harrington\nihil_rerpo\inspiration\maga (MIT, (c) 2026 Siddartha Aralakuppe Yogesha).

Read first, in this order
1. Saarthi-r3/Claude outputs/MAGA_FULL_PORT_PLAN_AND_PROMPT.md, Part 1. This is the plan. Follow phases M0 to M7 in order.
2. Saarthi-r3/docs/companion/MAGA_MIGRATION_TRACKER.md. Every Maga feature ID and its status. Rows marked COMPLETE or DONE-UNVERIFIED are already built: do not rebuild them.
3. Saarthi-r3/docs/companion/MAGA_PARITY_PLAN.md. What the last round built and how it was logged.
4. Saarthi-r3/family-web/ (components/shell.tsx, components/bits.tsx, app/globals.css, lib/words.ts, lib/proxy.ts). The website's look and structure.
5. Maga: README.md, docs/architecture.md, docs/contracts.md, server/context/engine.py, server/experts/, web/app/, web/components/, android/app/src/main/java/ai/maga/app/.

What the owner wants
- Same features as Maga, taken from Maga's code directly where it fits.
- Website: Maga's pages and Maga's copy, with "Maga" replaced by "Saarthi", in Saarthi's own design (palette, fonts, components already in family-web). Do not import shadcn, @base-ui/react or Maga's CSS.
- Memory: port Maga's context engine to the backend, and show memory on the website (Memory graph, Remembers, X-ray).

Tiers (from the plan)
- Tier A: fits Saarthi's rules; release build.
- Tier B: new consent key or setting, OFF by default; release build.
- Tier C (Maga mode): acting for her, SMS, transcripts or turn memory to the server, health answers. Only in the Android product flavor "maga" (src/maga/) and with backend SAARTHI_MAGA_MODE=1. The release flavor must not contain RECEIVE_SMS, performAction, dispatchGesture or performGlobalAction. Before starting Phase M6, check docs/decisions.md for the owner's sign-off line; if it is missing, stop and ask.

Copying rules
- Copy the Maga file, then adapt: tenant/user -> family_id/install_id, "maga" -> "saarthi", OpenAI/ElevenLabs/Sarvam -> Saarthi's clients (backend/app/llm/factory.py, backend/app/integrations/voice/).
- First line of every copied or adapted file, in that language's comment syntax: "Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha."
- Add THIRD_PARTY_NOTICES.md at the repo root with Maga's full MIT licence.
- No Maga logo, banner, fonts, media, or the name "Maga" in anything a user sees.
- Every visible website string goes in family-web/lib/words.ts in EN, TA and HI. Mark new TA/HI lines NEEDS NATIVE REVIEW.
- Split any ported file over 800 lines into modules (engine.py is 1970 lines).

Rules that stay in force
- Every new backend route checks auth: caregiver token and household for /v1/family/{id}/*, device JWT for /v1/family/phone/*. Write a 403 test for the wrong household.
- Consent keys default OFF. A route that serves shared data returns 403 when the consent is off.
- Forget on the phone deletes on the server. Revoke wipes the server's per-person memory file.
- Redactor runs before any screen text leaves the phone, also in maga mode. SensitiveScreenDetector blocks auto actions on payment, PIN and OTP screens, also in maga mode.
- Validate input at every route with pydantic. Functions under 50 lines.
- No secrets in code. Do not commit the e5 ONNX model; fall back to the hash embedder when it is absent.

How to work each step
1. Mark the step in progress in the tracker.
2. Write tests first (pytest, Kotlin JUnit, flutter_test, or vitest). Port Maga's own tests where they exist (server/context/tests, server/experts/tests, server/api/tests, web/lib/*.check.ts).
3. Implement.
4. Run the step's tests, then that part's suite: backend `pytest`; Android `./gradlew testDebugUnitTest` (and the maga flavor); `flutter test test/companion`; family-web `npm test && npx tsc --noEmit && npx eslint . && npx next build`.
5. Review the diff (code-reviewer agent; security-reviewer for routes, auth, memory sync, SMS and auto actions). Fix CRITICAL and HIGH findings.
6. Update the tracker row (Tier, status, files, tests, commit) and the change log.
7. Commit only the step's paths. Conventional message, e.g. "feat(memory): context engine on the backend (M1, C05-C08)". End with: Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
8. Go to the next step without waiting for approval, unless a rule above says stop.

Status words: COMPLETE needs a recorded device run. Code plus passing tests is DONE-UNVERIFIED. Do not run anything on the phone unless the owner says so in chat.

Known baseline failures, not caused by you: backend test_b8a, test_b8b, the alembic sqlite migration test, and one agent invariant test that passes alone. Flutter golden tests fail by about 0.03% on Windows fonts. Report them; do not update the goldens.

Phase checklist (details in Part 1 of the plan)
- M0 foundation: notices file, Android "maga" flavor, SAARTHI_MAGA_MODE, guide-only gate skips src/maga only, release-APK permission check.
- M1 context engine: port server/context/{engine,extract,embed}.py to backend/app/companion/context_engine/; routes memory, memory/{fid} DELETE, memory/graph, context-traces, phone/memory/sync; consent memory_family_share; phone sync through the outbox.
- M2 website: /memory (react-force-graph-2d, dynamic import), /remembers, /memory/xray, /history, /lessons/packs (+ detail, + new), chat dock on every page, onboarding ticks on /pair, settings disconnect, demo flow behind ?demo=1; /conversations and the trip card only in maga mode. Add each to NAV and the proxy allowlist with tests. Check every page in the browser at 1280 px and 390 px.
- M3 phone gaps: B22/E19, A40, E04/B23, C09/C10, C17, C13, C18, A25/A26/A28 lessons, A27, F05, D10.
- M4 experts as lesson packs: port server/experts with the YAML card schema; youtube and ride as packs; Expert Maker drafts only; per-parent toggles; health, groceries, finance cards only in maga mode.
- M5 Tier B opt-ins: A04 wake word (Maga's kws assets), A24/A44 media, A36 proactive offers, B11/B27, C06-C08, B28 photos, E17 Telegram, E13.
- M6 Tier C (after the owner's sign-off): auto actions with a confirm card, SMS intake, notification snooze, live screen view during an approved task, family screen with a per-install PIN, rides with an OTP card, server extraction and conversation history.
- M7: full suites, browser pass, tracker totals, and a short report in Claude outputs/ listing each ID, its tier, its status, and what still needs a device run.

When you finish or must stop, report: steps done with commits, test results with numbers, anything skipped and why, and what needs the owner.
````
