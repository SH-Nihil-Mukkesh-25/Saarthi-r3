package ai.saarthi.companion

import ai.saarthi.history.TaskOutcomeLog
import java.util.UUID

/**
 * Maga port B22: a lesson she finished and Saarthi verified becomes a `skill_learned` family event.
 * Only the curriculum id leaves the phone, never the label or the app. ALREADY_DONE is not
 * practice, so it is not sent. The id derives from the lesson and finish time, so a retry dedupes.
 * Delivery goes through the outbox, which sends only while share_with_family is on.
 */
object LessonEvents {

    fun skillLearned(entry: TaskOutcomeLog.Entry): CompanionEvent? {
        val skill = entry.taskId ?: return null
        if (entry.outcome != TaskOutcomeLog.Outcome.VERIFIED) return null
        val event = CompanionEvent(
            id = UUID.nameUUIDFromBytes("lesson|$skill|${entry.atMs}".toByteArray()).toString(),
            tsIso = CompanionEvent.isoUtc(entry.atMs),
            kind = "skill_learned",
            severity = "info",
            summaryKey = "lesson.learned",
            params = mapOf("skill_id" to skill),
        )
        return event.takeIf { it.validate().isEmpty() }
    }
}
