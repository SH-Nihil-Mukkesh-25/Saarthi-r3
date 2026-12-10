package ai.saarthi.companion.med

/**
 * Medicine reminder data model (pure Kotlin, no Android types).
 *
 * Privacy: [MedReminder.label] stays on the phone. Only a family-entered label
 * ([ReminderSource.FAMILY]) may appear in a family event; a label the senior typed never leaves
 * the phone (see [MedEvents]). Labels may not hold digit runs, so they cannot carry an OTP,
 * account number or a dose amount such as "500 mg".
 */
enum class Purpose(val wire: String) {
    BP("bp"),
    SUGAR("sugar"),
    THYROID("thyroid"),
    HEART("heart"),
    PAIN("pain"),
    OTHER("other"),
    ;

    companion object {
        fun fromWire(wire: String?): Purpose? = values().firstOrNull { it.wire == wire }
    }
}

/** Who created the reminder. Only FAMILY reminders depend on the medicine_from_family consent. */
enum class ReminderSource(val wire: String) {
    LOCAL("local"),
    FAMILY("family"),
    ;

    companion object {
        fun fromWire(wire: String?): ReminderSource? = values().firstOrNull { it.wire == wire }
    }
}

data class MedReminder(
    val id: String,
    val label: String,
    val purpose: Purpose?,
    /** Minutes after local midnight, 0..1439. Kept sorted and unique by [normalized]. */
    val times: List<Int>,
    /** ISO weekdays, 1 = Monday .. 7 = Sunday. */
    val days: Set<Int> = ALL_DAYS,
    val source: ReminderSource = ReminderSource.LOCAL,
    val active: Boolean = true,
    /** Slots before this instant are never fired or reported (no backlog on first setup). */
    val activatedAtMs: Long,
) {
    fun normalized(): MedReminder = copy(label = label.trim(), times = times.distinct().sorted())

    fun validate(): List<String> {
        val errors = mutableListOf<String>()
        if (!ID_RE.matches(id)) errors += "id"
        val clean = label.trim()
        if (clean.length !in 1..LABEL_MAX || SENSITIVE_RE.containsMatchIn(clean)) errors += "label"
        if (times.isEmpty() || times.size > MAX_TIMES || times.any { it !in 0 until MINUTES_PER_DAY }) errors += "times"
        if (days.isEmpty() || days.any { it !in 1..7 }) errors += "days"
        return errors
    }

    companion object {
        val ALL_DAYS: Set<Int> = (1..7).toSet()
        const val LABEL_MAX = 40
        const val MAX_TIMES = 6
        const val MINUTES_PER_DAY = 24 * 60
        private val ID_RE = Regex("^[a-z0-9_]{1,48}$")
        /** Same rule as CompanionEvent labels: no run of 4+ digits, no PAN-shaped token. */
        private val SENSITIVE_RE = Regex("""\d(?:[\s-]?\d){3,}|[A-Za-z]{5}\d{4}[A-Za-z]""")
        private val HHMM_RE = Regex("""^([01]\d|2[0-3]):([0-5]\d)$""")

        fun hhmm(minuteOfDay: Int): String = "%02d:%02d".format(minuteOfDay / 60, minuteOfDay % 60)

        fun parseHhmm(text: String): Int? {
            val m = HHMM_RE.matchEntire(text.trim()) ?: return null
            return m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
        }
    }
}

/**
 * Lifecycle of one dose (one reminder at one local slot). SCHEDULED is implicit: a future slot
 * has no [Dose] yet. A dose is created when its slot fires.
 */
enum class DoseState {
    FIRED,
    ESCALATING,
    SNOOZED,
    TAKEN,
    MISSED,
    CLOSED,
    ;

    val isOpen: Boolean get() = this == FIRED || this == ESCALATING || this == SNOOZED
}

/** How a dose was put in front of the senior the last time (evidence of which path ran). */
enum class Presentation { FULL_SCREEN, HEADS_UP, NONE }

data class Dose(
    val reminderId: String,
    /** Local slot "yyyy-MM-ddTHH:mm". Keying by local slot keeps a timezone change from firing it twice. */
    val slot: String,
    val dueAtMs: Long,
    val state: DoseState,
    /** Repeats shown after the first presentation in the current escalation round. */
    val repeats: Int = 0,
    val snoozes: Int = 0,
    /** When the engine must act on this dose next (repeat, end of snooze, or missed); null when closed. */
    val nextActionAtMs: Long?,
    val updatedAtMs: Long,
    val presentedVia: Presentation = Presentation.NONE,
) {
    val id: String get() = "$reminderId@$slot"

    /** "HH:mm" part of the slot, for templates and the dose_time event param. */
    val time: String get() = slot.substringAfter('T')
}
