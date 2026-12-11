package ai.saarthi.companion

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * Phone-side mirror of backend/app/companion/events.py. Family events carry a template key and
 * closed params only: never message text, numbers, medicine names or free text.
 * [validate] applies the same rules as the server, so a bad event is dropped before it leaves the phone.
 */
data class CompanionEvent(
    val id: String,
    val tsIso: String,
    val kind: String,
    val severity: String,
    val summaryKey: String,
    val params: Map<String, Any> = emptyMap(),
    val familyVisible: Boolean = true,
) {

    fun validate(): List<String> {
        val errors = mutableListOf<String>()
        if (!ID_RE.matches(id)) errors += "id"
        if (kind !in KINDS) errors += "kind"
        if (severity !in SEVERITIES) errors += "severity"
        if (summaryKey.length > SUMMARY_KEY_MAX || !SUMMARY_KEY_RE.matches(summaryKey)) errors += "summary_key"
        params.forEach { (key, value) ->
            val check = PARAM_CHECKS[key]
            if (check == null) errors += "params.$key: not allowed" else if (!check(value)) errors += "params.$key"
        }
        return errors
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("ts", tsIso)
        put("kind", kind)
        put("severity", severity)
        put("summary_key", summaryKey)
        put("params", JSONObject(params))
        put("family_visible", familyVisible)
    }

    companion object {
        val KINDS = setOf(
            "scam_flagged", "scam_high", "dose_taken", "dose_snoozed", "missed_dose", "red_flag",
            "task_sent", "task_accepted", "task_declined", "task_stopped", "task_done", "read_done",
            "skill_learned", "pairing_connected", "consent_changed",
        )
        private val SEVERITIES = setOf("info", "warn", "high")
        private val SCAM_TYPES = setOf("otp", "kyc", "prize", "digital_arrest", "remote_access", "upi_collect", "phishing_link")
        private val SOURCES = setOf("sms", "whatsapp", "screen", "share", "call")
        private val CONSENT_KEYS = ConsentKey.values().map { it.wire }.toSet()
        private val ID_RE = Regex("^[0-9a-fA-F-]{36}$")
        private val SNAKE_ID_RE = Regex("^[a-z][a-z0-9_]{0,47}$")
        /** Curriculum skill ids are dotted ("wa.video_call"); same rule as the server. */
        private val SKILL_ID_RE = Regex("""^[a-z][a-z0-9_]{0,23}(\.[a-z][a-z0-9_]{0,23}){0,2}$""")
        private val SUMMARY_KEY_RE = Regex("""^[a-z][a-z_]*(\.[a-z][a-z_]*){1,4}$""")
        /** Local dose time, 24-hour HH:MM; same rule as the server. */
        private val DOSE_TIME_RE = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")
        private val SENSITIVE_RE = Regex("""\d(?:[\s-]?\d){3,}|[A-Za-z]{5}\d{4}[A-Za-z]""")
        private const val SUMMARY_KEY_MAX = 64
        private const val LABEL_MAX = 40
        private const val COUNT_MAX = 10_000

        private val PARAM_CHECKS: Map<String, (Any) -> Boolean> = mapOf(
            "count" to { v -> v is Int && v in 0..COUNT_MAX },
            "label" to { v -> v is String && v.length in 1..LABEL_MAX && !SENSITIVE_RE.containsMatchIn(v) },
            "skill_id" to { v -> v is String && SKILL_ID_RE.matches(v) },
            "task_id" to { v -> v is String && SNAKE_ID_RE.matches(v) },
            "scam_type" to { v -> v is String && v in SCAM_TYPES },
            "source" to { v -> v is String && v in SOURCES },
            "consent_key" to { v -> v is String && v in CONSENT_KEYS },
            "consent_on" to { v -> v is Boolean },
            "dose_time" to { v -> v is String && DOSE_TIME_RE.matches(v) },
        )

        /** scam_flagged (warn) or scam_high (high); params hold scam_type and source only. */
        fun scam(typeWire: String?, high: Boolean, sourceWire: String, id: String, tsIso: String): CompanionEvent {
            val prefix = if (high) "scam.high" else "scam.flagged"
            val params = buildMap<String, Any> {
                if (typeWire != null) put("scam_type", typeWire)
                put("source", sourceWire)
            }
            return CompanionEvent(
                id = id,
                tsIso = tsIso,
                kind = if (high) "scam_high" else "scam_flagged",
                severity = if (high) "high" else "warn",
                summaryKey = "$prefix.${typeWire ?: "generic"}",
                params = params,
            )
        }

        fun newId(): String = UUID.randomUUID().toString()

        fun isoUtc(epochMs: Long): String =
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
                .apply { timeZone = TimeZone.getTimeZone("UTC") }
                .format(Date(epochMs))
    }
}
