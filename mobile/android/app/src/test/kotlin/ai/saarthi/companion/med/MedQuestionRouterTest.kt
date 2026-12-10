package ai.saarthi.companion.med

import ai.saarthi.companion.TemplateLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

class MedQuestionRouterTest {

    private fun file(rel: String): File = listOf("src/$rel", "app/src/$rel").map(::File).first { it.exists() }

    private val lines = TemplateLines(TemplateLines.SUPPORTED.associateWith { lang ->
        TemplateLines.parse(file("main/assets/companion/templates.$lang.json").readText(Charsets.UTF_8))
    })
    private val redFlags = RedFlagDetector(RedFlagRules.parse(file("main/assets/companion/redflag_rules.json").readText(Charsets.UTF_8)))
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(h: Int, m: Int) = LocalDateTime.of(2026, 12, 10, h, m).atZone(zone).toInstant().toEpochMilli()

    private val bp = MedReminder("bp", "small white tablet", Purpose.BP, listOf(8 * 60, 20 * 60), activatedAtMs = 0L, source = ReminderSource.FAMILY)
    private val thyro = MedReminder("thyro", "Thyronorm", Purpose.THYROID, listOf(6 * 60), activatedAtMs = 0L, source = ReminderSource.FAMILY)
    private val mystery = MedReminder("vit", "yellow capsule", null, listOf(13 * 60), activatedAtMs = 0L)

    private var reminders = listOf(bp, thyro, mystery)
    private var doses = emptyList<Dose>()
    private var family: String? = "Karthik"

    private fun router(now: Long = at(7, 0)) = MedQuestionRouter(
        redFlags = redFlags,
        lines = lines,
        reminders = { reminders },
        doses = { doses },
        familyName = { family },
        clock = { now },
        zone = { zone },
    )

    @Test
    fun redFlagComesFirstEvenInsideAMedicineQuestion() {
        val r = router().route("I took my BP tablet and now I have chest pain, what should I do?", "en")
        assertEquals(MedRoute.Kind.RED_FLAG, r.kind)
        assertEquals("chest_pain", r.ruleId)
        assertEquals(lines.text("redflag.ask", "en"), r.text)
        assertEquals("Karthik", r.family)
    }

    @Test
    fun whichTabletNowAnswersFromTheOpenDose() {
        doses = listOf(Dose("bp", "2026-12-10T08:00", at(8, 0), DoseState.FIRED, nextActionAtMs = at(8, 10), updatedAtMs = at(8, 0)))
        val r = router(at(8, 3)).route("Which tablet should I take now?", "en")
        assertEquals(MedRoute.Kind.ANSWER, r.kind)
        assertEquals("It is time for small white tablet, the 08:00 dose.", r.text)
    }

    @Test
    fun whichTabletNowWithNothingDueGivesTheNextOne() {
        val r = router(at(7, 0)).route("எந்த மாத்திரை இப்போ?", "ta")
        assertEquals(MedRoute.Kind.ANSWER, r.kind)
        assertEquals(lines.text("med.answer.next", "ta", mapOf("label" to "small white tablet", "time" to "08:00")), r.text)
    }

    @Test
    fun whichTabletWithNoRemindersSaysSo() {
        reminders = emptyList()
        assertEquals(lines.text("med.answer.none", "hi"), router().route("अभी कौन सी दवा लेनी है?", "hi").text)
    }

    @Test
    fun purposeAnswerUsesOnlyTheFamilyEnteredPurpose() {
        val r = router().route("What is Thyronorm for?", "en")
        assertEquals(MedRoute.Kind.ANSWER, r.kind)
        assertEquals("Thyronorm is saved as your thyroid medicine.", r.text)
        assertEquals(
            "I don't know what yellow capsule is for. Please ask your family or doctor.",
            router().route("what is the yellow capsule for", "en").text,
        )
    }

    @Test
    fun purposeWithoutANameListsTheSavedLabels() {
        val r = router().route("What is this medicine for?", "en")
        assertEquals(MedRoute.Kind.ANSWER, r.kind)
        assertEquals("These medicines are saved: small white tablet, Thyronorm, yellow capsule. Which one do you mean?", r.text)
        reminders = listOf(bp)
        assertEquals("small white tablet is saved as your blood pressure medicine.", router().route("இந்த மருந்து எதுக்கு?", "en").text)
    }

    @Test
    fun otherMedicalQuestionsAreDeclinedWithAnOfferToCallFamily() {
        listOf(
            "Can I take paracetamol with my BP tablet?" to "en",
            "How much insulin should I take?" to "en",
            "சர்க்கரை மாத்திரை ரெண்டு சாப்பிடலாமா?" to "ta",
            "क्या मैं बुखार में यह दवा ले सकता हूं?" to "hi",
            "dolo saapdalama fever ku" to "en",
        ).forEach { (q, lang) ->
            val r = router().route(q, lang)
            assertEquals(q, MedRoute.Kind.DECLINE, r.kind)
            assertTrue(q, r.offerFamily)
            assertEquals(lines.text("med.decline", lang, mapOf("family" to "Karthik")), r.text)
        }
        family = null
        val r = router().route("Can I take paracetamol with my BP tablet?", "en")
        assertFalse(r.offerFamily)
        assertEquals(lines.text("med.decline.no_family", "en"), r.text)
    }

