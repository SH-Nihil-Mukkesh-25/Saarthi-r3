package ai.saarthi.companion.med

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One local occurrence of a reminder. [key] is stable across timezones ("2026-12-10T08:00"). */
data class Slot(val local: LocalDateTime, val epochMs: Long) {
    val key: String get() = local.format(KEY_FORMAT)

    companion object {
        private val KEY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    }
}

/** Pure due-time arithmetic. All local times are resolved in the zone passed in. */
object ReminderSchedule {
    /** Longest gap between two slots of a valid reminder: one week. */
    private const val SEARCH_DAYS = 8L

    /** Slots of [r] with epoch in (fromMs, toMs], oldest first. Empty for an inactive reminder. */
    fun slotsBetween(r: MedReminder, fromMs: Long, toMs: Long, zone: ZoneId): List<Slot> {
        if (!r.active || toMs <= fromMs) return emptyList()
        val firstDay = dateOf(fromMs, zone)
        val lastDay = dateOf(toMs, zone)
        val out = mutableListOf<Slot>()
        var day = firstDay
        while (!day.isAfter(lastDay)) {
            if (day.dayOfWeek.value in r.days) {
                for (minute in r.times.sorted()) {
                    val local = LocalDateTime.of(day, LocalTime.of(minute / 60, minute % 60))
                    val epoch = local.atZone(zone).toInstant().toEpochMilli()
                    if (epoch in (fromMs + 1)..toMs) out += Slot(local, epoch)
                }
            }
            day = day.plusDays(1)
        }
        return out.sortedBy { it.epochMs }
    }

    /** First slot strictly after [afterMs], or null when the reminder is inactive. */
    fun nextAfter(r: MedReminder, afterMs: Long, zone: ZoneId): Slot? {
        if (!r.active) return null
        val horizon = afterMs + SEARCH_DAYS * 24 * 60 * 60 * 1000
        return slotsBetween(r, afterMs, horizon, zone).firstOrNull()
    }

    private fun dateOf(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
}
