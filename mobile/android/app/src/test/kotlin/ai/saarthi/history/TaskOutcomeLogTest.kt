package ai.saarthi.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** U15: a small on-device log of task outcomes — never transcripts. Fixes B-05 (History always empty). */
class TaskOutcomeLogTest {

    private fun entry(i: Int, outcome: TaskOutcomeLog.Outcome = TaskOutcomeLog.Outcome.VERIFIED) =
        TaskOutcomeLog.Entry(atMs = i.toLong(), label = "Task $i", taskId = "t$i", packageName = "com.app", outcome = outcome)

    @Test fun `entries round-trip newest first`() {
        var json: String? = null
        json = TaskOutcomeLog.append(json, entry(1))
        json = TaskOutcomeLog.append(json, entry(2, TaskOutcomeLog.Outcome.STOPPED))
        val list = TaskOutcomeLog.parse(json)
        assertEquals(listOf("Task 2", "Task 1"), list.map { it.label })
        assertEquals(TaskOutcomeLog.Outcome.STOPPED, list.first().outcome)
        assertEquals("t1", list.last().taskId)
    }

    @Test fun `the log keeps at most 50 entries`() {
        var json: String? = null
        repeat(60) { json = TaskOutcomeLog.append(json, entry(it)) }
        val list = TaskOutcomeLog.parse(json)
        assertEquals(TaskOutcomeLog.MAX_ENTRIES, list.size)
        assertEquals("Task 59", list.first().label)
    }

    @Test fun `labels are trimmed and capped so long text is never stored`() {
        val long = "x".repeat(500)
        val e = TaskOutcomeLog.Entry(1, "  $long  ", null, null, TaskOutcomeLog.Outcome.UNVERIFIED)
        val stored = TaskOutcomeLog.parse(TaskOutcomeLog.append(null, e)).single()
        assertTrue(stored.label.length <= TaskOutcomeLog.MAX_LABEL_CHARS)
        assertNull(stored.taskId)
    }

    @Test fun `bad or empty stored data reads as an empty log`() {
        assertTrue(TaskOutcomeLog.parse(null).isEmpty())
        assertTrue(TaskOutcomeLog.parse("not json").isEmpty())
        assertTrue(TaskOutcomeLog.parse("[{\"label\":\"x\"}]").isEmpty())
    }

    @Test fun `only verified outcomes count as practiced`() {
        var json: String? = null
        json = TaskOutcomeLog.append(json, entry(1, TaskOutcomeLog.Outcome.VERIFIED))
        json = TaskOutcomeLog.append(json, entry(2, TaskOutcomeLog.Outcome.UNVERIFIED))
        json = TaskOutcomeLog.append(json, entry(3, TaskOutcomeLog.Outcome.STOPPED))
        assertEquals(setOf("t1"), TaskOutcomeLog.practicedTaskIds(TaskOutcomeLog.parse(json)))
    }
}
