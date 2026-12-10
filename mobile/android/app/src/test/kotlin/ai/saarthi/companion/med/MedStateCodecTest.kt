package ai.saarthi.companion.med

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MedStateCodecTest {

    private val reminder = MedReminder(
        id = "bp_tablet",
        label = "சிறிய வெள்ளை மாத்திரை",
        purpose = Purpose.BP,
        times = listOf(480, 1200),
        days = setOf(1, 3, 5),
        source = ReminderSource.FAMILY,
        active = true,
        activatedAtMs = 1_000L,
    )
    private val dose = Dose(
        reminderId = "bp_tablet",
        slot = "2026-12-10T08:00",
        dueAtMs = 2_000L,
        state = DoseState.ESCALATING,
        repeats = 2,
        snoozes = 1,
        nextActionAtMs = 3_000L,
        updatedAtMs = 2_500L,
        presentedVia = Presentation.HEADS_UP,
    )

    @Test
    fun roundTripsEveryField() {
        val state = MedState(listOf(reminder, reminder.copy(id = "b", purpose = null, source = ReminderSource.LOCAL)), listOf(dose, dose.copy(slot = "x", nextActionAtMs = null, state = DoseState.TAKEN)), 9_000L)
        assertEquals(state, MedStateCodec.decode(MedStateCodec.encode(state)))
    }

    @Test
    fun emptyOrCorruptInputGivesAnEmptyState() {
        assertEquals(MedState(), MedStateCodec.decode(null))
        assertEquals(MedState(), MedStateCodec.decode(""))
        assertEquals(MedState(), MedStateCodec.decode("{not json"))
    }

    @Test
    fun oneBadEntryIsDroppedWithoutLosingTheOthers() {
        val json = MedStateCodec.encode(MedState(listOf(reminder), listOf(dose), 5L))
            .replace("\"ESCALATING\"", "\"NO_SUCH_STATE\"")
        val decoded = MedStateCodec.decode(json)
        assertEquals(listOf(reminder), decoded.reminders)
        assertTrue(decoded.doses.isEmpty())
        assertEquals(5L, decoded.lastScanMs)
    }
}
