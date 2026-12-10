package ai.saarthi.companion.med

import ai.saarthi.companion.CompanionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class MedControllerTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(h: Int, m: Int, day: Int = 10) = LocalDateTime.of(2026, 12, day, h, m).atZone(zone).toInstant().toEpochMilli()

    private var now = at(7, 0)
    private var ctx = PresentContext(quiet = false, fullScreenAllowed = true)
    private val store = InMemoryMedStateStore()
    private val shown = mutableListOf<Pair<String, Boolean>>()
    private val dismissed = mutableListOf<String>()
    private val events = mutableListOf<CompanionEvent>()
    private val alarms = FakeWakeScheduler()

    private val presenter = object : MedPresenter {
        override fun show(present: MedEffect.Present, speak: Boolean) { shown += present.dose.id to speak }
        override fun dismiss(doseId: String) { dismissed += doseId }
    }

    private fun controller() = MedController(
        engine = ReminderEngine(store, { MedTiming() }, { now }, { zone }),
        presenter = presenter,
        scheduler = alarms,
        emit = { events += it },
        context = { ctx },
    )

    private fun family(id: String = "bp") = MedReminder(id, "small white tablet", Purpose.BP, listOf(8 * 60), activatedAtMs = 0L, source = ReminderSource.FAMILY)

    @Test
    fun addingAReminderArmsTheNextDueTime() {
        controller().upsert(family())
        assertEquals(at(8, 0), alarms.armedAt)
    }

    @Test
    fun alarmShowsAndSpeaksThenTakenEmitsOneDoseTakenEvent() {
        val c = controller()
        c.upsert(family())
        now = at(8, 0)
        c.onAlarm()
        assertEquals(listOf("bp@2026-12-10T08:00" to true), shown)
        assertEquals(at(8, 10), alarms.armedAt)

        now = at(8, 2)
        assertEquals(Feedback.TAKEN, c.taken("bp@2026-12-10T08:00").feedback)
        assertEquals(listOf("bp@2026-12-10T08:00"), dismissed)
        val e = events.single()
        assertEquals("dose_taken", e.kind)
        assertEquals("info", e.severity)
        assertEquals("med.dose.taken", e.summaryKey)
        assertEquals(mapOf("dose_time" to "08:00", "label" to "small white tablet"), e.params)
        assertTrue(e.validate().isEmpty())
        assertEquals(at(8, 0, day = 11), alarms.armedAt)
    }

    @Test
    fun duringACallOrGuidanceTheCardIsHeadsUpAndSilent() {
        val c = controller()
        c.upsert(family())
        ctx = PresentContext(quiet = true, fullScreenAllowed = true)
        now = at(8, 0)
        c.onAlarm()
        assertEquals(listOf("bp@2026-12-10T08:00" to false), shown)
    }

    @Test
    fun localReminderLabelNeverLeavesThePhone() {
        val c = controller()
        c.upsert(family().copy(source = ReminderSource.LOCAL))
        now = at(8, 0); c.onAlarm()
        c.taken("bp@2026-12-10T08:00")
        assertEquals(mapOf("dose_time" to "08:00"), events.single().params)
    }

    @Test
    fun snoozesAndMissEmitDistinctIdempotentEvents() {
        val c = controller()
        c.upsert(family())
        now = at(8, 0); c.onAlarm()
        now = at(8, 1); c.later("bp@2026-12-10T08:00")
        now = at(8, 16); c.onAlarm()
        now = at(8, 17); c.later("bp@2026-12-10T08:00")
        now = at(8, 40); c.onAlarm()
        now = at(9, 30); c.onAlarm()
        assertEquals(listOf("dose_snoozed", "dose_snoozed", "missed_dose"), events.map { it.kind })
        assertEquals(3, events.map { it.id }.toSet().size)
        assertEquals("high", events.last().severity)
        assertEquals("med.dose.missed", events.last().summaryKey)

        // Same outcome rebuilt after process death gives the same id, so the outbox and server dedupe it.
        val again = MedEvents.from(MedEffect.Outcome(OutcomeKind.MISSED, controller().doses().single(), family()))
        assertEquals(events.last().id, again.id)
    }

    @Test
    fun missedWhilePhoneWasOffIsReportedOnBootAsUnseen() {
        controller().upsert(family())
        now = at(10, 0)
        val c = controller()
        c.onBoot()
        assertTrue(shown.isEmpty())
        assertEquals("med.dose.missed_unseen", events.single().summaryKey)
        assertEquals(at(8, 0, day = 11), alarms.armedAt)
    }

    @Test
    fun removingTheLastReminderCancelsTheAlarm() {
        val c = controller()
        c.upsert(family())
        c.remove("bp")
        assertNull(alarms.armedAt)
        assertTrue(alarms.cancelled)
    }

    @Test
    fun invalidReminderIsRejectedAndNothingIsArmed() {
        val result = controller().upsert(family().copy(label = "OTP 482913"))
        assertEquals(listOf("label"), result.rejected)
        assertNull(alarms.armedAt)
        assertFalse(controller().reminders().any())
    }
}

class FakeWakeScheduler : WakeScheduler {
    var armedAt: Long? = null
    var cancelled = false
    override fun arm(atMs: Long) { armedAt = atMs; cancelled = false }
    override fun cancel() { armedAt = null; cancelled = true }
}
