package ai.saarthi.overlay

/**
 * U17 — when the floating orb is shown. Pure, so it is unit-tested.
 * - Never over Saarthi's own screens (fixes B-03).
 * - During a guide the guide's own controls replace it, except when the guide is paused because the
 *   user left the app: then the orb is the way back.
 * - Otherwise only if the user turned on "Saarthi bubble in other apps" (off by default).
 */
object OrbPolicy {
    enum class Mode { HIDDEN, IDLE, RESUME }

    fun decide(
        saarthiInFront: Boolean,
        guidanceActive: Boolean,
        pausedOffApp: Boolean,
        alwaysAvailable: Boolean,
    ): Mode = when {
        saarthiInFront -> Mode.HIDDEN
        guidanceActive -> if (pausedOffApp) Mode.RESUME else Mode.HIDDEN
        alwaysAvailable -> Mode.IDLE
        else -> Mode.HIDDEN
    }
}
