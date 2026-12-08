package ai.saarthi.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** U17b (B-13): the orb has a spoken name, a state and its actions for TalkBack, in every language. */
class OrbA11yTest {
    private val langs = listOf("en", "ta", "hi")

    @Test fun `every language has a name for the idle and resume orb`() {
        for (l in langs) {
            assertTrue(OrbA11y.label(l, resume = false).isNotBlank())
            assertTrue(OrbA11y.label(l, resume = true).isNotBlank())
            assertNotEquals(OrbA11y.label(l, resume = false), OrbA11y.label(l, resume = true))
        }
    }

    @Test fun `state is spoken in words, not only shown by colour`() {
        for (l in langs) for (s in MicBubbleView.BubbleState.entries) {
            assertTrue("$l $s", OrbA11y.stateText(l, s).isNotBlank())
        }
    }

    @Test fun `move and circle-to-ask actions are named`() {
        for (l in langs) {
            assertTrue(OrbA11y.moveAction(l).isNotBlank())
            assertTrue(OrbA11y.circleAction(l).isNotBlank())
        }
    }

    @Test fun `unknown language falls back to English`() {
        assertEquals(OrbA11y.label("en", resume = false), OrbA11y.label("fr", resume = false))
    }
}
