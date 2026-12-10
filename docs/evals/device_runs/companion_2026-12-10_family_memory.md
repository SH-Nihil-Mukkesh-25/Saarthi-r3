# Device run: Family Link + Memory M1, 2026-12-10

- Phone: Samsung SM-S721B (accepted evidence device). App `ai.saarthi` debug APK built 15:09 IST, which contains commits up to `7093e6c`.
- Backend: Docker `saarthi-r3-backend-1` on :8000 (Postgres), phone reached via `adb reverse tcp:8000`.
- Family side: the dashboard opened in a desktop browser on the same PC (a stand-in for the family member's phone). The QR encodes `http://localhost:8000/family/pair?code=…`, which a real second phone cannot open.
- Times are UTC from server logs unless marked. Screenshots: [companion_2026-12-10/family_memory/](companion_2026-12-10/family_memory/). The number used is the dummy `+91 98765 43210`; no call was placed.

## What was run

| # | Check | Result | Evidence |
|---|---|---|---|
| 1 | Settings → Connect family shows QR + spaced code | PASS. "636 463", "Works once. Expires in 24 hours." | 01 |
| 2 | Claim by QR URL, profile (Ravi, son, English) | PASS. create 09:44:27.65, claim 09:45:08.07, profile 09:45:23.89 | server log |
| 3 | Phone says "<name> is now connected" once | PASS (audio not heard; inferred). Next poll after profile, then `POST /v1/voice/tts/stream` 09:45:26.10, 2.2 s after profile | server log |
| 4 | Phone alert reaches dashboard (shared scam text, WARN) | PASS. Share 09:48:20.46 → event stored 09:48:20.79 → shown on dashboard 09:48:20.80 (0.33 s) | 04, MutationObserver |
| 5 | Same, first share | BUG. One share posted 3 `scam_flagged` events: `ShareCheckActivity` was recreated on screen rotation (rotation 0→3→0 in logcat) and re-ran the check each time | 03, server log |
| 6 | Family sends a lesson; phone asks first | PASS. Sent 09:49:21.76, delivered on poll 09:49:24.90, invite "Ravi wants to show you: Turn on flashlight. Shall we start?" | 05 |
| 7 | Senior taps Yes → server "accepted" | PASS. Tap 09:49:40.70 → answer 09:49:41.09 (0.39 s); dashboard "Learning now" | 06 |
| 8 | Lesson "done" after VERIFIED | NOT MEASURED. The flashlight guide opened the Camera app and pointed at the camera Flash button (step 2/5); stopped | 06b |
| 9 | Polling during a lesson | BUG. No poll from 09:49:24 until the lesson chat was closed at 09:51:48. `FamilyPoller.tick` awaits `onTaskOffer`, which awaits the chat screen | server log |
| 10 | Number relay with `memory_save` OFF | PASS. Sent 09:50:46, delivered on the first poll after the chat closed (09:51:54); server column NULL after delivery; memory DB stayed empty; no "number saved" line | DB checks |
| 11 | "call my son" with memory OFF | No dialer (correct). Sent on to the server, which put it into the old lesson session (`sess_150bf…`, event_seq 2) and replied with a camera guide | 07b |
| 12 | Memory DB schema on device | PASS. FTS5 not available on this Samsung; FTS4 fallback used | DB pull |
| — | `memory_save` ON | No Settings switch or voice flow exists. Set by hand with `run-as` (debug build) for the rest of the run, then removed again | — |
| 13 | App restart keeps the family link | FAIL. After force-stop the app registered a new install (`POST /v1/devices/register` ×2 at 09:54:56); the household stays bound to the old install, so the next family event got `403` and the queued number was never delivered | server log |
| 14 | Re-pair under the new install, memory ON | PASS. Connected → memory saved Ravi (relation son, aliases son / my son / magan / paiyan / beta …) | DB pull |
| 15 | Number relay with memory ON | PASS. Sent 09:58:14.40, delivered 09:58:23.21 (8.8 s), server column NULL, memory has the number, "number saved" line spoken | DB pull |
| 16 | "call my son" after the number arrived | FAIL. The number update rebuilt the aliases with no relation, so only "Ravi" was left; the request went to the server ("What exactly would you like me to help with?") | 09 |
| 17 | "call Ravi" | PASS. Samsung dialer opened pre-filled (`ACTION_DIAL`), no call placed, nothing sent to the server, dialing line spoken | 10, 11 |
| 18 | "ravikku call pannu" (romanized Tamil) | PASS. Dialer opened pre-filled | logcat |
| 19 | "forget that" | PASS. "Shall I forget Ravi?" → Yes → "Okay, I have forgotten it."; entities and aliases 0; log keeps ids and ops only | 12, 13 |
| 20 | "stop sharing with my family" | PASS. Confirm dialog → Yes 10:03:17.83 → revoke 10:03:18.33 (0.5 s); server row cleared (token, name, relation, number), events 0, tasks 0; phone family prefs empty; `share_with_family` OFF | 14, 15 |
| 21 | Dashboard after revoke | PARTIAL. While the SSE stream is open the page sends no requests and keeps showing "Connected as Ravi"; on reload it shows "access has ended" | — |

## Not run

- Native-script Tamil/Hindi utterances (adb cannot type them), WhatsApp-call rewrite, two-person ambiguity, memory_save OFF wipe (no UI to turn it off), high-alert sticky banner and sound on the dashboard (no high event from the phone in this run), L9 ask, voice input.

## Leftovers on the test backend

- Household `fam_51cdc7c88b6f` (first pairing) is orphaned by the re-registration bug. It still has a caregiver token and the dummy number in `pending_contact_number`.

## Labels after this run

| Task | Label |
|---|---|
| L2 QR on phone | COMPLETE |
| L3 claim, profile, connected line | COMPLETE within one app run; BROKEN across app restarts (re-registration) |
| L4 timeline / brief | COMPLETE for the timeline (connected + scam entries); brief text not checked |
| L5 live alerts | COMPLETE for SSE delivery (0.33 s); sticky high banner NOT MEASURED on device |
| L6 stop sharing | COMPLETE on the phone and server; dashboard only notices on reload |
| L7/L8 family lessons | Invite + accept COMPLETE; "done" NOT MEASURED; poller blocked while the lesson chat is open (BROKEN) |
| L9 ask | DONE-UNVERIFIED |
| M1.1/M1.2 store, aliases | COMPLETE (FTS4 fallback on device) |
| M1.3 number relay | COMPLETE |
| M1.4 call resolution | "call <name>" COMPLETE; relation words BROKEN after the number update; no way to turn memory on (BLOCKED-OWNER: needs a consent switch) |
| M1.5 forget that | COMPLETE; revoke wipe NOT MEASURED (no UI) |
