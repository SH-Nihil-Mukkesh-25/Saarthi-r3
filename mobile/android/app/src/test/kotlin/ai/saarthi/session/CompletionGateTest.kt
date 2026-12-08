package ai.saarthi.session

import ai.saarthi.net.model.StepAction
import ai.saarthi.overlay.GuidedStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** U13: success is shown only with evidence from the phone; gesture steps get a plain hint. */
class CompletionGateTest {

    @Test fun `engine goal-post and on-phone postconditions count as verified`() {
        assertEquals(CompletionGate.Outcome.VERIFIED, CompletionGate.decide(CompletionGate.Source.ENGINE_GOAL_POST, null))
        assertEquals(CompletionGate.Outcome.VERIFIED, CompletionGate.decide(CompletionGate.Source.PHONE_POSTCONDITION, null))
    }

    @Test fun `a server 'complete' needs the goal to hold on a fresh phone snapshot`() {
        assertEquals(CompletionGate.Outcome.VERIFIED, CompletionGate.decide(CompletionGate.Source.SERVER_DIRECTIVE, localGoalHolds = true))
        assertEquals(CompletionGate.Outcome.UNVERIFIED, CompletionGate.decide(CompletionGate.Source.SERVER_DIRECTIVE, localGoalHolds = false))
        assertEquals("no goal to check -> not verified", CompletionGate.Outcome.UNVERIFIED, CompletionGate.decide(CompletionGate.Source.SERVER_DIRECTIVE, localGoalHolds = null))
    }

    @Test fun `a tap on the target is not success`() {
        assertFalse(CompletionGate.showTickOnTap)
    }

    @Test fun `unverified ending is honest and has no praise`() {
        for (lang in listOf("en", "ta", "hi")) {
            val t = CompletionGate.unverifiedText(lang)
            assertTrue(t.isNotBlank())
            assertFalse(t.contains(GuidedStrings.recapDoneSummary(lang, "").trim().take(4)))
        }
        assertEquals("I can't confirm it's finished. Please check the screen.", CompletionGate.unverifiedText("en"))
    }

    @Test fun `long-press and swipe steps get a gesture hint, taps do not`() {
        assertEquals("Press and hold until something changes.", CompletionGate.gestureHint(StepAction.LONG_PRESS, "en"))
        assertEquals("Put your finger on the marked area and swipe.", CompletionGate.gestureHint(StepAction.SWIPE, "en"))
        assertTrue(CompletionGate.gestureHint(StepAction.LONG_PRESS, "ta")!!.isNotBlank())
        assertTrue(CompletionGate.gestureHint(StepAction.SWIPE, "hi")!!.isNotBlank())
        assertNull(CompletionGate.gestureHint(StepAction.TAP, "en"))
        assertNull(CompletionGate.gestureHint(StepAction.TOGGLE, "en"))
    }
}
