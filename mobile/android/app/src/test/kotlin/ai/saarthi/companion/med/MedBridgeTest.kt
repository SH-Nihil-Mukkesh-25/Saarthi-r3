package ai.saarthi.companion.med

import ai.saarthi.companion.CompanionEvent
import ai.saarthi.companion.TemplateLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

class MedBridgeTest {

    private fun file(rel: String): File = listOf("src/$rel", "app/src/$rel").map(::File).first { it.exists() }

    private val lines = TemplateLines(TemplateLines.SUPPORTED.associateWith { lang ->
        TemplateLines.parse(file("main/assets/companion/templates.$lang.json").readText(Charsets.UTF_8))
    })
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = LocalDateTime.of(2026, 12, 10, 7, 0).atZone(zone).toInstant().toEpochMilli()
    private val store = InMemoryMedStateStore()
    private val alarms = FakeWakeScheduler()
    private val dialed = mutableListOf<String>()
    private val events = mutableListOf<CompanionEvent>()
    private var emergency = false
    private var phone: String? = "+919800000001"
    private var flushed = 0

    private val presenter = object : MedPresenter {
        override fun show(present: MedEffect.Present, speak: Boolean) {}
        override fun dismiss(doseId: String) {}
    }
    private val controller = MedController(
        ReminderEngine(store, { MedTiming() }, { now }, { zone }), presenter, alarms, { events += it }, { PresentContext(false, true) },
    )
    private val bridge = MedBridge(
        controller = controller,
        router = {
            MedQuestionRouter(
                RedFlagDetector(RedFlagRules.parse(file("main/assets/companion/redflag_rules.json").readText(Charsets.UTF_8))),
                lines, controller::reminders, controller::doses, { "Karthik" }, { now }, { zone },
            )
        },
        lines = lines,
        dial = { dialed += it; true },
        familyPhone = { phone },
        emergencySharingOn = { emergency },
        emit = { events += it },
        flush = { flushed++ },
        clock = { now },
        newId = { "abc123" },
    )

    @Test
    fun upsertListAndRemove() {
        val added = bridge.handle("med.upsert", mapOf("label" to "small white tablet", "purpose" to "bp", "times" to listOf("20:00", "08:00"), "source" to "family")) as Map<*, *>
        assertEquals(mapOf("ok" to true, "id" to "m_abc123"), added)
        val listed = (bridge.handle("med.list", emptyMap()) as Map<*, *>)["reminders"] as List<*>
        assertEquals(
            mapOf("id" to "m_abc123", "label" to "small white tablet", "purpose" to "bp", "times" to listOf("08:00", "20:00"),
                "days" to (1..7).toList(), "source" to "family", "active" to true),
            listed.single(),
        )
        assertEquals(now + 3_600_000L, alarms.armedAt)
        assertEquals(true, bridge.handle("med.remove", mapOf("id" to "m_abc123")))
        assertTrue(((bridge.handle("med.list", emptyMap()) as Map<*, *>)["reminders"] as List<*>).isEmpty())
    }

    @Test
    fun upsertRejectsBadInput() {
        assertEquals(listOf("times"), (bridge.handle("med.upsert", mapOf("label" to "x", "times" to listOf("8am"))) as Map<*, *>)["errors"])
        assertEquals(listOf("purpose"), (bridge.handle("med.upsert", mapOf("label" to "x", "times" to listOf("08:00"), "purpose" to "cancer")) as Map<*, *>)["errors"])
        assertEquals(listOf("label"), (bridge.handle("med.upsert", mapOf("label" to "PAN ABCDE1234F", "times" to listOf("08:00"))) as Map<*, *>)["errors"])
    }

    @Test
    fun routeTakenClosesTheOpenDoseAndSendsTheTakenEvent() {
        val reminder = MedReminder("bp", "small white tablet", Purpose.BP, listOf(6 * 60), source = ReminderSource.FAMILY, activatedAtMs = 0L)
        val slotMs = LocalDateTime.of(2026, 12, 10, 6, 0).atZone(zone).toInstant().toEpochMilli()
        store.save(MedState(listOf(reminder), listOf(Dose("bp", "2026-12-10T06:00", slotMs, DoseState.ESCALATING, nextActionAtMs = now + 60_000L, updatedAtMs = slotMs)), now))
        val routed = bridge.handle("med.route", mapOf("text" to "I took it", "lang" to "en")) as Map<*, *>
        assertEquals("taken", routed["kind"])
        assertEquals("Good. I marked small white tablet as taken.", routed["text"])
        assertEquals(DoseState.TAKEN, store.load().doses.single().state)
        assertEquals(listOf("dose_taken"), events.map { it.kind })
        // Saying it again changes nothing: the dose is already closed.
        assertEquals("none", (bridge.handle("med.route", mapOf("text" to "I took it", "lang" to "en")) as Map<*, *>)["kind"])
        assertEquals(1, events.size)
    }

