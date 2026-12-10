package ai.saarthi.companion.scam

import ai.saarthi.companion.CompanionEvent
import ai.saarthi.companion.ConsentKey
import ai.saarthi.companion.ConsentStore
import ai.saarthi.screen.Redactor
import java.security.MessageDigest

enum class MessageSource(val wire: String) { SMS("sms"), WHATSAPP("whatsapp"), SCREEN("screen"), SHARE("share") }

enum class ShieldSeverity { WARN, HIGH }

/** Follow-ups the senior may choose. Both only open the dialer pre-filled (ACTION_DIAL); Saarthi never calls. */
enum class FollowUp { CALL_FAMILY, HELPLINE_1930 }

/** Text that has been through [Redactor.redactForCompanion]. The only text type tier 2 accepts. */
class CompanionRedactedText private constructor(val value: String) {
    companion object {
        fun from(raw: String): CompanionRedactedText = CompanionRedactedText(Redactor.redactForCompanion(raw))
    }
}

/** Tier-2 verdict from /v1/scam/check. [fallback] is non-null when the server could not decide. */
data class Tier2Result(val scamType: ScamType?, val confidence: Double, val fallback: String?)

fun interface Tier2Checker {
    /** Blocking network call; returns null when offline or on any error. */
    fun check(text: CompanionRedactedText, source: MessageSource, tier1Score: Double, lang: String): Tier2Result?
}

data class ScamWarning(
    val scamType: ScamType?,
    val severity: ShieldSeverity,
    /** True when tier 1 was unsure and tier 2 could not confirm: the softer line is used. */
    val soft: Boolean,
    /** TemplateLines key for what the senior hears and sees. */
    val lineKey: String,
    val followUps: List<FollowUp>,
    /** Family event; post only if share_with_family consent is on. */
    val event: CompanionEvent,
)

/**
 * Scam Shield coordinator (S7, S9). Pure logic: no Android UI, no logging of text.
 *
 * - Screen and notification text is checked only while scam_read_messages is ON; shared text always.
 * - Tier 1 on the phone; UNSURE goes to tier 2 with redacted text only.
 * - The same redacted message warns once per hour (in-memory SHA-256 of the redacted text).
 * - SCAM_HIGH = scam text AND (active call OR remote-access app) within 10 minutes, either order.
 * - Revoking scam_read_messages clears every cache.
 *
 * [onMessageText] may block on tier 2; call it off the main thread.
 */
class ScamShield(
    private val consent: ConsentStore,
    private val callActive: () -> Boolean,
    private val remote: RemoteAccessTracker,
    private val tier2: Tier2Checker,
    private val familyCallable: () -> Boolean,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private data class LastFlag(val type: ScamType?, val source: MessageSource, val atMs: Long, val escalated: Boolean)

    private val lock = Any()
    private val seen = LinkedHashMap<String, Long>()
    private var lastFlag: LastFlag? = null

    init {
        consent.onRevoke(ConsentKey.SCAM_READ_MESSAGES) { clear() }
    }

    fun onMessageText(raw: String, source: MessageSource, lang: String): ScamWarning? {
        if (source != MessageSource.SHARE && !consent.isOn(ConsentKey.SCAM_READ_MESSAGES)) return null
        val redacted = CompanionRedactedText.from(raw)
        if (redacted.value.isBlank()) return null
        if (source != MessageSource.SHARE && !markNew(hash(redacted.value))) return null

        val assessment = ScamRuleEngine.assess(redacted.value)
        val (type, soft) = when (assessment.verdict) {
            Tier1Verdict.PASS -> return null
            Tier1Verdict.SCAM -> assessment.topType to false
            Tier1Verdict.UNSURE -> {
                val r = runCatching { tier2.check(redacted, source, assessment.normalizedScore, lang) }.getOrNull()
                when {
                    r == null || r.fallback != null -> assessment.topType to true
                    r.scamType == null -> return null
                    else -> r.scamType to false
                }
            }
        }
        val high = !soft && (callActive() || remote.seenWithin(RemoteAccessTracker.HIGH_WINDOW_MS))
        if (source != MessageSource.SHARE) {
            synchronized(lock) { lastFlag = LastFlag(type, source, clock(), escalated = high || soft) }
        }
        return warning(type, source, high, soft)
    }

    /**
     * Call when a call starts or a remote-access app comes to the foreground. Escalates the last
     * scam flag once if it is less than 10 minutes old.
     */
    fun onContextChanged(): ScamWarning? {
        val flag = synchronized(lock) {
            val f = lastFlag ?: return null
            if (f.escalated || clock() - f.atMs > RemoteAccessTracker.HIGH_WINDOW_MS) return null
            if (!callActive() && !remote.isForeground()) return null
            f.also { lastFlag = it.copy(escalated = true) }
        }
        return warning(flag.type, flag.source, high = true, soft = false)
    }

    fun cachedCount(): Int = synchronized(lock) { seen.size }

    fun clear() {
        synchronized(lock) {
            seen.clear()
            lastFlag = null
        }
        remote.clear()
    }

    private fun warning(type: ScamType?, source: MessageSource, high: Boolean, soft: Boolean): ScamWarning {
        val lineKey = when {
            high -> "scam.high"
            soft -> "scam.warn.soft"
            else -> "scam.warn.${type?.wire ?: "generic"}"
        }
        val followUps = if (familyCallable()) listOf(FollowUp.CALL_FAMILY, FollowUp.HELPLINE_1930) else listOf(FollowUp.HELPLINE_1930)
        val now = clock()
        val event = CompanionEvent.scam(type?.wire, high, source.wire, CompanionEvent.newId(), CompanionEvent.isoUtc(now))
        return ScamWarning(type, if (high) ShieldSeverity.HIGH else ShieldSeverity.WARN, soft, lineKey, followUps, event)
    }

    /** True if [digest] was not seen in the last hour; records it. */
    private fun markNew(digest: String): Boolean = synchronized(lock) {
        val now = clock()
        seen.entries.removeAll { now - it.value > DEDUP_MS }
        if (seen.containsKey(digest)) return false
        if (seen.size >= DEDUP_MAX) seen.remove(seen.keys.first())
        seen[digest] = now
        true
    }

    private fun hash(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    companion object {
        const val DEDUP_MS = 60 * 60 * 1000L
        private const val DEDUP_MAX = 500
        const val HELPLINE = "1930"
    }
}
