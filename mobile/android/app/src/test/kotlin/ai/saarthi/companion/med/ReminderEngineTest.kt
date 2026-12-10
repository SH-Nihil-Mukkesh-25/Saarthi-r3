package ai.saarthi.companion.med

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ReminderEngineTest {

    private val ist = ZoneId.of("Asia/Kolkata")
    private var zone: ZoneId = ist
    private var now = ms("2026-12-10T07:00")
    private val store = InMemoryMedStateStore()
    private val loud = PresentContext(quiet = false, fullScreenAllowed = true)
    private val min = 60_000L

    private fun ms(text: String, z: ZoneId = ist): Long = LocalDateTime.parse(text).atZone(z).toInstant().toEpochMilli()
    private fun engine() = ReminderEngine(store, timing = { MedTiming() }, clock = { now }, zone = { zone })

    private val bp = MedReminder(
        id = "bp_tablet",
        label = "small white tablet",
        purpose = Purpose.BP,
        times = listOf(8 * 60, 20 * 60),
        source = ReminderSource.FAMILY,
        activatedAtMs = 0,
    )

    private fun EngineResult.presents() = effects.filterIsInstance<MedEffect.Present>()
    private fun EngineResult.outcomes() = effects.filterIsInstance<MedEffect.Outcome>().map { it.kind }
    private fun EngineResult.dismissed() = effects.filterIsInstance<MedEffect.Dismiss>().map { it.doseId }

    private fun setUpAt(text: String): ReminderEngine {
        now = ms(text)
        return engine().also { it.upsert(bp) }
    }

    private fun wakeAt(e: ReminderEngine, text: String, ctx: PresentContext = loud): EngineResult {
        now = ms(text)
        return e.wake(ctx)
    }

    @Test
    fun firesFullScreenAtTheSlotAndArmsTheFirstRepeat() {
        val e = setUpAt("2026-12-10T07:00")
        assertEquals(ms("2026-12-10T08:00"), e.nextWakeAt())
        val r = wakeAt(e, "2026-12-10T08:00")
        assertEquals(1, r.presents().size)
        assertEquals(Presentation.FULL_SCREEN, r.presents().single().mode)
        assertEquals(ms("2026-12-10T08:10"), r.nextWakeAtMs)
        val dose = e.doses().single()
        assertEquals("bp_tablet@2026-12-10T08:00", dose.id)
        assertEquals(DoseState.FIRED, dose.state)
        assertEquals("08:00", dose.time)
    }

    @Test
    fun duringGuidanceOrACallTheReminderIsAHeadsUpNotAFullScreenCard() {
        val e = setUpAt("2026-12-10T07:00")
        val r = wakeAt(e, "2026-12-10T08:00", PresentContext(quiet = true, fullScreenAllowed = true))
        assertEquals(Presentation.HEADS_UP, r.presents().single().mode)
        assertEquals(Presentation.HEADS_UP, e.doses().single().presentedVia)
    }

    @Test
    fun withoutTheFullScreenGrantTheReminderFallsBackToHeadsUp() {
        val e = setUpAt("2026-12-10T07:00")
        val r = wakeAt(e, "2026-12-10T08:00", PresentContext(quiet = false, fullScreenAllowed = false))
        assertEquals(Presentation.HEADS_UP, r.presents().single().mode)
    }

    @Test
    fun takenClosesTheDoseOnceAndASecondTapChangesNothing() {
        val e = setUpAt("2026-12-10T07:00")
        wakeAt(e, "2026-12-10T08:00")
        now = ms("2026-12-10T08:03")
        val id = e.doses().single().id
        val first = e.taken(id)
        assertEquals(Feedback.TAKEN, first.feedback)
        assertEquals(listOf(OutcomeKind.TAKEN), first.outcomes())
        assertEquals(listOf(id), first.dismissed())
        assertEquals(ms("2026-12-10T20:00"), first.nextWakeAtMs)
        val second = e.taken(id)
        assertEquals(Feedback.NOT_OPEN, second.feedback)
        assertTrue(second.outcomes().isEmpty())
        assertEquals(DoseState.TAKEN, e.doses().single().state)
    }

    @Test
    fun silenceRepeatsThreeTimesThenPostsMissedAtTPlus40() {
        val e = setUpAt("2026-12-10T07:00")
        wakeAt(e, "2026-12-10T08:00")
        listOf("08:10" to 1, "08:20" to 2, "08:30" to 3).forEach { (t, n) ->
            val r = wakeAt(e, "2026-12-10T$t")
            assertEquals(t, 1, r.presents().size)
            assertEquals(t, n, e.doses().single().repeats)
            assertEquals(DoseState.ESCALATING, e.doses().single().state)
        }
        val missed = wakeAt(e, "2026-12-10T08:40")
        assertTrue(missed.presents().isEmpty())
        assertEquals(listOf(OutcomeKind.MISSED), missed.outcomes())
        assertEquals(DoseState.MISSED, e.doses().single().state)
        assertNull(e.doses().single().nextActionAtMs)
        assertEquals(ms("2026-12-10T20:00"), missed.nextWakeAtMs)
    }

    @Test
    fun laterSnoozesFifteenMinutesAtMostTwiceThenEscalationContinues() {
        val e = setUpAt("2026-12-10T07:00")
        wakeAt(e, "2026-12-10T08:00")
        val id = e.doses().single().id

        now = ms("2026-12-10T08:01")
        val s1 = e.later(id)
        assertEquals(Feedback.SNOOZED, s1.feedback)
        assertEquals(listOf(OutcomeKind.SNOOZED), s1.outcomes())
        assertEquals(ms("2026-12-10T08:16"), s1.nextWakeAtMs)
        assertTrue(wakeAt(e, "2026-12-10T08:10").presents().isEmpty())

        assertEquals(1, wakeAt(e, "2026-12-10T08:16").presents().size)
        assertEquals(DoseState.FIRED, e.doses().single().state)
        now = ms("2026-12-10T08:17")
        assertEquals(Feedback.SNOOZED, e.later(id).feedback)
        assertEquals(1, wakeAt(e, "2026-12-10T08:32").presents().size)

        now = ms("2026-12-10T08:33")
        val third = e.later(id)
        assertEquals(Feedback.SNOOZE_LIMIT, third.feedback)
        assertTrue(third.outcomes().isEmpty())
        assertEquals(2, e.doses().single().snoozes)
        assertEquals(ms("2026-12-10T08:42"), third.nextWakeAtMs)

        listOf("08:42", "08:52", "09:02").forEach { assertEquals(it, 1, wakeAt(e, "2026-12-10T$it").presents().size) }
        assertEquals(listOf(OutcomeKind.MISSED), wakeAt(e, "2026-12-10T09:12").outcomes())
    }

    @Test
    fun aDuplicateWakeAtTheSameTimeDoesNotFireTwice() {
        val e = setUpAt("2026-12-10T07:00")
        assertEquals(1, wakeAt(e, "2026-12-10T08:00").presents().size)
        val again = wakeAt(e, "2026-12-10T08:00")
        assertTrue(again.effects.isEmpty())
        assertEquals(1, e.doses().size)
    }

    @Test
    fun processDeathMidEscalationResumesFromTheStore() {
        val first = setUpAt("2026-12-10T07:00")
        wakeAt(first, "2026-12-10T08:00")
        wakeAt(first, "2026-12-10T08:10")
        val reborn = engine()
        assertEquals(ms("2026-12-10T08:20"), reborn.nextWakeAt())
        val r = wakeAt(reborn, "2026-12-10T08:20")
        assertEquals(2, reborn.doses().single().repeats)
        assertEquals(1, r.presents().size)
    }

    @Test
    fun aSlotMissedWhileThePhoneWasOffIsReportedNotShownHoursLate() {
        val e = setUpAt("2026-12-10T07:00")
        val r = wakeAt(e, "2026-12-10T10:00")
        assertTrue(r.presents().isEmpty())
        assertEquals(listOf(OutcomeKind.MISSED_UNSEEN), r.outcomes())
        assertEquals(Presentation.NONE, e.doses().single().presentedVia)
        assertEquals(ms("2026-12-10T20:00"), r.nextWakeAtMs)
    }

    @Test
    fun aSlotJustBehindAfterRebootStillFires() {
        val e = setUpAt("2026-12-10T07:00")
        val r = wakeAt(e, "2026-12-10T08:25")
        assertEquals(1, r.presents().size)
        assertEquals(ms("2026-12-10T08:35"), r.nextWakeAtMs)
    }

    @Test
    fun anEscalationWakeMoreThanOneStepLateClosesTheDoseAsMissed() {
        val e = setUpAt("2026-12-10T07:00")
        wakeAt(e, "2026-12-10T08:00")
        val r = wakeAt(e, "2026-12-10T09:30")
        assertTrue(r.presents().isEmpty())
        assertEquals(listOf(OutcomeKind.MISSED), r.outcomes())
    }

    @Test
    fun theNextDoseClosesAnOpenDoseAsMissedBeforeFiring() {
        val short = bp.copy(times = listOf(8 * 60, 8 * 60 + 20))
        now = ms("2026-12-10T07:00")
        val e = engine().also { it.upsert(short) }
        wakeAt(e, "2026-12-10T08:00")
        now = ms("2026-12-10T08:01")
        e.later(e.doses().single().id)
        val r = wakeAt(e, "2026-12-10T08:20")
        assertEquals(listOf(OutcomeKind.MISSED), r.outcomes())
        assertEquals(listOf("bp_tablet@2026-12-10T08:00"), r.dismissed())
        assertEquals("bp_tablet@2026-12-10T08:20", r.presents().single().dose.id)
    }

    @Test
    fun aNewReminderHasNoBacklogOfEarlierSlots() {
        val e = setUpAt("2026-12-10T09:00")
        val r = wakeAt(e, "2026-12-10T09:01")
        assertTrue(r.effects.isEmpty())
        assertEquals(ms("2026-12-10T20:00"), r.nextWakeAtMs)
    }

    @Test
    fun theClockSetBackDoesNotSkipASlot() {
        val e = setUpAt("2026-12-10T07:00")
        wakeAt(e, "2026-12-10T07:50")
        now = ms("2026-12-10T06:00")
        val r = e.clockChanged(loud)
        assertTrue(r.effects.isEmpty())
        assertEquals(ms("2026-12-10T08:00"), r.nextWakeAtMs)
        assertEquals(1, wakeAt(e, "2026-12-10T08:00").presents().size)
    }

    @Test
    fun aTimezoneChangeDoesNotFireTheSameLocalSlotTwice() {
        val e = setUpAt("2026-12-10T07:00")
        wakeAt(e, "2026-12-10T08:00")
        now = ms("2026-12-10T08:02")
        e.taken(e.doses().single().id)
        zone = ZoneId.of("Asia/Dubai")
        now = ms("2026-12-10T08:05", zone)
        val r = e.clockChanged(loud)
        assertTrue(r.presents().isEmpty())
        assertEquals(1, e.doses().size)
    }

    @Test
    fun removingAReminderClosesItsOpenDoseAndForgetsIt() {
        val e = setUpAt("2026-12-10T07:00")
        wakeAt(e, "2026-12-10T08:00")
        val r = e.removeWhere { it.source == ReminderSource.FAMILY }
        assertEquals(listOf("bp_tablet@2026-12-10T08:00"), r.dismissed())
        assertTrue(r.outcomes().isEmpty())
        assertTrue(e.reminders().isEmpty())
        assertTrue(e.doses().isEmpty())
        assertNull(r.nextWakeAtMs)
    }

    @Test
    fun anInvalidReminderIsRejectedAndNothingIsStored() {
        now = ms("2026-12-10T07:00")
        val e = engine()
        val r = e.upsert(bp.copy(label = "take 2 x 500mg 1234"))
        assertEquals(listOf("label"), r.rejected)
        assertTrue(e.reminders().isEmpty())
    }

    @Test
    fun upsertKeepsTimesSortedAndStampsActivation() {
        val e = setUpAt("2026-12-10T07:00")
        e.upsert(bp.copy(times = listOf(20 * 60, 8 * 60, 8 * 60)))
        val stored = e.reminders().single()
        assertEquals(listOf(8 * 60, 20 * 60), stored.times)
        assertEquals(ms("2026-12-10T07:00"), stored.activatedAtMs)
    }

    @Test
    fun oldClosedDosesArePruned() {
        val e = setUpAt("2026-12-10T07:00")
        wakeAt(e, "2026-12-10T08:00")
        now = ms("2026-12-10T08:01")
        e.taken(e.doses().single().id)
        now = ms("2026-12-14T07:00")
        e.clockChanged(loud)
        assertTrue(e.doses().none { it.slot == "2026-12-10T08:00" })
    }
}