    @Test
    fun routeTakenOnlyConfirmsWhatTheEngineClosed() {
        val reminder = MedReminder("bp", "small white tablet", Purpose.BP, listOf(6 * 60), activatedAtMs = 0L)
        val slotMs = LocalDateTime.of(2026, 12, 10, 6, 0).atZone(zone).toInstant().toEpochMilli()
        val openDose = Dose("bp", "2026-12-10T06:00", slotMs, DoseState.FIRED, nextActionAtMs = now + 60_000L, updatedAtMs = slotMs)
        // The router saw the dose open, but the engine's store has it closed already (alarm race).
        val staleRouter = MedQuestionRouter(
            RedFlagDetector(RedFlagRules.parse(file("main/assets/companion/redflag_rules.json").readText(Charsets.UTF_8))),
            lines, { listOf(reminder) }, { listOf(openDose) }, { null }, { now }, { zone },
        )
        store.save(MedState(listOf(reminder), listOf(openDose.copy(state = DoseState.MISSED, nextActionAtMs = null)), now))
        val raced = MedBridge(controller, { staleRouter }, lines, { true }, { null }, { false }, { events += it }, {}, clock = { now })
        val routed = raced.handle("med.route", mapOf("text" to "I took it", "lang" to "en")) as Map<*, *>
        assertEquals("answer", routed["kind"])
        assertEquals(lines.text("med.taken.tap", "en"), routed["text"])
        assertTrue(events.isEmpty())
    }

    @Test
    fun migrationIsIdempotent() {
        val old = listOf(
            mapOf("id" to "rem_1765000000000", "label" to "Morning Medicine", "hhmm" to "08:00", "status" to "due"),
            mapOf("id" to "rem_bad", "label" to "x", "hhmm" to "8 o'clock"),
        )
        assertEquals(1, bridge.handle("med.migrate", mapOf("items" to old)))
        val first = store.load()
        assertEquals(0, bridge.handle("med.migrate", mapOf("items" to old)))
        assertEquals(first, store.load())
        assertEquals("rem_1765000000000", first.reminders.single().id)
        assertEquals(ReminderSource.LOCAL, first.reminders.single().source)
    }

    @Test
    fun routeReturnsAPlainMap() {
        val r = bridge.handle("med.route", mapOf("text" to "I can't breathe", "lang" to "en")) as Map<*, *>
        assertEquals("red_flag", r["kind"])
        assertEquals("breathing", r["ruleId"])
        assertEquals("none", (bridge.handle("med.route", mapOf("text" to "play songs", "lang" to "en")) as Map<*, *>)["kind"])
    }

    @Test
    fun redFlagYesDialsOnlyFixedNumbersAndNotifiesOnlyWithEmergencySharing() {
        bridge.handle("med.redFlagAction", mapOf("action" to "ambulance", "lang" to "en"))
        bridge.handle("med.redFlagAction", mapOf("action" to "family", "lang" to "en"))
        assertEquals(listOf("108", "+919800000001"), dialed)
        assertTrue("emergency_sharing OFF: nothing leaves", events.isEmpty())

        emergency = true
        val r = bridge.handle("med.redFlagAction", mapOf("action" to "ambulance", "lang" to "en")) as Map<*, *>
        assertEquals(lines.text("redflag.dialer_opened", "en"), r["text"])
        val e = events.single()
        assertEquals("red_flag", e.kind)
        assertEquals("high", e.severity)
        assertTrue(e.params.isEmpty())
        assertTrue(e.validate().isEmpty())
    }

    @Test
    fun redFlagNoDoesNothingButAnswer() {
        emergency = true
        val r = bridge.handle("med.redFlagAction", mapOf("action" to "no", "lang" to "ta")) as Map<*, *>
        assertEquals(false, r["dialed"])
        assertEquals(lines.text("redflag.dismissed", "ta"), r["text"])
        assertTrue(dialed.isEmpty())
        assertTrue(events.isEmpty())
    }

    @Test
    fun familyDialNeedsALinkedNumberAndIgnoresDartNumbers() {
        assertEquals(true, bridge.handle("med.dialFamily", mapOf("phone" to "+911111111111")))
        assertEquals(listOf("+919800000001"), dialed)
        phone = null
        assertEquals(false, bridge.handle("med.dialFamily", emptyMap()))
        val r = bridge.handle("med.redFlagAction", mapOf("action" to "family", "lang" to "en")) as Map<*, *>
        assertEquals(false, r["dialed"])
        assertNull(r["text"])
    }

    @Test
    fun flushAndUnknownMethods() {
        assertEquals(true, bridge.handle("med.flush", emptyMap()))
        assertEquals(1, flushed)
        assertFalse(bridge.handle("med.nope", emptyMap()) is Boolean)
        assertTrue(bridge.handle("med.nope", emptyMap()) === MedBridge.UNKNOWN)
    }

    @Test
    fun exactAlarmAccessIsReportedAndCanBeAskedFor() {
        var asked = 0
        val late = MedBridge(
            controller, { error("unused") }, lines, { true }, { null }, { false }, {}, {},
            clock = { now }, exactAlarms = { false }, askExactAlarms = { asked++; true },
        )
        assertEquals(false, late.handle("med.exactAlarms", emptyMap()))
        assertEquals(true, late.handle("med.askExactAlarms", emptyMap()))
        assertEquals(1, asked)
        // Default: treated as allowed, nothing to ask.
        assertEquals(true, bridge.handle("med.exactAlarms", emptyMap()))
    }
}
