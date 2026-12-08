package ai.saarthi.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** U10: short callout (<= 12 words), honest step pill, progress dots. Fixes B-11. */
class CalloutTextTest {

    @Test fun `pill shows n of N only when the total is known`() {
        assertEquals("Step 2 of 5", StepPill.label("en", 2, 5, totalKnown = true))
        assertEquals("Step 2", StepPill.label("en", 2, 5, totalKnown = false))
        assertEquals("படி 2 / 5", StepPill.label("ta", 2, 5, totalKnown = true))
        assertEquals("படி 2", StepPill.label("ta", 2, 5, totalKnown = false))
        assertEquals("चरण 3", StepPill.label("hi", 3, 1, totalKnown = false))
    }

    @Test fun `pill never shows an index above a known total`() {
        assertEquals("Step 3 of 3", StepPill.label("en", 4, 3, totalKnown = true))
    }

    @Test fun `dots mark done, current and remaining steps when the total is known`() {
        assertEquals(
            listOf(StepPill.Dot.DONE, StepPill.Dot.CURRENT, StepPill.Dot.TODO, StepPill.Dot.TODO),
            StepPill.dots(2, 4, totalKnown = true),
        )
        assertTrue(StepPill.dots(2, 4, totalKnown = false).isEmpty())
        assertTrue("too many to show as dots", StepPill.dots(2, 12, totalKnown = true).isEmpty())
    }

    @Test fun `callouts longer than 12 words are cut at a word boundary`() {
        val long = "Tap the blue button that says Network and internet near the top of the list"
        val short = CalloutText.shorten(long)
        assertTrue(CalloutText.wordCount(short.removeSuffix("…")) <= 12)
        assertTrue(short.endsWith("…"))
        assertTrue(long.startsWith(short.removeSuffix("…")))
    }

    @Test fun `short callouts and other scripts are kept as they are`() {
        assertEquals("Tap Wi-Fi", CalloutText.shorten("Tap Wi-Fi"))
        val ta = "வைஃபை என்பதைத் தட்டுங்கள்"
        assertEquals(ta, CalloutText.shorten(ta))
        assertEquals(4, CalloutText.wordCount("  नेटवर्क पर   टैप करें "))
    }

    @Test fun `the word limit comes from the overlay tokens`() {
        val text = (1..20).joinToString(" ") { "w$it" }
        assertEquals(8, CalloutText.wordCount(CalloutText.shorten(text, maxWords = 8).removeSuffix("…")))
        assertEquals(OverlayTokens().calloutMaxWords, CalloutText.wordCount(CalloutText.shorten(text).removeSuffix("…")))
    }
}
