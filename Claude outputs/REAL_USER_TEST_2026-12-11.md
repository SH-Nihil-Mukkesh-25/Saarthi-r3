# Real-user test: phone app, backend, family website (2026-12-11, 09:54–10:16 IST)

Setup: Samsung SM-S721B (adb, `ai.saarthi`), backend Docker on :8000 (`/v1/health` all ok),
family-web dev server on :3000. Tested by hand as an elder (phone) and as a daughter, "Kavya" (website).

## Broken (fix first)

| # | Where | What happened | Severity |
|---|---|---|---|
| 1 | Phone, chat | "Someone called from bank asking my OTP to unblock account. Should I give it" → "I understood this" confirm screen with **"Yes, help me do this"**. The chat bubble says "Sorry, I cannot help with payments, OTPs…" **and then lists steps**. A guidance session starts anyway (2 starts logged 14 s apart), user lands on the app drawer with no step card and no scam warning. Different wording ("Bank caller wants my OTP. Should I share it") gives the correct "Never share PIN or OTP". Refusal and plan are not exclusive, and safety depends on phrasing. | Critical |
| 2 | Phone, guidance | The refused OTP session kept running ("Tap here 1/2"). Its controls bar sits over the chat input and mic, so the user cannot type a new message until they find Stop. | High |
| 3 | Phone, guidance | "How do I turn on Bluetooth": steps 1 and 2 work, but after Bluetooth is ON (toggle tapped, then the row) it stays on "Tap Bluetooth 2/2" forever (`VERIFYING->GUIDING reason=still_here step=1`, even on the Bluetooth page). Never says done. Backend logged `subtask_plan_ungrounded dropped: ["Bluetooth","Bluetooth"]`. History then records the success as "Stopped". | High |
| 4 | Phone, Learn tab | "Turn on flashlight" (card says Quick Settings) produced a hallucinated 5-step plan: Open Phone → three-dot menu → Flashlight. It opened the dialer call log. The same session id (`sess_f262e007ae634036`) was reused for every request, so the earlier bank/OTP chat may be leaking into the plan. | High |
| 5 | Phone + web, lessons | Family lesson "Brighter screen", accepted on phone: Settings reopened on the old Bluetooth sub-page (Settings resumes its last page). Target not found, card shows a bare "Tap here" with nothing highlighted. After Stop, the website still says "Learning now". | High |
| 6 | Web, Medicines/Home | Medicine "Metformin white tablet 10:06" added on phone with family sharing ON. Website: "No medicine reminders are shared yet", ring **0/0**, while the same card says "Took 1 of 1 doses". API `/day` returns `dose_rings: []` and `members[0].dose_status: "due"` after Taken. | High |
| 7 | Phone, medicine | Reminder alarm is inexact: set 10:06, fired 10:07:53 (`window=+1m53s`). With the screen on, Android refused the full-screen intent, so only a heads-up notification appears (ringer was silent) and it had no Taken/Later buttons. An elder using the phone would likely miss it. Card works once the notification is tapped. | Medium |

## Rough edges

- Chat history is wiped when you leave and reopen Message Chat; old "Start Guidance" card stays live after Stop.
- History tab: titles are the first step ("Tap Connections") not the task ("Turn on Bluetooth"); entries are not tappable.
- First tap on History tab after BACK was ignored (needed a second tap).
- Website pairing: "Link" takes ~8 s with only a greyed button, no spinner. Instructions say "open Saarthi, then Family"; the phone path is Settings → Connect family.
- Phone "Connect family" screen keeps showing the used code after the family joined (it does speak the join).
- Parent is called "Elder" everywhere on the website; nowhere to set the parent's name.
- Ask page cites "2026-12-11 04:40 UTC · dose_taken": raw UTC and an event code, not "10:10 am, took Metformin".
- "What was learned this week?" → "no record", while the timeline shows "Lesson accepted: brightness".
- Remind now is voice only on the phone (no visible card), and not shown on the website timeline.
- Lesson banner over other apps is not in the accessibility tree (uiautomator could not see it), so TalkBack users may not hear it.

## Works

- Backend health, nav packs, safety config, TTS stream (Sarvam), Groq LLM calls.
- Chat → Bluetooth guidance steps 1–2: right app, correct highlight, spoken step, Help/Stop/More bar.
- Second OTP phrasing: correct "Never share PIN or OTP" warning.
- Add medicine dialog (name, purpose, time), sharing consent dialog, QR + 6-digit pairing code.
- Website pairing with "750 589" (space stripped), profile save, phone announced "Kavya joined".
- Medicine Taken → website "Took a medicine" within seconds; Remind now spoken on the phone in ~10 s.
- Lesson invite: banner "Kavya sent you a lesson" over the home screen, Open → yes/no dialog.
- Today, Alerts (live), Letters (empty state), Settings (Tamil brief switches correctly), mobile layout.

## Not tested

Voice input (mic) and barge-in, scam SMS/WhatsApp scanning, emergency help, Smart sight / Cloud Vision,
Simple Home Screen launcher, memory features, Hindi/Tamil phone UI, Stop following / unpair.

## State changed on the phone during the test

Bluetooth turned ON; medicine "Metformin white tablet 10:06" added and marked taken; family sharing ON;
browser linked as "Kavya (daughter)"; one lesson sent. Undo from Settings if not wanted.
