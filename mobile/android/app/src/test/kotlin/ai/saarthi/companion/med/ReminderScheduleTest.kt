package ai.saarthi.companion.med

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ReminderScheduleTest {

    private val ist = ZoneId.of("Asia/Kolkata")

    private fun ms(text: String, zone: ZoneId = ist): Long =
        LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    private fun reminder(
        times: List<Int> = listOf(8 * 60, 20 * 60),
        days: Set<Int> = MedReminder.ALL_DAYS,
        active: Boolean = true,
    ) = MedReminder(
        id = "r1",
        label = "small white tablet",
        purpose = Purpose.BP,
        times = times,
        days = days,
        source = ReminderSource.FAMILY,
        active = active,
        activatedAtMs = ms("2026-12-01T00:00"),
    )

    @Test
    fun slotsBetweenAreOldestFirstAndExcludeTheStartInstant() {
        val slots = ReminderSchedule.slotsBetween(reminder(), ms("2026-12-10T08:00"), ms("2026-12-11T08:00"), ist)
        assertEquals(listOf("2026-12-10T20:00", "2026-12-11T08:00"), slots.map { it.key })
        assertEquals(ms("2026-12-11T08:00"), slots.last().epochMs)
    }

    @Test
    fun daysFilterUsesIsoWeekdays() {
        // 2026-12-12 is a Saturday (6), 2026-12-13 a Sunday (7).
        val r = reminder(times = listOf(9 * 60), days = setOf(7))
        val slots = ReminderSchedule.slotsBetween(r, ms("2026-12-11T00:00"), ms("2026-12-14T00:00"), ist)
        assertEquals(listOf("2026-12-13T09:00"), slots.map { it.key })
    }

    @Test
    fun nextAfterIsStrictlyLaterAndSkipsInactiveReminders() {
        assertEquals("2026-12-10T20:00", ReminderSchedule.nextAfter(reminder(), ms("2026-12-10T08:00"), ist)?.key)
        assertEquals("2026-12-11T08:00", ReminderSchedule.nextAfter(reminder(), ms("2026-12-10T20:00"), ist)?.key)
        assertNull(ReminderSchedule.nextAfter(reminder(active = false), ms("2026-12-10T08:00"), ist))
    }

    @Test
    fun theSameLocalSlotHasTheSameKeyInAnyZone() {
        val utc = ZoneId.of("UTC")
        val ist8 = ReminderSchedule.nextAfter(reminder(), ms("2026-12-10T07:00", ist), ist)!!
        val utc8 = ReminderSchedule.nextAfter(reminder(), ms("2026-12-10T07:00", utc), utc)!!
        assertEquals(ist8.key, utc8.key)
        assertTrue(ist8.epochMs != utc8.epochMs)
    }

    @Test
    fun validationRejectsDigitsRunsBadTimesAndEmptyDays() {
        assertEquals(emptyList<String>(), reminder().validate())
        assertTrue(reminder().copy(label = "OTP 482913").validate().contains("label"))
        assertTrue(reminder().copy(label = "").validate().contains("label"))
        assertTrue(reminder().copy(label = "x".repeat(41)).validate().contains("label"))
        assertTrue(reminder(times = emptyList()).validate().contains("times"))
        assertTrue(reminder(times = listOf(24 * 60)).validate().contains("times"))
        assertTrue(reminder(times = List(7) { it * 60 }).validate().contains("times"))
        assertTrue(reminder(days = emptySet()).validate().contains("days"))
        assertTrue(reminder(days = setOf(0)).validate().contains("days"))
        assertTrue(reminder().copy(id = "Bad Id").validate().contains("id"))
    }

    @Test
    fun hhmmFormatsMinutesOfDay() {
        assertEquals("08:05", MedReminder.hhmm(8 * 60 + 5))
        assertEquals(20 * 60 + 30, MedReminder.parseHhmm("20:30"))
        assertNull(MedReminder.parseHhmm("25:00"))
        assertNull(MedReminder.parseHhmm("8am"))
    }
}
