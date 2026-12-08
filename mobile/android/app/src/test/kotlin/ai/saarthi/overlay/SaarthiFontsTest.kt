package ai.saarthi.overlay

import org.junit.Assert.assertEquals
import org.junit.Test

/** U3: the overlay picks the bundled Noto face per script (the API < 29 path, where there is no fallback chain). */
class SaarthiFontsTest {
    @Test
    fun dominantScriptPicksTheRightFamily() {
        assertEquals(SaarthiFonts.Script.LATIN, SaarthiFonts.dominantScript("Tap Settings"))
        assertEquals(SaarthiFonts.Script.TAMIL, SaarthiFonts.dominantScript("அமைப்புகள் தட்டவும்"))
        assertEquals(SaarthiFonts.Script.DEVANAGARI, SaarthiFonts.dominantScript("सेटिंग्स पर दबाएँ"))
        // Mixed text: the Indic script wins even when Latin app names are present.
        assertEquals(SaarthiFonts.Script.TAMIL, SaarthiFonts.dominantScript("WhatsApp-ல் Send தட்டவும்"))
        assertEquals(SaarthiFonts.Script.DEVANAGARI, SaarthiFonts.dominantScript("WhatsApp में Send दबाएँ"))
        assertEquals(SaarthiFonts.Script.LATIN, SaarthiFonts.dominantScript(""))
    }

    @Test
    fun assetPathsPointAtFlutterBundledFonts() {
        assertEquals("flutter_assets/assets/fonts/NotoSansTamil-Bold.ttf", SaarthiFonts.assetPath(SaarthiFonts.Script.TAMIL, bold = true))
        assertEquals("flutter_assets/assets/fonts/NotoSans-Regular.ttf", SaarthiFonts.assetPath(SaarthiFonts.Script.LATIN, bold = false))
    }
}
