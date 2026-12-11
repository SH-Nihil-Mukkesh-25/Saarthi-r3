# Saarthi Design Principles for Users Aged 55+

Version 1.0 · 10 December 2026 · Team Harrington

**Purpose:** one reference for designing, building and testing Saarthi for people aged 55 and above.

**How to read it:** research findings carry a source number, such as [1]. Every other number is a design recommendation to be tested with real users. Sources are in section 14.

---

## 1. The decision

Build **one Saarthi with three comfort levels**. Do not build a separate app for each age.

| Level | Starting age | Name shown to the user | Promise |
|---|---|---|---|
| 1 | 55–69 | Standard view | "Teach me" |
| 2 | 70–79 | Comfortable view | "Guide me" |
| 3 | 80+ | Simple view | "Stay with me" |

1. **Age only suggests the starting level.** A short setup check sets the real one.
2. **A level is a preset of four separate settings:** Seeing, Hearing, Touch and Guidance. A person can be Level 3 for Hearing and Level 1 for everything else.
3. **Level 2 is the default** when age is unknown, and for the 13 December demo.

### Why the bands break at 70 and 80

| | 60–69 | 70–79 | 80+ |
|---|---|---|---|
| Vision impairment, India, men [1] | 28.9% | 38.4% | 47.8% |
| Vision impairment, India, women [1] | 36.5% | 44.7% | 47.4% |
| Dementia, India [2] | 2.9–4.0% | 10.3–13.3% | 16.3–25.4% |
| Some hearing loss, Japan [3] | About 50% of men by the late 60s | About 75% by the late 70s | 50% moderate or worse in the early 80s |

- Dementia rises from 4.0% at ages 65–69 to 10.3% at 70–74 [2]. That is the sharpest change, so 70 is the main break.
- Smartphone access is already falling before 60: 57.9% at 50–59, 44.7% at 60–69 and 42% at 70+ [4]. This is why Saarthi starts at 55.

### Why age alone is not enough

- **Education matters.** Dementia prevalence is 10.3% with no schooling and 1.5% with middle school or more [2].
- **Older is not always worse.** In one touchscreen study, people over 80 sometimes did better than those aged 75–79 [5].

---

## 2. Who we design for

These are planning sketches, not research participants.

| | Level 1 | Level 2 | Level 3 |
|---|---|---|---|
| Example | Retired teacher, 62 | Homemaker, 74 | Grandfather, 83 |
| Phone use | WhatsApp, YouTube, some payments | Answers calls, opens photos | Answers calls only |
| Main fear | Looking foolish, being cheated | Breaking something | Being alone with a problem |
| Wants | To do it without asking | To get it right | To reach family |
| Success | Finishes a task without Saarthi | Finishes with Saarthi, unaided by family | Reaches a person or finishes one step calmly |

---

## 3. Ten core principles

These apply at **every** level.

### P1. Say it, show it, point to it
Every step is spoken, written and highlighted together. Someone who misses one can use another.
- **Do:** speak "Tap the green button", show the same words, and highlight the button.
- **Don't:** use sound alone or colour alone for anything important.

### P2. One step, one action
Show only the current step. Never combine two actions.
- **Do:** "Tap Chats."
- **Don't:** "Open Chats, find your son, then press the phone icon."

### P3. Familiar words before slow speech
Older listeners understood synthetic speech well when prompts used familiar words and clear context [6]. Slowing speech generally made word recognition worse [7].
- Keep speech at **0.85x** by default at all levels. Let the user change it.
- Put a short pause between sentences instead of stretching words.
- **Do:** "Tap the three dots at the top."
- **Don't:** "Access the overflow menu."

### P4. Big, but not too big
Reading slows sharply when print is too small and also slows when it is very large [8].
- Never go below **18sp** anywhere, including warnings and status text.
- Never cut instructions with "…". Shorten the words instead.

### P5. Tap only inside Saarthi
A study of 40 people aged 65–95 recommended tap targets above 14 mm, which is about 88dp, and larger still for swipes [9].
- No swipe, drag, long-press, double-tap or pinch in Saarthi's own screens.
- When another app needs scrolling, show it as its own step with an arrow.

### P6. Wait for the person
Slow speech contributes to recognition errors in older users' voice assistant use [10].
- Let people pause mid-sentence without being cut off.
- Show an **"I'm done"** button so fast speakers need not wait.
- No countdown timers and no messages that vanish before they are read.

