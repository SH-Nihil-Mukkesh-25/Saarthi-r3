package ai.saarthi.session

import ai.saarthi.overlay.GuidedStrings
import ai.saarthi.resolve.RecipeAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TeachingLayerCoreTest {

    @Test
    fun `T1 RecipeAdapter parses optional why_text into navigator step`() {
        val json = """
            [
              {
                "step_id": "s1",
                "caption": "Tap More options",
                "speechText": "Tap three dots at top right.",
                "why_text": "This opens the menu with Settings inside.",
                "labels": ["More options"]
              }
            ]
        """.trimIndent()
        val parsed = RecipeAdapter.parseNavigatorSteps(json, "en", "com.whatsapp")
        assertEquals(1, parsed.size)
        assertEquals("This opens the menu with Settings inside.", parsed[0].whyText)
    }

    @Test
    fun `T2 TeachingHintPolicy fades hints after repeated completions and restores FULL on request`() {
        assertEquals(TeachingHintPolicy.HintLevel.FULL, TeachingHintPolicy.levelForCompletions(0))
        assertEquals(TeachingHintPolicy.HintLevel.FULL, TeachingHintPolicy.levelForCompletions(1))
        assertEquals(TeachingHintPolicy.HintLevel.FADING, TeachingHintPolicy.levelForCompletions(2))
        assertEquals(TeachingHintPolicy.HintLevel.FADING, TeachingHintPolicy.levelForCompletions(3))
        assertEquals(TeachingHintPolicy.HintLevel.PROMPT_ONLY, TeachingHintPolicy.levelForCompletions(4))

        val session = TeachingHintPolicy.SessionHintState(completedCount = 3)
        assertEquals(TeachingHintPolicy.HintLevel.FADING, session.currentLevel)
        assertTrue(session.useSoftOutline)

        // User taps Repeat / Show hint -> immediately restores full bright guidance
        session.restoreFullHint()
        assertEquals(TeachingHintPolicy.HintLevel.FULL, session.currentLevel)
        assertFalse(session.useSoftOutline)

        assertNotNull(TeachingHintPolicy.cueFor(TeachingHintPolicy.HintLevel.FADING, "en"))
        assertNotNull(TeachingHintPolicy.cueFor(TeachingHintPolicy.HintLevel.FADING, "ta"))
        assertNotNull(TeachingHintPolicy.cueFor(TeachingHintPolicy.HintLevel.FADING, "hi"))
    }

    @Test
    fun `T4 GuidedStrings provides localized Show again and Slower completion recap labels`() {
        for (lang in listOf("en", "ta", "hi")) {
            assertTrue(GuidedStrings.showAgainButton(lang).isNotBlank())
            assertTrue(GuidedStrings.slowerButton(lang).isNotBlank())
            assertTrue(GuidedStrings.recapDoneSummary(lang, "Bigger text").isNotBlank())
        }
    }

    @Test
    fun `T3 safe try-yourself guard allows reversible settings and excludes calls, sends, and blocks`() {
        assertTrue(TeachingHintPolicy.isSafeForTryYourself("com.android.settings", "Bigger phone text"))
        assertTrue(TeachingHintPolicy.isSafeForTryYourself("com.google.android.youtube", "Turn on captions"))
        assertTrue(TeachingHintPolicy.isSafeForTryYourself("com.whatsapp", "Bigger chat text"))

        assertFalse(TeachingHintPolicy.isSafeForTryYourself("com.whatsapp", "Send voice message"))
        assertFalse(TeachingHintPolicy.isSafeForTryYourself("com.google.android.dialer", "Call Amma"))
        assertFalse(TeachingHintPolicy.isSafeForTryYourself("com.whatsapp", "Block spam caller"))
        assertFalse(TeachingHintPolicy.isSafeForTryYourself("com.google.android.apps.photos", "Share photo to WhatsApp"))

        for (lang in listOf("en", "ta", "hi")) {
            assertTrue(GuidedStrings.tryYourselfButton(lang).isNotBlank())
        }
    }
}
