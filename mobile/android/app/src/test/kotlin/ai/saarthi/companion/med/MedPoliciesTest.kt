package ai.saarthi.companion.med

import org.junit.Assert.assertEquals
import org.junit.Test

class MedPoliciesTest {

    @Test
    fun callOrGuidanceMakesTheReminderQuietAndNotFullScreen() {
        assertEquals(PresentContext(quiet = false, fullScreenAllowed = true), PresentationPolicy({ false }, { false }, { true }).context())
        assertEquals(PresentContext(quiet = true, fullScreenAllowed = true), PresentationPolicy({ true }, { false }, { true }).context())
        assertEquals(PresentContext(quiet = true, fullScreenAllowed = true), PresentationPolicy({ false }, { true }, { true }).context())
        assertEquals(PresentContext(quiet = false, fullScreenAllowed = false), PresentationPolicy({ false }, { false }, { false }).context())
    }

    @Test
    fun aFailingSignalCountsAsBusySoWeNeverInterrupt() {
        assertEquals(true, PresentationPolicy({ error("no telephony") }, { false }, { true }).context().quiet)
        assertEquals(false, PresentationPolicy({ false }, { false }, { error("no nm") }).context().fullScreenAllowed)
    }

    @Test
    fun wakeMechanismFallsBackToInexactWithoutExactAlarmAccess() {
        assertEquals(WakeMechanism.ALARM_CLOCK, WakeMechanism.choose(WakeMechanism.ALARM_CLOCK, canExact = true))
        assertEquals(WakeMechanism.EXACT_IDLE, WakeMechanism.choose(WakeMechanism.EXACT_IDLE, canExact = true))
        assertEquals(WakeMechanism.INEXACT_IDLE, WakeMechanism.choose(WakeMechanism.ALARM_CLOCK, canExact = false))
        assertEquals(WakeMechanism.INEXACT_IDLE, WakeMechanism.choose(WakeMechanism.EXACT_IDLE, canExact = false))
        assertEquals(WakeMechanism.INEXACT_IDLE, WakeMechanism.choose(WakeMechanism.INEXACT_IDLE, canExact = true))
    }

    @Test
    fun mechanismNamesParseForTheDebugSwitch() {
        assertEquals(WakeMechanism.EXACT_IDLE, WakeMechanism.fromName("exact_idle"))
        assertEquals(null, WakeMechanism.fromName("nope"))
    }
}
