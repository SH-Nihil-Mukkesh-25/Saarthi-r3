package ai.saarthi.overlay

import ai.saarthi.overlay.OrbPolicy.Mode
import org.junit.Assert.assertEquals
import org.junit.Test

/** U17: when the floating orb shows (fixes B-03: never over Saarthi's own screens). */
class OrbPolicyTest {
    private fun mode(
        saarthiInFront: Boolean = false,
        guidanceActive: Boolean = false,
        pausedOffApp: Boolean = false,
        alwaysAvailable: Boolean = false,
    ) = OrbPolicy.decide(saarthiInFront, guidanceActive, pausedOffApp, alwaysAvailable)

    @Test fun `never shown over Saarthi screens`() {
        assertEquals(Mode.HIDDEN, mode(saarthiInFront = true))
        assertEquals(Mode.HIDDEN, mode(saarthiInFront = true, alwaysAvailable = true))
        assertEquals(Mode.HIDDEN, mode(saarthiInFront = true, guidanceActive = true, pausedOffApp = true))
    }

    @Test fun `hidden in other apps by default`() {
        assertEquals(Mode.HIDDEN, mode())
    }

    @Test fun `always-available setting shows the idle orb in other apps`() {
        assertEquals(Mode.IDLE, mode(alwaysAvailable = true))
    }

    @Test fun `during a guide the guide controls replace the orb`() {
        assertEquals(Mode.HIDDEN, mode(guidanceActive = true))
        assertEquals(Mode.HIDDEN, mode(guidanceActive = true, alwaysAvailable = true))
    }

    @Test fun `a guide paused because the user left the app shows the resume orb`() {
        assertEquals(Mode.RESUME, mode(guidanceActive = true, pausedOffApp = true))
    }

    @Test fun `always-available is off by default`() {
        assertEquals(false, ai.saarthi.settings.NativeSettings.DEFAULT_ORB_ALWAYS_AVAILABLE)
    }
}