### P7. Mistakes are Saarthi's job
HelpAge India reports that 44% feel embarrassed to ask repeatedly, and 24% fear making mistakes or spoiling the device [11].
- Never say "wrong", "error", "invalid" or "failed".
- Every problem message gives the next action.
- Asking for a repeat is always free. Never comment on how often they ask.

### P8. The person stays in control
- Saarthi never taps for the user.
- **Stop** is always visible and works at once.
- Family can help with setup only with consent, and the senior can undo it.

### P9. Safety is never a setting to find
Only 8% of people aged 60+ can report cyber fraud, compared with 24.2% of younger adults [4].
- Scam Shield works the same at all levels.
- Saarthi stays off banking and payment screens, and never asks for an OTP, PIN or password.

### P10. Respect, not "elderly mode"
Assistive products can carry stigma [12].
- Never show the words "elderly", "senior mode" or "old age" in the app.
- Do not use baby talk or childish rewards.
- Never tell the user they have a vision, hearing or memory problem. Offer the help instead.

---

## 4. Design values by level

### 4.1 Seeing

| Setting | Level 1 | Level 2 | Level 3 |
|---|---|---|---|
| Body text | 18sp | 22sp | 26sp |
| Instruction text | 22sp | 26sp | 30sp |
| Screen title | 28sp | 30sp | 32sp |
| Minimum text anywhere | 18sp | 20sp | 22sp |
| Highlight ring | 4dp | 5dp | 6dp |
| Icons | 24dp | 32dp | 40dp |
| Icon labels | Always | Always | Always |

- **Contrast:** instruction text at least 7:1. Other text at least 4.5:1. Control borders and icons at least 3:1.
- Use `ink` for instructions. Keep `inkMuted` for secondary text.
- **Do not enlarge twice.** Choose whichever is larger: the level size, or the base size after Android's own font scaling. Multiplying both makes the card cover the app.

### 4.2 Touch

| Setting | Level 1 | Level 2 | Level 3 |
|---|---|---|---|
| Main button height | 56dp | 72dp | 88dp |
| Smallest target | 48dp | 56dp | 72dp |
| Gap between buttons | 8dp | 12dp | 16dp |
| Ignore repeat taps within | 300 ms | 500 ms | 700 ms |

- The gaps are a safety choice. In the same target-size study, spacing had no significant effect [9].
- Stop is never subject to the repeat-tap delay.
- **Other apps' buttons cannot be resized.** Saarthi can only highlight them. When targets are very small, offer to guide the user to Android's display size setting.

### 4.3 Hearing and speaking

| Setting | Level 1 | Level 2 | Level 3 |
|---|---|---|---|
| Default speech rate | 0.85x | 0.85x | 0.85x |
| Pause between sentences | 300 ms | 500 ms | 700 ms |
| Wait after user stops speaking | 1.5 s | 2 s | 2.8 s |
| Wait if user says nothing | 8 s | 10 s | 12 s |
| Longest recording | 20 s | 25 s | 30 s |
| Spoken words per step | Up to 12 | Up to 8 | Up to 6 |

- Word limits are for English. Tamil and Hindi need limits set by native reviewers.
- If volume is very low, show "Your phone is quiet. Turn up the sound?" Do not raise it without asking.
- **Show what Saarthi heard.** At Level 3, confirm before starting: "You want to call Karthik. Is that right?"
- After two failed attempts to understand, stop asking and show big choices.

### 4.4 Thinking and memory

| Setting | Level 1 | Level 2 | Level 3 |
|---|---|---|---|
| Choices per screen | Up to 4 | 2–3 | 1–2 |
| Longest task before a check-in | 8 steps | 5 steps | 3 steps |
| Recap after a task | Optional | Short recap | "Done", nothing to remember |
| Teaching style | Hints fade as they learn | Same help every time | Same help and same place every time |
| Confirm before starting | Only when unsure | Only when unsure | Always |
| Idle help | 15 s, once | 20 s, once | 25 s, then offer to call family |

- Count system choices such as Stop separately.
- **Keep positions fixed.** Stop and Repeat never move between steps.
- At Level 3, do not add new features to Home without asking.

---

## 5. Setup flow

Maximum **five screens** before the first useful action, excluding Android's own permission pages.

| # | Screen | What Saarthi says | Sets |
|---|---|---|---|
| 1 | Language | "Which language do you like?" | Language |
| 2 | Hear | "Can you hear me well?" Yes / Louder / Slower | Hearing |
| 3 | See | "Tap the size you like." Three samples | Seeing, Touch |
| 4 | Use | "Do you use WhatsApp by yourself?" Yes / Sometimes / No | Guidance |
| 5 | Try | "Tap the glowing button." | Confirms Touch |

