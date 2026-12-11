package ai.saarthi.companion.med

import ai.saarthi.companion.CompanionEvent
import ai.saarthi.companion.TemplateLines
import java.util.UUID

/**
 * `med.*` methods of the saarthi/companion channel. Plain maps in and out so JVM tests can drive
 * it. Dialling is ACTION_DIAL only and only to 108 or the linked family number, never to a number
 * Dart passes in. The red_flag family event leaves only when emergency_sharing is ON.
 */
class MedBridge(
    private val controller: MedController,
    private val router: () -> MedQuestionRouter,
    private val lines: TemplateLines,
    private val dial: (number: String) -> Boolean,
    private val familyPhone: () -> String?,
    private val emergencySharingOn: () -> Boolean,
    private val emit: (CompanionEvent) -> Unit,
    private val flush: () -> Unit,
    private val status: () -> Map<String, Any?> = { emptyMap() },
    private val exactAlarms: () -> Boolean = { true },
    private val askExactAlarms: () -> Boolean = { false },
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString().replace("-", "").take(12) },
) {
    /** Returns [UNKNOWN] for a method this bridge does not own. */
    fun handle(method: String, args: Map<String, Any?>): Any? = when (method) {
        "med.list" -> list()
        "med.upsert" -> upsert(args, ReminderSource.fromWire(args["source"] as? String) ?: ReminderSource.LOCAL)
        "med.remove" -> (args["id"] as? String)?.let { id -> controller.remove(id).let { true } } ?: false
        "med.migrate" -> migrate(args["items"] as? List<*>)
        "med.route" -> route(args["text"] as? String ?: "", args["lang"] as? String ?: "en")
        "med.redFlagAction" -> redFlagAction(args["action"] as? String, args["lang"] as? String ?: "en")
        "med.dialFamily" -> familyPhone()?.let(dial) ?: false
        "med.flush" -> flush().let { true }
        "med.status" -> status()
        "med.exactAlarms" -> exactAlarms()
        "med.askExactAlarms" -> askExactAlarms()
        else -> UNKNOWN
    }

    private fun list(): Map<String, Any?> = mapOf(
        "reminders" to controller.reminders().map { r ->
            mapOf(
                "id" to r.id,
                "label" to r.label,
                "purpose" to r.purpose?.wire,
                "times" to r.times.map(MedReminder::hhmm),
                "days" to r.days.sorted(),
                "source" to r.source.wire,
                "active" to r.active,
            )
        },
        "doses" to controller.doses().map { d ->
            mapOf("reminderId" to d.reminderId, "slot" to d.slot, "time" to d.time, "state" to d.state.name.lowercase())
        },
    )

    private fun upsert(args: Map<String, Any?>, source: ReminderSource): Map<String, Any?> {
        val times = (args["times"] as? List<*>).orEmpty().map { (it as? String)?.let(MedReminder::parseHhmm) }
        if (times.isEmpty() || times.any { it == null }) return mapOf("ok" to false, "errors" to listOf("times"))
        val days = (args["days"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() }?.toSet() ?: MedReminder.ALL_DAYS
        val purpose = (args["purpose"] as? String)?.let { Purpose.fromWire(it) ?: return mapOf("ok" to false, "errors" to listOf("purpose")) }
        val id = (args["id"] as? String)?.takeIf { it.isNotBlank() } ?: "m_${newId()}"
        val result = controller.upsert(
            MedReminder(
                id = id,
                label = args["label"] as? String ?: "",
                purpose = purpose,
                times = times.filterNotNull(),
                days = days,
                source = source,
                active = args["active"] as? Boolean ?: true,
                activatedAtMs = clock(),
            ),
        )
        return if (result.rejected.isEmpty()) mapOf("ok" to true, "id" to id) else mapOf("ok" to false, "errors" to result.rejected)
    }

    /**
     * Old Dart-only reminders ({id, label, hhmm}) move into the engine once. Ids already present are
     * skipped, so running it twice gives the same result. Returns how many were added.
     */
    private fun migrate(items: List<*>?): Int {
        val existing = controller.reminders().map { it.id }.toMutableSet()
        var added = 0
        items.orEmpty().filterIsInstance<Map<*, *>>().forEach { raw ->
            val id = migratedId(raw["id"] as? String ?: return@forEach)
            if (id in existing) return@forEach
            val minute = (raw["hhmm"] as? String)?.let(MedReminder::parseHhmm) ?: return@forEach
            val result = controller.upsert(
                MedReminder(id, raw["label"] as? String ?: "", null, listOf(minute), activatedAtMs = clock()),
            )
            if (result.rejected.isEmpty()) {
                existing += id
                added++
            }
        }
        return added
    }

    private fun route(text: String, lang: String): Map<String, Any?> {
        val r = router().route(text, lang)
        if (r.kind == MedRoute.Kind.TAKEN) {
            // Confirm only what the engine closed: the dose may have changed since the router looked.
            val closed = r.doseIds.isNotEmpty() && r.doseIds.all { controller.taken(it).feedback == Feedback.TAKEN }
            if (!closed) return mapOf("kind" to "answer", "text" to lines.text("med.taken.tap", lang), "ruleId" to null, "offerFamily" to false, "family" to null)
        }
        return mapOf("kind" to r.kind.name.lowercase(), "text" to r.text, "ruleId" to r.ruleId, "offerFamily" to r.offerFamily, "family" to r.family)
    }

    /**
     * The senior's answer to the red-flag question. "ambulance" opens the dialer with 108,
     * "family" with the linked family number; "no" does nothing. The family is told only for a
     * yes, and only when emergency_sharing is ON. The event carries no health detail.
     */
    private fun redFlagAction(action: String?, lang: String): Map<String, Any?> {
        val number = when (action) {
            "ambulance" -> AMBULANCE
            "family" -> familyPhone()
            "no" -> return mapOf("dialed" to false, "text" to lines.text("redflag.dismissed", lang))
            else -> return mapOf("dialed" to false, "text" to null)
        }
        val dialed = number?.let(dial) ?: false
        if (emergencySharingOn()) {
            emit(
                CompanionEvent(
                    id = CompanionEvent.newId(),
                    tsIso = CompanionEvent.isoUtc(clock()),
                    kind = "red_flag",
                    severity = "high",
                    summaryKey = "redflag.raised",
                ),
            )
        }
        return mapOf("dialed" to dialed, "text" to if (dialed) lines.text("redflag.dialer_opened", lang) else null)
    }

    companion object {
        val UNKNOWN = Any()
        const val AMBULANCE = "108"
        private val UNSAFE = Regex("[^a-z0-9_]")

        /** Dart ids look like "rem_1765..."; keep them stable and inside the engine's id rule. */
        fun migratedId(dartId: String): String = UNSAFE.replace(dartId.lowercase(), "_").take(48).ifEmpty { "m_legacy" }
    }
}
