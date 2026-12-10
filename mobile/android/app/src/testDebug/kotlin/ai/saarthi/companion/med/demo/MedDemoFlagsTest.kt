package ai.saarthi.companion.med.demo

import ai.saarthi.companion.med.MedTiming
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class MedDemoFlagsTest {
    @Test
    fun fastTimingFitsAFullCycleInMinutes() {
        val fast = MedDemoFlags.FAST
        assertEquals(MedTiming.MINUTE, fast.repeatStepMs)
        assertEquals(MedTiming.MINUTE, fast.snoozeMs)
        assertEquals(2, fast.maxSnoozes)
        // Missed after 3 minutes instead of 40.
        assertEquals(3 * MedTiming.MINUTE, fast.missedAfterMs)
        // Look-back and history stay at the product values.
        assertEquals(MedTiming().lookBackMs, fast.lookBackMs)
        assertEquals(MedTiming().historyKeepMs, fast.historyKeepMs)
    }

    @Test
    fun onlyFastIsRecognised() {
        assertSame(MedDemoFlags.FAST, MedDemoFlags.timingFor("fast"))
        assertSame(MedDemoFlags.FAST, MedDemoFlags.timingFor("FAST"))
        assertNull(MedDemoFlags.timingFor("default"))
        assertNull(MedDemoFlags.timingFor(""))
        assertNull(MedDemoFlags.timingFor(null))
    }
}
