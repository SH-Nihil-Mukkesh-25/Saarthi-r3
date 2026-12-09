package ai.saarthi.overlay

import ai.saarthi.history.TaskOutcomeLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 1b B2: celebration text, and how an already-done task is recorded. */
class CelebrationTextTest {

    @Test
    fun threeVariantsPerLanguageAndKind() {
        for (lang in listOf("en", "ta", "hi")) {
            for (kind in CelebrationText.Kind.values()) {
                val lines = (0 until 3).map { CelebrationText.message(kind, lang, it) }
                assertEquals("$lang $kind", 3, lines.toSet().size)
                lines.forEach { assertTrue(it.isNotBlank()) }
            }
        }
    }

    @Test
    fun alreadyDoneAndYouDidItSayDifferentThings() {
        for (lang in listOf("en", "ta", "hi")) {
            for (i in 0 until 3) {
                assertNotEquals(
                    CelebrationText.message(CelebrationText.Kind.ALREADY_DONE, lang, i),
                    CelebrationText.message(CelebrationText.Kind.DONE, lang, i),
                )
            }
        }
        assertTrue(CelebrationText.message(CelebrationText.Kind.ALREADY_DONE, "en", 0).contains("already", ignoreCase = true))
    }

    @Test
    fun variantIndexWraps() {
        assertEquals(
            CelebrationText.message(CelebrationText.Kind.DONE, "en", 0),
            CelebrationText.message(CelebrationText.Kind.DONE, "en", 3),
        )
    }

    @Test
    fun spokenTextHasNoEmoji() {
        assertEquals("Well done!", CelebrationText.forSpeech("Well done! 🎉"))
        for (line in CelebrationText.allSpokenLines()) {
            assertFalse(line, line.any { Character.isSurrogate(it) })
        }
    }

    @Test
    fun warmUpListCoversEveryLine() {
        assertEquals(3 * 2 * 3, CelebrationText.allSpokenLines().size)
    }

    @Test
    fun buttonsAreLabelledInEachLanguage() {
        for (lang in listOf("en", "ta", "hi")) {
            assertTrue(CelebrationText.doneLabel(lang).isNotBlank())
            assertTrue(CelebrationText.showAgainLabel(lang).isNotBlank())
        }
    }

    @Test
    fun alreadyDoneIsNotPracticeAndNotAFailure() {
        val e = TaskOutcomeLog.Entry(atMs = 1L, label = "Wi-Fi", taskId = "wifi_enable_v1", packageName = "com.android.settings", outcome = TaskOutcomeLog.Outcome.ALREADY_DONE)
        assertTrue(TaskOutcomeLog.practicedTaskIds(listOf(e)).isEmpty())
        assertTrue(TaskOutcomeLog.Outcome.ALREADY_DONE.isSuccess)
        assertTrue(TaskOutcomeLog.Outcome.VERIFIED.isSuccess)
        assertFalse(TaskOutcomeLog.Outcome.STOPPED.isSuccess)
    }
}
