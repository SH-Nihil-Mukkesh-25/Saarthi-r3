package ai.saarthi.overlay

import ai.saarthi.net.model.StepAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 1b A8 (device J1 step 2): the card title said "Network & internet" (the recipe caption, in
 * English) while WLAN was highlighted, in Tamil and Hindi too. The title must name the control
 * being highlighted, in the app's language, and the reason line must fit the control type.
 */
class CardTextTest {
    private val tamil = Regex("[\\u0B80-\\u0BFF]")
    private val devanagari = Regex("[\\u0900-\\u097F]")

    private fun assertInLanguage(lang: String, text: String) {
        when (lang) {
            "ta" -> assertTrue("not Tamil: $text", tamil.containsMatchIn(text))
            "hi" -> assertTrue("not Hindi: $text", devanagari.containsMatchIn(text))
            else -> {
                assertFalse("Tamil in English card: $text", tamil.containsMatchIn(text))
                assertFalse("Hindi in English card: $text", devanagari.containsMatchIn(text))
            }
        }
    }

    @Test
    fun `title names the highlighted control in the app language for every action`() {
        for (lang in listOf("en", "ta", "hi")) for (action in StepAction.values()) {
            val title = CardText.title(action, "WLAN", lang, instruction = "Network & internet")
            assertTrue("$lang/$action: $title", title.contains("WLAN"))
            assertFalse("$lang/$action uses the old caption: $title", title.contains("Network"))
            // The label itself is Latin; strip it before checking the language of the rest.
            assertInLanguage(lang, title.replace("WLAN", ""))
        }
    }

    @Test
    fun `without an on-screen label the title falls back to the localized instruction`() {
        assertEquals("Wi-Fi சுவிட்சைத் தட்டவும்.", CardText.title(StepAction.TOGGLE, null, "ta", "Wi-Fi சுவிட்சைத் தட்டவும்."))
        assertEquals("Tap here", CardText.title(StepAction.TAP, "  ", "en", null))
    }

    @Test
    fun `reason line fits the control type and the language`() {
        for (lang in listOf("en", "ta", "hi")) {
            val row = CardText.reason(StepAction.TAP, "WLAN", lang)
            val toggle = CardText.reason(StepAction.TOGGLE, "WLAN", lang)
            assertTrue(row.contains("WLAN") && toggle.contains("WLAN"))
            assertTrue("$lang: a switch is not 'opened': $toggle", toggle != row)
            assertInLanguage(lang, row.replace("WLAN", ""))
            assertInLanguage(lang, toggle.replace("WLAN", ""))
        }
        assertFalse(CardText.reason(StepAction.TOGGLE, "WLAN", "en").contains("open", ignoreCase = true))
        assertTrue(CardText.reason(StepAction.TOGGLE, "WLAN", "en").contains("switch"))
    }

    @Test
    fun `long labels are shortened so the title stays short`() {
        val t = CardText.title(StepAction.TAP, "Network and internet connection preferences for all networks", "en", null)
        assertTrue(t, CalloutText.wordCount(t) <= 10)
    }
}
