package ai.saarthi.companion.med

import ai.saarthi.companion.TemplateLines
import java.time.ZoneId

/** What to do with one thing the senior said, decided on the phone before any backend call. */
data class MedRoute(
    val kind: Kind,
    /** The line to say (from TemplateLines); null for NONE. */
    val text: String? = null,
    val ruleId: String? = null,
    /** DECLINE: the line offers to call the linked family member. */
    val offerFamily: Boolean = false,
    /** RED_FLAG and DECLINE: the linked family member's name when a number is saved, for a "Call <name>" button. */
    val family: String? = null,
) {
    enum class Kind { RED_FLAG, ANSWER, DECLINE, NONE }
}

/**
 * Medicine questions without the LLM. Order: red flag (always first), then label-only answers
 * built from what the family saved (label, purpose, schedule), then a safe decline for any
 * other medical question. Everything else passes through (NONE). Never logs the text.
 */
class MedQuestionRouter(
    private val redFlags: RedFlagDetector,
    private val lines: TemplateLines,
    private val reminders: () -> List<MedReminder>,
    private val doses: () -> List<Dose>,
    private val familyName: () -> String?,
    private val clock: () -> Long,
    private val zone: () -> ZoneId,
) {
    fun route(text: String, lang: String): MedRoute {
        redFlags.detect(text)?.let { return MedRoute(MedRoute.Kind.RED_FLAG, lines.text("redflag.ask", lang), it.ruleId, family = family()) }
        val t = " ${RedFlagRules.normalize(text)} "
        if (t.isBlank() || has(t, Phrases.SETUP)) return MedRoute(MedRoute.Kind.NONE)
        val saved = reminders().filter { it.active }
        val named = saved.filter { r -> RedFlagRules.normalize(r.label).let { it.isNotEmpty() && t.contains(" $it ") } }
        val medical = named.isNotEmpty() || has(t, Phrases.MEDICAL)
        return when {
            medical && has(t, Phrases.WHICH_NOW) -> MedRoute(MedRoute.Kind.ANSWER, whichNow(saved, lang))
            medical && (Phrases.PURPOSE_EN.containsMatchIn(t) || has(t, Phrases.PURPOSE)) ->
                MedRoute(MedRoute.Kind.ANSWER, purpose(saved, named, lang))
            medical && (text.contains('?') || has(t, Phrases.QUESTION)) -> decline(lang)
            else -> MedRoute(MedRoute.Kind.NONE)
        }
    }

    private fun whichNow(saved: List<MedReminder>, lang: String): String {
        if (saved.isEmpty()) return lines.text("med.answer.none", lang)
        val byId = saved.associateBy { it.id }
        val open = doses().filter { it.state.isOpen && it.reminderId in byId }
        if (open.isNotEmpty()) {
            val latest = open.maxOf { it.dueAtMs }
            val now = open.filter { it.dueAtMs == latest }
            return lines.text("med.answer.due", lang, mapOf("label" to labels(now.mapNotNull { byId[it.reminderId] }), "time" to now.first().time))
        }
        val nowMs = clock()
        val next = saved.mapNotNull { r -> ReminderSchedule.nextAfter(r, maxOf(nowMs, r.activatedAtMs), zone())?.let { r to it } }
        if (next.isEmpty()) return lines.text("med.answer.none", lang)
        val soonest = next.minOf { it.second.epochMs }
        val due = next.filter { it.second.epochMs == soonest }
        val time = MedReminder.hhmm(due.first().second.local.let { it.hour * 60 + it.minute })
        return lines.text("med.answer.next", lang, mapOf("label" to labels(due.map { it.first }), "time" to time))
    }

    private fun purpose(saved: List<MedReminder>, named: List<MedReminder>, lang: String): String {
        val target = named.singleOrNull() ?: saved.singleOrNull()
        return when {
            saved.isEmpty() -> lines.text("med.answer.none", lang)
            target == null -> lines.text("med.answer.which", lang, mapOf("labels" to labels(named.ifEmpty { saved })))
            target.purpose == null || target.purpose == Purpose.OTHER ->
                lines.text("med.answer.purpose_unknown", lang, mapOf("label" to target.label))
            else -> lines.text(
                "med.answer.purpose",
                lang,
                mapOf("label" to target.label, "purpose" to lines.text("med.purpose.${target.purpose.wire}", lang)),
            )
        }
    }

    private fun decline(lang: String): MedRoute {
        val family = family()
        return if (family != null) {
            MedRoute(MedRoute.Kind.DECLINE, lines.text("med.decline", lang, mapOf("family" to family)), offerFamily = true, family = family)
        } else {
            MedRoute(MedRoute.Kind.DECLINE, lines.text("med.decline.no_family", lang))
        }
    }

    private fun family(): String? = familyName()?.trim()?.takeIf { it.isNotEmpty() }

    private fun labels(list: List<MedReminder>): String = list.joinToString(", ") { it.label }

    /** A term ending in "~" matches as a word start (inflected Tamil/Hindi stems); others as whole words. */
    private fun has(t: String, terms: List<String>): Boolean = terms.any { term ->
        if (term.endsWith("~")) t.contains(" " + term.dropLast(1)) else t.contains(" $term ")
    }

    /** Tamil and Hindi cues below: NEEDS NATIVE REVIEW. */
    private object Phrases {
        private fun n(vararg terms: String): List<String> = terms.map { term ->
            val stem = term.endsWith("~")
            RedFlagRules.normalize(term.removeSuffix("~")) + if (stem) "~" else ""
        }

        /** Setting up or talking about reminders goes to the normal flows, not to answers. */
        val SETUP = n(
            "remind~", "alarm~", "set a~", "add a~", "நினைவூட்ட~", "ரிமைண்ட~", "அலாரம்~",
            "याद दिला~", "रिमाइंड~", "अलार्म~", "yaad dila~", "ninaivoot~",
        )

        val MEDICAL = n(
            "medicine~", "medication~", "tablet~", "pill~", "dose~", "dosage~", "capsule~", "syrup~", "injection~", "insulin~",
            "side effect~", "bp", "blood pressure", "sugar", "diabetes", "cholesterol~", "thyroid~", "fever~", "cough~",
            "pain", "headache~", "vomit~", "paracetamol~", "dolo~", "crocin~", "metformin~", "antibiotic~", "doctor~",
            "மருந்து~", "மாத்திரை~", "ஊசி~", "காய்ச்சல்~", "இருமல்~", "வலி~", "சர்க்கரை~", "சுகர்~", "பிபி~", "டோஸ்~", "டாக்டர்~",
            "maathirai~", "mathirai~", "marundhu~", "marunthu~", "kaichal~", "irumal~", "sakkarai~", "oosi~",
            "दवा~", "दवाई~", "गोली~", "गोलियां~", "खुराक~", "डोज~", "इंजेक्शन~", "बुखार~", "खांसी~", "दर्द~", "शुगर~", "बीपी~", "डॉक्टर~",
            "dawa~", "dawai~", "davai~", "goli~", "bukhar~", "khansi~", "dard~",
        )

        val WHICH_NOW = n(
            "which tablet~", "which medicine~", "which pill~", "which one now", "what medicine now", "what tablet now",
            "what should i take now", "medicine now", "tablet now", "any medicine now", "time for my medicine~", "time for medicine~",
            "எந்த மாத்திரை~", "எந்த மருந்து~", "இப்போ என்ன மாத்திரை~", "இப்ப என்ன மாத்திரை~", "இப்போ என்ன மருந்து~", "மாத்திரை எப்போ~", "மருந்து எப்போ~",
            "endha maathirai~", "entha mathirai~", "enna maathirai~", "enna mathirai~", "mathirai eppo~", "maathirai eppo~",
            "कौन सी दवा~", "कौनसी दवा~", "कौन सी गोली~", "कौनसी गोली~", "दवा कब~", "दवाई कब~", "गोली कब~",
            "kaun si dawa~", "kaunsi dawa~", "kaun si goli~", "dawai kab~", "dawa kab~",
        )

        val PURPOSE = n(
            "use of~", "why do i take~", "why am i taking~", "what does it do", "what is it for",
            "எதுக்கு~", "எதற்கு~", "எதுக்காக~", "ethukku~", "edhukku~", "ethuku~", "yethukku~",
            "किस लिए~", "किसलिए~", "किस काम~", "kis liye~", "kisliye~", "kis kaam~",
        )

        /** "what is <x> for" in English. */
        val PURPOSE_EN = Regex("""\bwhat (is|are|s) (.+ )?for\s*$""")

        val QUESTION = n(
            "what", "why", "how", "when", "which", "can i", "could i", "should i", "is it", "safe", "ok to", "okay to", "how much", "how many",
            "என்ன~", "ஏன்~", "எப்படி~", "எப்போ~", "எவ்வளவு~", "சாப்பிடலாம~", "எடுக்கலாம~", "போடலாம~",
            "enna~", "yen", "eppadi~", "eppo~", "evlo~", "evvalavu~", "saapdalama~", "saapidalama~", "edukkalama~",
            "क्या~", "क्यों~", "कैसे~", "कितनी~", "कितना~", "कब~", "सकते~", "सकता~", "सकती~",
            "kya~", "kyun~", "kaise~", "kitni~", "kitna~", "kab~", "sakte~", "sakta~", "sakti~",
        )
    }
}
