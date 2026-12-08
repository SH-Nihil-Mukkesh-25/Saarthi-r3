package ai.saarthi.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** U19c: TalkBack users cannot see the highlight, so each step says where the target is. */
class TalkBackCueTest {
    @Test fun `step announcement includes where the target is`() {
        val a = TalkBackCue.stepAnnouncement(
            stepPrefix = "Step 2 of 4",
            caption = "Tap Chats",
            notice = null,
            targetNorm = listOf(0.70f, 0.85f, 0.95f, 0.95f),
            lang = "en",
        )
        assertEquals("Step 2 of 4. Tap Chats. at the bottom right of the screen", a)
    }

    @Test fun `notice is kept and no position when there is no target`() {
        val a = TalkBackCue.stepAnnouncement("Step 1", "Open WhatsApp", "I can't point exactly", null, "en")
        assertEquals("Step 1. Open WhatsApp. I can't point exactly", a)
    }

    @Test fun `position is spoken in the user's language`() {
        val ta = TalkBackCue.stepAnnouncement("படி 1", "தட்டவும்", null, listOf(0f, 0f, 0.2f, 0.1f), "ta")
        assertTrue(ta.contains("திரையின்"))
        val hi = TalkBackCue.stepAnnouncement("चरण 1", "टैप करें", null, listOf(0f, 0f, 0.2f, 0.1f), "hi")
        assertTrue(hi.contains("स्क्रीन"))
    }

    @Test fun `move card label is translated`() {
        assertNotEquals(GuidedStrings.moveCardButton("en"), GuidedStrings.moveCardButton("ta"))
        assertNotEquals(GuidedStrings.moveCardButton("en"), GuidedStrings.moveCardButton("hi"))
    }
}
