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
