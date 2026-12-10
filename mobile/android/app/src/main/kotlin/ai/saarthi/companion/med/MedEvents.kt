package ai.saarthi.companion.med

import ai.saarthi.companion.CompanionEvent
import java.util.UUID

/**
 * Family events for dose outcomes. Params are the local dose time and, only for a reminder the
 * family entered, its label (the family already knows it). A label the senior typed stays on
 * the phone. The event id is derived from the dose and outcome, so the same outcome rebuilt
 * after process death has the same id and is deduped by the outbox and the server.
 */
object MedEvents {

    fun from(outcome: MedEffect.Outcome): CompanionEvent {
        val dose = outcome.dose
        val (kind, severity, key) = when (outcome.kind) {
            OutcomeKind.TAKEN -> Triple("dose_taken", "info", "med.dose.taken")
            OutcomeKind.SNOOZED -> Triple("dose_snoozed", "info", "med.dose.snoozed")
            OutcomeKind.MISSED -> Triple("missed_dose", "high", "med.dose.missed")
            OutcomeKind.MISSED_UNSEEN -> Triple("missed_dose", "high", "med.dose.missed_unseen")
        }
        val nth = if (outcome.kind == OutcomeKind.SNOOZED) dose.snoozes else 0
        val params = buildMap<String, Any> {
            put("dose_time", dose.time)
            val label = outcome.reminder.label
            if (outcome.reminder.source == ReminderSource.FAMILY && labelShareable(label)) put("label", label)
        }
        return CompanionEvent(
            id = UUID.nameUUIDFromBytes("med|${dose.id}|$kind|$nth".toByteArray()).toString(),
            tsIso = CompanionEvent.isoUtc(dose.updatedAtMs),
            kind = kind,
            severity = severity,
            summaryKey = key,
            params = params,
        )
    }

    private fun labelShareable(label: String): Boolean =
        CompanionEvent(UUID(0, 0).toString(), "", "dose_taken", "info", "med.dose.taken", mapOf("label" to label))
            .validate().isEmpty()
}