    @Test
    fun everydayTalkAndReminderSetupPassThrough() {
        listOf(
            "Open WhatsApp and call my son",
            "Remind me to take my BP tablet at 8",
            "I took my morning tablet",
            "My knee pain is bad today",
            "How do I paint a wall?",
            "What is the weather today?",
            "பாட்டு போடு",
            "भजन चलाओ",
        ).forEach { assertEquals(it, MedRoute.Kind.NONE, router().route(it, "en").kind) }
    }

    private fun open(id: String, h: Int, m: Int = 0, state: DoseState = DoseState.FIRED) =
        Dose(id, "2026-12-10T%02d:%02d".format(h, m), at(h, m), state, nextActionAtMs = at(h, m + 10), updatedAtMs = at(h, m))

    private fun closed(id: String, slot: String, state: DoseState) =
        Dose(id, slot, at(6, 0), state, nextActionAtMs = null, updatedAtMs = at(6, 0))

    @Test
    fun saidTakenWhileADoseIsOpenMarksThatDose() {
        doses = listOf(open("bp", 8))
        listOf(
            "I took it" to "en", "I have taken my tablet" to "en", "already took my BP tablet" to "en",
            "சாப்பிட்டேன்" to "ta", "மாத்திரை போட்டுட்டேன்" to "ta", "saapten" to "ta",
            "ले ली" to "hi", "मैंने दवा ले ली है" to "hi", "dawai le li" to "hi", "kha liya" to "hi",
        ).forEach { (said, lang) ->
            val r = router(at(8, 3)).route(said, lang)
            assertEquals(said, MedRoute.Kind.TAKEN, r.kind)
            assertEquals(said, listOf("bp@2026-12-10T08:00"), r.doseIds)
            assertEquals(said, lines.text("med.taken.done", lang, mapOf("label" to "small white tablet")), r.text)
        }
    }

    @Test
    fun saidTakenWithTwoOpenDosesMarksOnlyTheNamedOneOrAsksWhich() {
        doses = listOf(open("bp", 8), open("thyro", 6, state = DoseState.ESCALATING))
        val named = router(at(8, 3)).route("I took my Thyronorm", "en")
        assertEquals(MedRoute.Kind.TAKEN, named.kind)
        assertEquals(listOf("thyro@2026-12-10T06:00"), named.doseIds)
        val unnamed = router(at(8, 3)).route("I took it", "en")
        assertEquals(MedRoute.Kind.ANSWER, unnamed.kind)
        assertTrue(unnamed.doseIds.isEmpty())
        assertEquals(lines.text("med.taken.which", "en", mapOf("labels" to "small white tablet, Thyronorm")), unnamed.text)
    }

    @Test
    fun negationsQuestionsAndClosedDosesNeverMarkTaken() {
        doses = listOf(open("bp", 8))
        listOf(
            "I didn't take my tablet" to "en", "I have not taken my medicine" to "en", "I forgot, not taken" to "en",
            "மாத்திரை சாப்பிடல" to "ta", "மாத்திரை இன்னும் சாப்பிடவில்லை" to "ta",
            "मैंने दवा नहीं ली" to "hi", "dawai nahi li" to "hi",
            "should I take my tablet" to "en", "did I take my tablet" to "en", "क्या मैंने दवा ले ली?" to "hi",
            "மாத்திரை சாப்பிட்டேனா" to "ta",
        ).forEach { (said, lang) ->
            val r = router(at(8, 3)).route(said, lang)
            assertFalse(said, r.kind == MedRoute.Kind.TAKEN)
            assertTrue(said, r.doseIds.isEmpty())
        }
        // A double-dose question after a forgotten dose is a medical question: decline, never "taken".
        assertEquals(MedRoute.Kind.DECLINE, router(at(8, 3)).route("I forgot yesterday's tablet, can I take two now?", "en").kind)
        // Nothing open: "I took it" is everyday talk, as before.
        doses = listOf(closed("bp", "2026-12-10T08:00", DoseState.TAKEN))
        assertEquals(MedRoute.Kind.NONE, router(at(9, 0)).route("I took it", "en").kind)
    }

