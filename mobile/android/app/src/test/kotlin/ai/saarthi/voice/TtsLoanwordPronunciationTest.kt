package ai.saarthi.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class TtsLoanwordPronunciationTest {

    @Test
    fun formatForTts_transliteratesEnglishLoanwordsIntoTamilScript() {
        val spoken = IndianLanguageScript.formatForTts(
            "Settings திறந்து Wi-Fi மற்றும் WhatsApp பாருங்கள்",
            Locale("ta", "IN"),
        )
        assertTrue(spoken.contains("செட்டிங்ஸ்"))
        assertTrue(spoken.contains("வைஃபை"))
        assertTrue(spoken.contains("வாட்ஸ்அப்"))
        assertFalse(spoken.contains("Settings"))
        assertFalse(spoken.contains("WhatsApp"))
    }

    @Test
    fun formatForTts_transliteratesEnglishLoanwordsIntoDevanagari() {
        val spoken = IndianLanguageScript.formatForTts(
            "Settings खोलें और Bluetooth तथा YouTube देखें",
            Locale("hi", "IN"),
        )
        assertTrue(spoken.contains("सेटिंग्स"))
        assertTrue(spoken.contains("ब्लूटूथ"))
        assertTrue(spoken.contains("यूट्यूब"))
        assertFalse(spoken.contains("Settings"))
        assertFalse(spoken.contains("YouTube"))
    }

    @Test
    fun formatForTts_leavesEnglishUntouchedForEnIn() {
        val input = "Open WhatsApp and tap Settings then Wi-Fi"
        assertEquals(input, IndianLanguageScript.formatForTts(input, Locale("en", "IN")))
    }
}
