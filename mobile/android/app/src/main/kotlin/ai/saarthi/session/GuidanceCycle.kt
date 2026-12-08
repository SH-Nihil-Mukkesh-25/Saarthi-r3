package ai.saarthi.session

/**
 * U11 — the user-facing guidance cycle (docs/GUIDANCE_CYCLE.md). An additive layer over the
 * existing engine: it records where the user is in LISTEN → … → COMPLETE and refuses transitions
 * that would break the rules (no advance without fresh evidence, no completion without proof).
 * Saarthi never acts for the user.
 */
class GuidanceCycle {
    enum class State {
        IDLE, LISTEN, UNDERSTAND, CONFIRM, OPEN, ANALYSE, GUIDE, WAIT, REANALYSE, CONTINUE, COMPLETE,
        PAUSED, HELP, STOPPED,
    }

    enum class Event {
        LISTEN, CANCEL, TRANSCRIPT, CLARIFY, NEEDS_CONFIRM, CONFIRMED, CHANGE_REQUEST, STARTED,
        SCREEN_SETTLED, TARGET_RESOLVED, TARGET_MISSING, INSTRUCTION_SHOWN,
        RELEVANT_EVENT, USER_SAYS_DONE, NOTHING_CHANGED, UNEXPECTED_SCREEN,
        STEP_VERIFIED, NEXT_STEP, GOAL_VERIFIED, GOAL_UNVERIFIED,
        HELP_REQUESTED, HELP_DONE, PAUSE, RESUME, STOP, DISMISS,
    }

    var state: State = State.IDLE
        private set

    /** Set when the guide ended without proof of the goal: no success animation is allowed. */
    var endedUnverified: Boolean = false
        private set

    private val activeStates = setOf(
        State.OPEN, State.ANALYSE, State.GUIDE, State.WAIT, State.REANALYSE, State.CONTINUE, State.HELP,
    )

    val isGuiding: Boolean get() = state in activeStates || state == State.PAUSED

    /**
     * Guidance was started (Flutter owns LISTEN → CONFIRM): enter OPEN from a resting state.
     * Ignored while a guide is already running.
     */
    fun beginGuide(): Boolean {
        if (state != State.IDLE && state != State.COMPLETE && state != State.STOPPED) return false
        endedUnverified = false
        state = State.OPEN
        return true
    }

    /** Applies [event]; returns false (and changes nothing) when it is not allowed in the current state. */
    fun on(event: Event): Boolean {
        val next = next(state, event) ?: return false
        if (event == Event.GOAL_UNVERIFIED) endedUnverified = true
        if (next == State.LISTEN || next == State.IDLE && state != State.COMPLETE) endedUnverified = false
        state = next
        return true
    }

    private fun next(s: State, e: Event): State? {
        if (e == Event.STOP && s != State.IDLE && s != State.STOPPED && s != State.COMPLETE) return State.STOPPED
        if (e == Event.PAUSE && s in activeStates) return State.PAUSED
        if (e == Event.HELP_REQUESTED && s in activeStates && s != State.HELP) return State.HELP
        return when (s) {
            State.IDLE -> if (e == Event.LISTEN) State.LISTEN else null
            State.LISTEN -> when (e) {
                Event.TRANSCRIPT -> State.UNDERSTAND
                Event.CANCEL -> State.IDLE
                else -> null
            }
            State.UNDERSTAND -> when (e) {
                Event.NEEDS_CONFIRM -> State.CONFIRM
                Event.STARTED -> State.OPEN
                Event.CLARIFY -> State.LISTEN
                Event.CANCEL -> State.IDLE
                else -> null
            }
            State.CONFIRM -> when (e) {
                Event.CONFIRMED -> State.OPEN
                Event.CHANGE_REQUEST -> State.LISTEN
                Event.CANCEL -> State.IDLE
                else -> null
            }
            State.OPEN -> if (e == Event.SCREEN_SETTLED) State.ANALYSE else null
            State.ANALYSE -> when (e) {
                Event.TARGET_RESOLVED -> State.GUIDE
                Event.TARGET_MISSING, Event.UNEXPECTED_SCREEN -> State.HELP
                else -> null
            }
            State.GUIDE -> when (e) {
                Event.INSTRUCTION_SHOWN -> State.WAIT
                Event.RELEVANT_EVENT -> State.REANALYSE
                else -> null
            }
            State.WAIT -> when (e) {
                Event.RELEVANT_EVENT, Event.USER_SAYS_DONE -> State.REANALYSE
                else -> null
            }
            State.REANALYSE -> when (e) {
                Event.STEP_VERIFIED -> State.CONTINUE
                Event.NOTHING_CHANGED -> State.GUIDE
                Event.TARGET_MISSING, Event.UNEXPECTED_SCREEN -> State.HELP
                Event.GOAL_VERIFIED -> State.COMPLETE
                Event.GOAL_UNVERIFIED -> State.STOPPED
                else -> null
            }
            State.CONTINUE -> when (e) {
                Event.NEXT_STEP -> State.ANALYSE
                Event.GOAL_VERIFIED -> State.COMPLETE
                Event.GOAL_UNVERIFIED -> State.STOPPED
                else -> null
            }
            State.HELP -> when (e) {
                Event.HELP_DONE, Event.SCREEN_SETTLED -> State.ANALYSE
                else -> null
            }
            // Resume always re-analyses the same step with fresh evidence.
            State.PAUSED -> if (e == Event.RESUME) State.ANALYSE else null
            State.COMPLETE, State.STOPPED -> when (e) {
                Event.DISMISS -> State.IDLE
                Event.LISTEN -> State.LISTEN
                else -> null
            }
        }
    }
}

/**
 * U11 idle policy: after [offerMs] without a relevant event, offer help ONCE ("Need help?",
 * "Say it again", "Slower"). No further prompts until the user acts. Never advances, never stops.
 */
class IdlePolicy(private val offerMs: Long) {
    enum class Action { NONE, OFFER_HELP }

    private var lastActivityMs = 0L
    private var offered = false
    private var paused = false

    /** A new step started or the user did something relevant: re-arm one offer. */
    fun onActivity(nowMs: Long) {
        lastActivityMs = nowMs
        offered = false
    }

    fun setPaused(value: Boolean, nowMs: Long) {
        paused = value
        if (!value) onActivity(nowMs)
    }

    fun check(nowMs: Long): Action {
        if (paused || offered) return Action.NONE
        if (nowMs - lastActivityMs < offerMs) return Action.NONE
        offered = true
        return Action.OFFER_HELP
    }

    /** When the next check is due, or null when nothing more will happen until the user acts. */
    fun nextCheckAt(): Long? = if (paused || offered) null else lastActivityMs + offerMs
}