**Scoring**

| Answer | Level |
|---|---|
| Hears well / Louder or Slower | Hearing 1 / Hearing 2 |
| Small / Medium / Large sample | Seeing and Touch 1 / 2 / 3 |
| Yes / Sometimes / No | Guidance 1 / 2 / 3 |
| Misses the practice button twice | Raise Touch by 1 |

- Letting people choose is supported by a small study: people aged 60+ picked their own best target size better than younger adults [13].
- Age is **optional**. If given, it only fills in answers the user skips.
- If a family member sets up the phone, the senior still answers screens 2–5.
- Ask for each permission when it is first needed, with a one-line reason.
- Anyone can skip. Skipping gives Level 2.

### Changing level later

| Signal | Saarthi offers |
|---|---|
| Asks for Repeat 3 times in one task | "Shall I use shorter steps?" |
| Misses the target 3 times in one task | "Shall I make things bigger?" |
| Cut off while speaking twice | "Shall I wait longer for you?" |
| Finishes the same task 3 times without help | "Would you like fewer hints?" |

- Never switch silently. Offer at most **once a day**, and only after a task ends.
- If refused twice, stop offering that change.

---

## 6. Screen rules

### 6.1 Home

| | Level 1 | Level 2 | Level 3 |
|---|---|---|---|
| Main control | Large Talk button | Larger Talk button | Talk fills the top half |
| Below it | 4 tasks, Lessons, History | 4 favourites | Call family, Medicines |
| Navigation bar | 4 tabs | 2 tabs: Home, Help | None; Settings behind "Help" |

The Level 3 Home is an exception to the choice limit: Talk plus two large buttons.

### 6.2 Listening
- Three clear states: **Listening**, **Thinking**, **Speaking**. Each has a word, icon and sound.
- Show the user's words as they speak.
- Thinking longer than 2 seconds: say "One moment." Longer than 8 seconds: offer "Try again" or "Stop".

### 6.3 Step card over another app

| Rule | Value |
|---|---|
| Largest card height | 35% of screen; 40% at Level 3 |
| Must never cover | The highlighted target, or the keyboard |
| Always visible | Instruction, Repeat, Stop |
| Under "More" | Pause, Slower, Move, Help |
| Step count | Level 1 and 2 only |
| Background dimming | 45%; never above 60% |

If the text does not fit, shorten the words first, then move the card. Do not shrink below the minimum size.

### 6.4 Wrong screen

| Level | Response |
|---|---|
| 1 | "That opened something else. Tap back and try again." |
| 2 | "No problem. Tap this arrow to go back." Highlight the arrow |
| 3 | "No problem. Let's start again." Guide to Home, then offer "Call family" |

### 6.5 Task complete
- Say what they achieved: "Done. Your text is bigger now."
- A calm tick. No flashing, no loud sound, no scoring.
- Show one next action at most.

---

## 7. Companion features by level

| Feature | Level 1 | Level 2 | Level 3 |
|---|---|---|---|
| **Scam Shield** | Warning, reason, "How to spot this" | Warning, one reason, call family | Warning, one action: "Call family" |
| **Family Link** | Optional, user invites | Suggested at setup | Set up together, with consent |
| **Saarthi Memory** | User reviews and edits | Asks before saving | Asks before saving, reads it back aloud |
| **Life-admin Library** | Full list by topic | Top 6 | By voice, or family sends one |
| **Medicine Reminders** | Reminder; "Taken" or "Later" | Repeats once | Repeats, then tells family if consent was given |
| **Read This to Me** | Reads all, then summary | Summary first | One-line meaning, then "Read all?" |

### Safety rules
- **Scam warnings stay until the user acts.** They must not vanish on a timer.
- Use a word, an icon and colour together. Say "This may be a cheat" and never "You are safe".
- **Medicine:** Saarthi reminds only. It never suggests, changes or explains a dose. A missed reminder must never say "take two".
- **Family alerts** say what happened in general terms. They never share messages, screens or recordings.
- **"Call family" opens the dialler.** The user presses call.
- Saarthi is not a medical or emergency service, and must say so when asked for emergency help.

---

## 8. Words and tone

**Formula:** action + thing + place. "Tap the green circle at the bottom."

| Avoid | Use |
|---|---|
| Invalid input | I didn't catch that. Please say it again. |
| Wrong button | That opened something else. Let's go back. |
| Permission denied | I need your OK to hear you. |
| Session timed out | I'm still here. Shall I repeat? |
| Network error | The internet is not working now. Try again soon? |
| Navigate to Settings | Tap the wheel picture. |
| You made an error | No problem. |

