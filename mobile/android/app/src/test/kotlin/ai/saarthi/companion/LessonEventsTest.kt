package ai.saarthi.companion

import ai.saarthi.history.TaskOutcomeLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LessonEventsTest {
    private fun entry(taskId: String?, outcome: TaskOutcomeLog.Outcome) =
        TaskOutcomeLog.Entry(atMs = 1_000L, label = "Make text bigger", taskId = taskId, packageName = null, outcome = outcome)

    @Test
    fun aVerifiedCurriculumLessonBecomesSkillLearned() {
        val e = LessonEvents.skillLearned(entry("sys.font_size", TaskOutcomeLog.Outcome.VERIFIED))!!
        assertEquals("skill_learned", e.kind)
        assertEquals("lesson.learned", e.summaryKey)
        assertEquals(mapOf<String, Any>("skill_id" to "sys.font_size"), e.params)
        assertTrue(e.validate().isEmpty())
    }

    @Test
    fun theLabelNeverLeavesThePhone() {
        val e = LessonEvents.skillLearned(entry("sys.font_size", TaskOutcomeLog.Outcome.VERIFIED))!!
        assertTrue(e.params.keys == setOf("skill_id"))
    }

    @Test
    fun onlyVerifiedLessonsWithACurriculumIdCount() {
        assertNull(LessonEvents.skillLearned(entry("sys.font_size", TaskOutcomeLog.Outcome.ALREADY_DONE)))
        assertNull(LessonEvents.skillLearned(entry("sys.font_size", TaskOutcomeLog.Outcome.STOPPED)))
        assertNull(LessonEvents.skillLearned(entry(null, TaskOutcomeLog.Outcome.VERIFIED)))
        assertNull(LessonEvents.skillLearned(entry("Open WhatsApp 9845011111", TaskOutcomeLog.Outcome.VERIFIED)))
    }

    @Test
    fun theSameFinishGivesTheSameIdSoRetriesDedupe() {
        val a = LessonEvents.skillLearned(entry("sys.font_size", TaskOutcomeLog.Outcome.VERIFIED))!!
        val b = LessonEvents.skillLearned(entry("sys.font_size", TaskOutcomeLog.Outcome.VERIFIED))!!
        assertEquals(a.id, b.id)
    }
}
