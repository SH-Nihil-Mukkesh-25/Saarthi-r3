package ai.saarthi.session

import ai.saarthi.overlay.GuidedStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** U12: help and recovery wording and the repeat cap (docs/GUIDANCE_CYCLE.md). */
class HelpPolicyTest {

    @Test fun `Repeat repeats twice, then the third time changes approach`() {
        val p = HelpPolicy()
        assertEquals(HelpPolicy.Action.REPEAT_SAME, p.onRepeat(step = 0))
        assertEquals(HelpPolicy.Action.REPEAT_SAME, p.onRepeat(step = 0))
        assertEquals(HelpPolicy.Action.SAY_DIFFERENTLY, p.onRepeat(step = 0))
        assertEquals(HelpPolicy.Action.SAY_DIFFERENTLY, p.onRepeat(step = 0))
    }

    @Test fun `the repeat count starts again on a new step`() {
        val p = HelpPolicy()
        repeat(3) { p.onRepeat(step = 0) }
        assertEquals(HelpPolicy.Action.REPEAT_SAME, p.onRepeat(step = 1))
    }

    @Test fun `I need help always says it differently`() {
        val p = HelpPolicy()
        assertEquals(HelpPolicy.Action.SAY_DIFFERENTLY, p.onHelp(step = 0))
    }

    @Test fun `help wording names the item and where it is, in each language`() {
        val en = HelpPolicy.helpText("en", label = "Wi-Fi", positionCue = "at the top left of the screen", caption = "Tap Wi-Fi")
        assertEquals("Look for “Wi-Fi” at the top left of the screen. Tap it.", en)
        val ta = HelpPolicy.helpText("ta", label = "வைஃபை", positionCue = "திரையின் மேல் இடது பகுதியில்", caption = "x")
        assertTrue(ta.contains("வைஃபை") && ta.contains("திரையின் மேல் இடது பகுதியில்"))
        val hi = HelpPolicy.helpText("hi", label = "वाई-फ़ाई", positionCue = null, caption = "x")
        assertTrue(hi.contains("वाई-फ़ाई") && hi.contains("स्क्रीन"))
    }

    @Test fun `without a label the help falls back to the short instruction`() {
        assertEquals("Tap Wi-Fi", HelpPolicy.helpText("en", label = null, positionCue = null, caption = "Tap Wi-Fi"))
        assertEquals("Tap Wi-Fi", HelpPolicy.helpText("en", label = "  ", positionCue = "at the top", caption = "Tap Wi-Fi"))
    }

    @Test fun `help never contains coordinates`() {
        val t = HelpPolicy.helpText("en", label = "OK", positionCue = "at the bottom right of the screen", caption = "Tap OK")
        assertFalse(Regex("\\d").containsMatchIn(t))
    }

    @Test fun `unexpected-screen messages reassure without blame`() {
        val msgs = listOf(GuidanceSessionController.Msg.WRONG_SCREEN_BACK, GuidanceSessionController.Msg.GESTURE_BACK)
        for (m in msgs) {
            assertTrue(GuidedStrings.forMsg("en", m).contains("That's okay"))
            assertTrue(GuidedStrings.forMsg("ta", m).contains("பரவாயில்லை"))
            assertTrue(GuidedStrings.forMsg("hi", m).contains("कोई बात नहीं"))
            assertFalse(GuidedStrings.forMsg("en", m).contains("wrong", ignoreCase = true))
        }
    }
}
