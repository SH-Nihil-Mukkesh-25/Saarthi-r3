package ai.saarthi.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoicePipelineTest {

    @Test
    fun controlGrammar_matches_short_commands_and_rejects_long_sentences() {
        assertEquals(ControlGrammar.Command.YES, ControlGrammar.match("Aama"))
        assertEquals(ControlGrammar.Command.STOP, ControlGrammar.match("stop"))
        assertEquals(ControlGrammar.Command.SHOW_AGAIN, ControlGrammar.match("show me again"))
        assertEquals(ControlGrammar.Command.SHOW_AGAIN, ControlGrammar.match("மீண்டும் காட்டு"))
        assertEquals(ControlGrammar.Command.SHOW_AGAIN, ControlGrammar.match("फिर से दिखाओ"))
        assertNull(ControlGrammar.match("no, I meant Instagram"))
        assertNull(ControlGrammar.match("please repeat that one more time for me"))
    }

    @Test
    fun controlGrammar_matches_tamil_hindi_english_quick_replies() {
        assertEquals(ControlGrammar.Command.YES, ControlGrammar.match("aama!"))
        assertEquals(ControlGrammar.Command.YES, ControlGrammar.match("haan"))
        assertEquals(ControlGrammar.Command.YES, ControlGrammar.match("yes"))
        assertEquals(ControlGrammar.Command.NO, ControlGrammar.match("illa"))
        assertEquals(ControlGrammar.Command.NO, ControlGrammar.match("nahin"))
        assertEquals(ControlGrammar.Command.NO, ControlGrammar.match("no"))
        assertEquals(ControlGrammar.Command.REPEAT, ControlGrammar.match("repeat"))
        assertEquals(ControlGrammar.Command.STOP, ControlGrammar.match("stop"))
        assertNull(ControlGrammar.match("open WhatsApp again"))
        assertNull(ControlGrammar.match("no, turn off Wi-Fi"))
        assertNull(ControlGrammar.match("turn off bluetooth"))
    }
}
