# The Saarthi Guidance Cycle

Contract for U6, U11–U13. **Additive:** the cycle is a named, user-facing layer
(`session/GuidanceCycle.kt`) over the existing engine. `GuidanceStateMachine`, `GuidanceSessionController`,
StepResolver, PathVerifier, EscalationLadder and PostconditionEvaluator are unchanged; the cycle observes
their transitions and effects and adds idle, help and completion-evidence policy. Saarthi never taps for the
user (guide-only).

## States

| # | Cycle state | Entered when | Existing engine state(s) | Exits to |
|---|---|---|---|---|
| 1 | `LISTEN` | user taps Ask / orb / says a wake phrase | — (Flutter `ListeningScreen`) | UNDERSTAND, or IDLE on cancel |
| 2 | `UNDERSTAND` | a transcript or typed text arrives | — (backend `sendUtterance`) | CONFIRM / OPEN, or LISTEN on clarify |
| 3 | `CONFIRM` | `ConfirmPolicy.needsConfirm(plan)` | — (Flutter `ConfirmScreen`) | OPEN on yes; LISTEN on change |
| 4 | `OPEN` | guidance started | `LAUNCHING` | ANALYSE |
| 5 | `ANALYSE` | the target app is in front, or a new screen settled | `LOCATING`, `ESCALATING` | GUIDE, or HELP when the target is not found |
| 6 | `GUIDE` | the target is resolved with valid geometry | `GUIDING`, `SCROLL_HINT` | WAIT |
| 7 | `WAIT` | the instruction is shown and spoken | `GUIDING` (+ idle timer) | REANALYSE on a relevant event; idle offer |
| 8 | `REANALYSE` | a relevant accessibility/window event after a user action | `SETTLING`, `VERIFYING` | CONTINUE, or GUIDE (stay), or HELP |
| 9 | `CONTINUE` | the postcondition is met for step n | `VERIFYING → GUIDING` advance | ANALYSE (step n+1) or COMPLETE |
| 10 | `COMPLETE` | the goal postcondition is met with sufficient evidence | `COMPLETED` | IDLE |

Side states: `PAUSED` (user Pause; `PAUSED_OFF_APP`), `HELP` (recovery / not found / unexpected screen),
`STOPPED` (user Stop / `ABORTED`).

## Rules
1. **Analyse order:** the accessibility tree first. On-device text recognition, then visual understanding, only if
   the tree is insufficient **and** Smart sight consent is ON. The model may name *which* element (id or numbered
   mark); the phone supplies the geometry.
2. **Fresh evidence only.** Each REANALYSE takes a new snapshot. Bounds and snapshots from a previous screen are
   discarded: the screen signature must match the one the bounds came from. An unexpected screen immediately
   clears the current highlight and instruction (no stale prompt stays up).
3. **Nothing changed → stay.** If REANALYSE sees the same screen and the postcondition is not met, return to GUIDE
   for the same step without re-speaking.
4. **Never auto-advance.** Only verified evidence moves from step n to n+1. The manual "Next" control is removed;
   the user can say "I did it", which only triggers an immediate REANALYSE.
5. **Completion needs evidence.** COMPLETE requires `PostconditionEvaluator` to pass the goal post spec on a
   fresh snapshot. Otherwise Saarthi says what it could not confirm ("I can't see the message as sent. Please
   check it.") and ends without a success animation.
6. **Step total:** "Step n of N" only when the plan is a verified recipe with a fixed total; live-agent and
   replanned sessions show "Step n".

## Idle policy (configurable; default `idleOfferMs = 15000`)
- In WAIT, after `idleOfferMs` with no relevant event: show and speak the offer once —
  **"Need help?" · "Say it again" · "Slower"**.
- If the user asks for help: repeat or simplify (U12). The idle timer restarts once.
- Continued inactivity after the offer: stay on the same step silently. **No further prompts** until the user acts.
- Never auto-advance, never auto-stop on idle.

## Help and recovery (U12)
Controls on every step: Repeat · Explain more slowly · Show me again · I need help · Pause · Stop.
- **Repeat:** re-speak the same callout.
- **Slower:** re-speak at 0.8× rate with the simplified wording; it stays slower for the rest of the session.
- **Show me again:** replay the ring flight (static under reduce-motion).
- **I need help:** say the instruction differently (landmark wording: "the green button at the bottom right").
- **Repeat cap:** after 3 repeats of one step, change approach (simplified text plus a landmark), and never loop
  automatically.
- **Unexpected screen:** no blame ("This screen is different. That's okay."), explain what changed in one
  sentence, offer the safe next step (go back hint, or continue from here).
- **Pause:** hide the highlight and callout, stop speech, show only the controls window with Resume; Resume
  re-runs ANALYSE for the same step (fresh evidence).

## Tests
`GuidanceCycleTest.kt`: one test per allowed transition plus disallowed ones (e.g. WAIT→CONTINUE without
REANALYSE; COMPLETE without evidence). `IdlePolicyTest.kt`: offer once, no repeat prompts, no advance.
`ConfirmPolicyTest.dart`: confirm thresholds.
