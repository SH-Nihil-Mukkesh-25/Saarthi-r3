package ai.saarthi.session

import ai.saarthi.overlay.GuidanceControls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** U11: Pause / Resume and "I did it" during a guide. B-01: nothing the user taps can claim completion. */
class GuideControlStateTest {

    @Test fun `pause hides guidance, resume re-analyses the same step`() {
        val s = GuideControlState()
        s.begin()
        assertEquals(GuideControlState.Toggle.PAUSED, s.togglePause())
        assertTrue(s.paused)
        assertEquals(GuidanceCycle.State.PAUSED, s.cycle.state)
        assertFalse("no step card or ring while paused", s.mayRender(isCompletion = false))
        assertEquals(GuideControlState.Toggle.RESUMED, s.togglePause())
        assertFalse(s.paused)
        assertEquals(GuidanceCycle.State.ANALYSE, s.cycle.state)
        assertTrue(s.mayRender(isCompletion = false))
    }

    @Test fun `a verified completion may still be shown while paused`() {
        val s = GuideControlState()
        s.begin()
        s.togglePause()
        assertTrue(s.mayRender(isCompletion = true))
    }

    @Test fun `pause does nothing outside a guide or after Stop`() {
        val s = GuideControlState()
        assertEquals(GuideControlState.Toggle.IGNORED, s.togglePause())
        s.begin()
        s.stop()
        assertEquals(GuidanceCycle.State.STOPPED, s.cycle.state)
        assertEquals(GuideControlState.Toggle.IGNORED, s.togglePause())
        assertFalse(s.paused)
    }

    @Test fun `I did it only asks for a fresh check - it never advances or completes (B-01)`() {
        val s = GuideControlState()
        s.begin()
        assertEquals(GuideControlState.DoneAction.REANALYSE, s.userSaysDone())
        assertEquals(setOf(GuideControlState.DoneAction.REANALYSE, GuideControlState.DoneAction.IGNORE), GuideControlState.DoneAction.values().toSet())
        s.togglePause()
        assertEquals("paused: resume first", GuideControlState.DoneAction.IGNORE, s.userSaysDone())
    }

    @Test fun `begin after a finished guide starts fresh`() {
        val s = GuideControlState()
        s.begin()
        s.togglePause()
        s.stop()
        s.begin()
        assertFalse(s.paused)
        assertEquals(GuidanceCycle.State.OPEN, s.cycle.state)
    }

    @Test fun `while paused the controls show only Resume and Stop`() {
        val ids = GuidanceControls.buttons("en", paused = true, available = GuidanceControls.Available(pause = true, slower = true, help = true)).map { it.id }
        assertEquals(listOf(GuidanceControls.Id.RESUME, GuidanceControls.Id.STOP), ids)
    }
}