- Use the respectful "you": **நீங்கள்** in Tamil, **आप** in Hindi.
- Keep English words people already use, such as WhatsApp, Wi-Fi and Call. Do not force translations.
- Name a button **exactly** as it appears on screen, then describe it.
- Give position relative to the screen: "top right", not "next to the menu".
- A native speaker checks every Tamil and Hindi line.

---

## 9. Colour, motion and feedback

| Item | Rule |
|---|---|
| Palette | Keep the warm cream, deep brown and amber already in use |
| Amber | Only means "look here". Never use as text on cream |
| Red | Only for Stop and real danger |
| Status | Always colour + icon + word |
| Motion | One gentle highlight pulse. Nothing else moves during a step |
| Reduced motion | Static highlight, no pulse |
| Sound | One soft tone for success; a different one for warning |
| Vibration | Short buzz when a step is done or a warning appears; user can turn off |

---

## 10. Privacy and dignity

1. **Store the setting, not the reason.** Save "text: large", never "poor eyesight".
2. **Never infer or display a health condition** from how someone uses the app.
3. **Level and repeat counts stay on the phone.** Family cannot see them.
4. **Consent is spoken and shown**, in the user's language, one permission at a time.
5. **Turning off is as easy as turning on.** "Stop sharing with family" works by voice.

---

## 11. Build specification

### 11.1 Comfort profile

Four independent settings. Each holds 1, 2 or 3.

```json
{
  "comfort": {
    "seeing": 2,
    "hearing": 2,
    "touch": 2,
    "guidance": 2
  },
  "source": "setup_check"
}
```

`source` is one of `default`, `setup_check`, `user_changed` or `accepted_suggestion`. Age and health reasons are not stored.

### 11.2 Design tokens

```json
{
  "seeing": {
    "bodySp":        [18, 22, 26],
    "instructionSp": [22, 26, 30],
    "titleSp":       [28, 30, 32],
    "minTextSp":     [18, 20, 22],
    "ringDp":        [4, 5, 6],
    "iconDp":        [24, 32, 40]
  },
  "touch": {
    "primaryButtonDp": [56, 72, 88],
    "minTargetDp":     [48, 56, 72],
    "gapDp":           [8, 12, 16],
    "repeatTapMs":     [300, 500, 700]
  },
  "hearing": {
    "speechRate":    [0.85, 0.85, 0.85],
    "sentenceGapMs": [300, 500, 700],
    "endSilenceMs":  [1500, 2000, 2800],
    "noSpeechMs":    [8000, 10000, 12000],
    "maxClipMs":     [20000, 25000, 30000]
  },
  "guidance": {
    "maxWords":      [12, 8, 6],
    "maxChoices":    [4, 3, 2],
    "checkInSteps":  [8, 5, 3],
    "idleOfferMs":   [15000, 20000, 25000],
    "alwaysConfirm": [false, false, true]
  }
}
```

### 11.3 Changes needed in the current code

| Priority | File | Now | Change to |
|---|---|---|---|
| **P0** | `VoiceClipRecorder.kt` | Stops after 1.1 s of silence | 2 s |
| **P0** | `GuidanceControls.kt` | Repeat hidden under More | Repeat always visible |
| **P0** | `StepCardView.kt` | 13–14sp status, notice and "why" text | 18sp minimum |
| **P0** | `StepCardView.kt` | Action labels auto-shrink to 12–16sp | 18sp minimum |
| P1 | `GuidanceControlsView.kt` | 15sp labels | 18sp minimum |
| P1 | `activity_launcher.xml`, `item_launcher_app.xml` | 13–14sp text | 18sp minimum |
| P1 | `StepCardView.kt` | 18sp instruction, cut off after 4 lines | Level 2: 26sp, never cut off |
| P1 | `CalloutText`, backend prompts | 12-word limit | Limit from the Guidance setting |
| P1 | `SaarthiTokens.kt`, `design_tokens.dart` | One size set | Three sets; keep both files matching |
| P1 | `settings_store.dart` | No comfort profile | Add the four settings |
| P2 | `onboarding_screen.dart` | Permission steps only | Add the setup check |
| P2 | `home_screen.dart` | One layout | Three layouts |
| P2 | `GuidanceSessionController.kt` | One idle offer | Level 3 family offer |

P0 = before 13 December. P1 = next version. P2 = after first user tests.

**Watch out for**
- A longer silence wait makes Saarthi feel slower. Ship the "I'm done" button with it.
- Update `docs/DESIGN_SYSTEM.md` and both token tests when values change.
- Larger text makes the step card taller. Recheck that it never covers the target.

