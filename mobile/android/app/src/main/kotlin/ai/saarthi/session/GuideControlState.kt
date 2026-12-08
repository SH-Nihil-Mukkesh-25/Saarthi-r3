package ai.saarthi.session

/**
 * U11 — user controls during a guide, kept pure so the rules are unit-tested; the accessibility
 * service applies the results. Pause hides the ring and callout (only Resume / Stop stay);
 * Resume re-analyses the same step with fresh evidence. "I did it" only asks for a fresh check:
 * nothing the user taps can advance a step or claim completion (fixes B-01).
 */
class GuideControlState {
    enum class Toggle { PAUSED, RESUMED, IGNORED }
    enum class DoneAction { REANALYSE, IGNORE }

    val cycle = GuidanceCycle()

    var paused: Boolean = false
        private set

    fun begin() {
        paused = false
        cycle.beginGuide()
    }

    fun stop() {
        paused = false
        cycle.on(GuidanceCycle.Event.STOP)
    }

    fun togglePause(): Toggle = when {
        paused && cycle.on(GuidanceCycle.Event.RESUME) -> {
            paused = false
            Toggle.RESUMED
        }
        !paused && cycle.on(GuidanceCycle.Event.PAUSE) -> {
            paused = true
            Toggle.PAUSED
        }
        else -> Toggle.IGNORED
    }

    fun userSaysDone(): DoneAction = if (!paused && cycle.isGuiding) DoneAction.REANALYSE else DoneAction.IGNORE

    /** Step cards and rings are suppressed while paused; a verified completion may still be shown. */
    fun mayRender(isCompletion: Boolean): Boolean = !paused || isCompletion
}
