package ai.saarthi.companion.med

/**
 * Decides how a due reminder may appear. A call or a running voice/guidance session makes it
 * quiet: a heads-up notification with no voice and no full-screen takeover. A signal that
 * cannot be read counts as busy (quiet) and as no full-screen access, so we never interrupt.
 */
class PresentationPolicy(
    private val callActive: () -> Boolean,
    private val guidanceActive: () -> Boolean,
    private val fullScreenAllowed: () -> Boolean,
) {
    fun context(): PresentContext {
        val busy = runCatching { callActive() }.getOrDefault(true) || runCatching { guidanceActive() }.getOrDefault(true)
        return PresentContext(quiet = busy, fullScreenAllowed = runCatching { fullScreenAllowed() }.getOrDefault(false))
    }
}

/**
 * How the single wake-up is armed. ALARM_CLOCK (setAlarmClock) is the default; EXACT_IDLE
 * (setExactAndAllowWhileIdle) is the alternative to compare on the evidence phone. Without exact
 * alarm access both fall back to INEXACT_IDLE (setAndAllowWhileIdle), which may fire late.
 * Which one holds up under MIUI battery rules is NOT MEASURED yet.
 */
enum class WakeMechanism {
    ALARM_CLOCK,
    EXACT_IDLE,
    INEXACT_IDLE,
    ;

    companion object {
        fun choose(requested: WakeMechanism, canExact: Boolean): WakeMechanism =
            if (requested == INEXACT_IDLE || !canExact) INEXACT_IDLE else requested

        fun fromName(name: String?): WakeMechanism? = values().firstOrNull { it.name.equals(name, ignoreCase = true) }
    }
}