---

## 12. Acceptance checklist

A screen is ready only when every line passes.

**Seeing**
- [ ] No text below 18sp
- [ ] No instruction is cut off in English, Tamil or Hindi
- [ ] Still usable at Android's largest font size
- [ ] Still understandable in greyscale

**Touch**
- [ ] Every target meets its level's minimum
- [ ] Everything works with single taps
- [ ] A double tap never triggers two actions

**Hearing**
- [ ] Usable with sound off
- [ ] Usable with the screen text hidden
- [ ] A 1.5-second pause mid-sentence does not cut off Level 2

**Thinking**
- [ ] One action per step
- [ ] Repeat and Stop visible and in the same place
- [ ] No blaming words
- [ ] Nothing important disappears on a timer

**Safety**
- [ ] Stop works at once
- [ ] Saarthi hides on banking and payment screens
- [ ] Scam warning stays until the user acts
- [ ] Family sees only what was agreed

---

## 13. Testing with real users

**People:** 9 in total, 3 per level. Include both women and men, all three languages, and at least 3 with little schooling. This finds problems; it does not prove statistics.

**Follow** the safety and consent rules in `docs/ux/USER_TEST_PROTOCOL.md`. Use test phones and accounts only. Stop if anyone is tired or upset.

| # | Task | Level 1 goal | Level 2 goal | Level 3 goal |
|---|---|---|---|---|
| 1 | Make text bigger | Alone in 2 min | With Saarthi in 4 min | With Saarthi, no time limit |
| 2 | Call family on WhatsApp | Alone | With Saarthi | Reaches the call screen |
| 3 | Recover from a wrong tap | Unaided | With Saarthi | Calm, reaches Home |
| 4 | React to a fake scam message | Explains the risk | Stops | Chooses "Call family" |
| 5 | Ask by voice in own language | Understood in 1 try | 2 tries | 2 tries or picks a button |

**Measure**

| Measure | Target |
|---|---|
| Tasks finished without a person helping | 80% at Levels 1–2; 60% at Level 3 |
| Cut off while speaking | Under 1 in 10 |
| Wrong taps per task | Under 2 |
| "Would you use this again?" | At least 7 of 9 |
| Person says "I'm stupid" or similar | Zero. Any case is a design bug |

**Limits of the evidence**
- Few studies split phone use by decade of age, and few are from India. The level values are informed starting points.
- The hearing figures are from Japan and the target-size study is from Portugal.
- Font-size studies covered English, Chinese and Japanese, not Tamil or Hindi.

---

## 14. Sources

1. Vision impairment among older adults in India, LASI 2017–18. Visual acuity worse than 20/80. https://pmc.ncbi.nlm.nih.gov/articles/PMC10240694
2. Prevalence of dementia in India, LASI-DAD. https://pmc.ncbi.nlm.nih.gov/articles/PMC10338640/
3. Prevalence of hearing impairment by age, Japan. https://www.ncbi.nlm.nih.gov/pmc/articles/PMC9220865/
4. ThePrint, on NSS Telecom Survey 2025. https://theprint.in/opinion/from-aadhaar-to-upi-how-indias-digital-rails-can-include-not-exclude-older-adults/3053392/
5. Interaction of older adults with touchscreens (search extract only). https://www.researchgate.net/publication/301566183_The_study_of_the_interaction_of_older_adults_with_touchscreen
6. Wolters et al., synthetic speech and older users (search extract only). https://www.cs.stir.ac.uk/~kjt/research/match/resources/documents/isca07-wolters.pdf
7. Age differences in identifying words in synthetic speech (abstract only). https://vivo.weill.cornell.edu/display/pubid17315840
8. Font size for older adults, systematic review. https://pmc.ncbi.nlm.nih.gov/articles/PMC9376262
9. Target and spacing sizes for older adults. https://mural.maynoothuniversity.ie/6045/1/PS-Target-Spacing.pdf
10. Older adults' errors with voice assistants, month-long home study (search extract only). https://ar5iv.labs.arxiv.org/html/2403.02421
11. HelpAge India, quoted in Outlook Money (search extract only). https://www.outlookmoney.com/retirement/digital-fraud-why-older-people-are-vulnerable-and-how-they-can-protect-themselves
12. Adoption of mobile accessibility features by older adults (search extract only). https://par.nsf.gov/servlets/purl/10134436
13. Choosing touch target sizes, 7 older adults and 12 younger (search extract only). https://faculty.washington.edu/wobbrock/pubs/assets-19.06.pdf