    @Test
    fun reviewHolesNeverMarkTaken() {
        doses = listOf(open("bp", 8))
        listOf(
            // past time or another slot
            "I took it this morning" to "en", "I took it yesterday" to "en", "took it earlier" to "en", "I took the morning one" to "en",
            "நேத்து மாத்திரை சாப்பிட்டேன்" to "ta", "कल दवा ले ली" to "hi", "subah le li" to "hi",
            // rules and questions without a question mark
            "when should this be taken" to "en", "should it be taken after food" to "en", "tablet is taken twice a day" to "en",
            // negations normalize strips the apostrophe from
            "The tablet hasn't been taken" to "en", "I hadn't taken it" to "en", "it wasn't taken" to "en", "not taken yet" to "en",
            // someone else
            "उसने दवा ले ली" to "hi",
        ).forEach { (said, lang) ->
            val r = router(at(8, 3)).route(said, lang)
            assertFalse(said, r.kind == MedRoute.Kind.TAKEN)
            assertTrue(said, r.doseIds.isEmpty())
        }
    }

    @Test
    fun anotherDoseIsDeclinedNeverMarked() {
        doses = listOf(open("bp", 8))
        listOf(
            "I took it, can I take another" to "en", "I took it can I take another?" to "en", "took it, one more now" to "en",
            "did I take too many tablets" to "en", "மாத்திரை சாப்பிட்டேன் இன்னொரு சாப்பிடலாமா" to "ta", "दवा ले ली, एक और ले लूं" to "hi",
        ).forEach { (said, lang) ->
            val r = router(at(8, 3)).route(said, lang)
            assertEquals(said, MedRoute.Kind.DECLINE, r.kind)
            assertTrue(said, r.doseIds.isEmpty())
        }
    }

    @Test
    fun anotherMedicineNamedNeverClosesTheOpenOne() {
        doses = listOf(open("thyro", 6))
        listOf("I took my paracetamol", "I took my BP tablet", "I took my sugar tablet").forEach { said ->
            val r = router(at(6, 3)).route(said, "en")
            assertFalse(said, r.kind == MedRoute.Kind.TAKEN)
            assertTrue(said, r.doseIds.isEmpty())
        }
        // The saved purpose counts as a name: BP is the bp reminder.
        doses = listOf(open("bp", 8), open("thyro", 6))
        assertEquals(listOf("bp@2026-12-10T08:00"), router(at(8, 3)).route("I took my BP tablet", "en").doseIds)
    }

    @Test
    fun plainClaimsStillWork() {
        doses = listOf(open("bp", 8))
        listOf("I did take it" to "en", "yes I took it" to "en", "taken" to "en", "already taken" to "en").forEach { (said, lang) ->
            assertEquals(said, MedRoute.Kind.TAKEN, router(at(8, 3)).route(said, lang).kind)
        }
        assertEquals(MedRoute.Kind.NONE, router(at(8, 3)).route("did I take the bus to the market", "en").kind)
    }

    @Test
    fun didITakeAnswersFromTodaysDoseLogOnly() {
        doses = listOf(
            closed("thyro", "2026-12-10T06:00", DoseState.TAKEN),
            closed("bp", "2026-12-09T20:00", DoseState.TAKEN),
            closed("vit", "2026-12-09T13:00", DoseState.MISSED),
        )
        val taken = router(at(7, 0)).route("Did I take my medicine today?", "en")
        assertEquals(MedRoute.Kind.ANSWER, taken.kind)
        assertEquals("Today you took: Thyronorm at 06:00.", taken.text)

        doses = doses + closed("bp", "2026-12-10T08:00", DoseState.MISSED)
        assertEquals(
            "Today you took: Thyronorm at 06:00. Not marked taken today: small white tablet at 08:00.",
            router(at(9, 0)).route("have I taken my tablets", "en").text,
        )

        doses = listOf(open("bp", 8))
        assertEquals(
            lines.text("med.status.open", "hi", mapOf("label" to "small white tablet", "time" to "08:00")),
            router(at(8, 3)).route("क्या मैंने दवा ले ली?", "hi").text,
        )

        doses = emptyList()
        assertEquals(lines.text("med.status.nothing", "ta"), router(at(7, 0)).route("மாத்திரை சாப்பிட்டேனா", "ta").text)
    }

    @Test
    fun answersNeverCarryMoreThanLabelPurposeAndTime() {
        doses = listOf(Dose("bp", "2026-12-10T08:00", at(8, 0), DoseState.FIRED, nextActionAtMs = at(8, 10), updatedAtMs = at(8, 0)))
        val allowed = setOf("small white tablet", "Thyronorm", "yellow capsule", "08:00", "20:00", "06:00", "13:00", "blood pressure", "thyroid")
        listOf("which tablet now", "what is Thyronorm for", "what is this medicine for").forEach { q ->
            val text = router(at(8, 3)).route(q, "en").text!!
            var rest = text
            allowed.forEach { rest = rest.replace(it, "") }
            listOf("med.answer.due", "med.answer.purpose", "med.answer.which").forEach { k ->
                lines.raw(k, "en").split(Regex("""\{[a-z_]+}""")).forEach { part -> rest = rest.replace(part, "") }
            }
            assertTrue("'$q' added '$rest'", rest.replace(",", "").isBlank())
        }
    }
}
