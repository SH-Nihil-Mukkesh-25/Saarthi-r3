package ai.saarthi.companion

import ai.saarthi.companion.CompanionEventPoster.SendResult
import org.json.JSONArray
import org.json.JSONObject

/** One queued family event and its retry schedule. */
data class OutboxItem(
    val event: CompanionEvent,
    val enqueuedAtMs: Long,
    val attempts: Int = 0,
    val nextAttemptAtMs: Long,
)

/** Queue plus the ids already delivered or dropped, so the same event id never goes twice. */
data class OutboxState(
    val items: List<OutboxItem> = emptyList(),
    val doneIds: List<String> = emptyList(),
)

interface OutboxStore {
    fun load(): OutboxState
    fun save(state: OutboxState)
}

class InMemoryOutboxStore : OutboxStore {
    private var state = OutboxState()
    override fun load() = state
    override fun save(state: OutboxState) { this.state = state }
}

data class OutboxPolicy(
    val baseDelayMs: Long = 30_000L,
    val maxDelayMs: Long = 30 * 60_000L,
    val maxAgeMs: Long = 7 * 24 * 3_600_000L,
    val maxItems: Int = 200,
    val doneIdsKept: Int = 500,
)

data class FlushReport(
    val delivered: Int = 0,
    val dropped: Int = 0,
    val expired: Int = 0,
    val pending: Int = 0,
    /** Earliest retry time of what is still queued; null when the queue is empty. */
    val nextAttemptAtMs: Long? = null,
)

/**
 * Persistent, retryable, idempotent delivery of [CompanionEvent]s. [send] does the network work
 * (normally [CompanionEventPoster.send], which also applies the consent gate at send time).
 * Event ids are the idempotency key here and on the server. Holds no Android types; the
 * Android side supplies the store and decides when to call [flush].
 */
class EventOutbox(
    private val store: OutboxStore,
    private val send: (CompanionEvent) -> SendResult,
    private val clock: () -> Long,
    private val policy: OutboxPolicy = OutboxPolicy(),
) {
    private val flushLock = Any()

    /** Queues [event] unless it is invalid or its id was already queued, delivered or dropped. */
    @Synchronized
    fun enqueue(event: CompanionEvent): Boolean {
        if (event.validate().isNotEmpty()) return false
        val state = store.load()
        if (event.id in state.doneIds || state.items.any { it.event.id == event.id }) return false
        val now = clock()
        val items = (state.items + OutboxItem(event, enqueuedAtMs = now, nextAttemptAtMs = now)).takeLast(policy.maxItems)
        store.save(state.copy(items = items))
        return true
    }

    /** Removes queued events matching [predicate] (used when a consent is turned off). */
    @Synchronized
    fun purge(predicate: (CompanionEvent) -> Boolean): Int {
        val state = store.load()
        val (gone, keep) = state.items.partition { predicate(it.event) }
        if (gone.isNotEmpty()) store.save(state.copy(items = keep, doneIds = remember(state.doneIds, gone.map { it.event.id })))
        return gone.size
    }

    @Synchronized
    fun pending(): List<OutboxItem> = store.load().items

    /** Sends every due event once. Blocking; call off the main thread. One flush runs at a time. */
    fun flush(): FlushReport = synchronized(flushLock) {
        val now = clock()
        var expired = 0
        val due = synchronized(this) {
            val state = store.load()
            val (old, keep) = state.items.partition { now - it.enqueuedAtMs > policy.maxAgeMs }
            expired = old.size
            if (old.isNotEmpty()) store.save(state.copy(items = keep, doneIds = remember(state.doneIds, old.map { it.event.id })))
            keep.filter { it.nextAttemptAtMs <= now }
        }
        var delivered = 0
        var dropped = 0
        for (item in due) {
            val result = runCatching { send(item.event) }.getOrDefault(SendResult.RETRY)
            synchronized(this) {
                val state = store.load()
                val current = state.items.firstOrNull { it.event.id == item.event.id } ?: return@synchronized
                val rest = state.items - current
                when (result) {
                    SendResult.RETRY -> {
                        val retried = current.copy(attempts = current.attempts + 1, nextAttemptAtMs = now + delayFor(current.attempts))
                        store.save(state.copy(items = state.items.map { if (it === current) retried else it }))
                    }
                    SendResult.DELIVERED, SendResult.DROP -> {
                        if (result == SendResult.DELIVERED) delivered++ else dropped++
                        store.save(OutboxState(rest, remember(state.doneIds, listOf(current.event.id))))
                    }
                }
            }
        }
        val left = pending()
        FlushReport(delivered, dropped, expired, left.size, left.minOfOrNull { it.nextAttemptAtMs })
    }

    private fun delayFor(previousAttempts: Int): Long {
        val shift = previousAttempts.coerceIn(0, 20)
        return (policy.baseDelayMs shl shift).coerceAtMost(policy.maxDelayMs)
    }

    private fun remember(done: List<String>, ids: List<String>) = (done + ids).takeLast(policy.doneIdsKept)
}

/**
 * Revoke hooks: turning a consent OFF deletes the queued events it covered, using the same
 * per-kind rule as [CompanionEventPoster.consentFor]. The poster re-checks consent at send time too.
 */
object OutboxConsent {
    fun bind(consent: ConsentStore, outbox: EventOutbox) {
        listOf(ConsentKey.SHARE_WITH_FAMILY, ConsentKey.EMERGENCY_SHARING).forEach { key ->
            consent.onRevoke(key) { outbox.purge { CompanionEventPoster.consentFor(it.kind) == key } }
        }
    }
}

/** JSON form of [OutboxState]; unreadable input or entries are dropped rather than crashing. */
object OutboxCodec {
    fun encode(state: OutboxState): String = JSONObject().apply {
        put("v", 1)
        put("items", JSONArray(state.items.map { item ->
            JSONObject().apply {
                put("event", item.event.toJson())
                put("enqueued_at_ms", item.enqueuedAtMs)
                put("attempts", item.attempts)
                put("next_attempt_at_ms", item.nextAttemptAtMs)
            }
        }))
        put("done_ids", JSONArray(state.doneIds))
    }.toString()

    fun decode(text: String?): OutboxState {
        if (text.isNullOrBlank()) return OutboxState()
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return OutboxState()
        val items = root.optJSONArray("items")?.let { a ->
            (0 until a.length()).mapNotNull { i -> runCatching { item(a.getJSONObject(i)) }.getOrNull() }
        }.orEmpty()
        val done = root.optJSONArray("done_ids")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        return OutboxState(items, done)
    }

    private fun item(o: JSONObject): OutboxItem {
        val e = o.getJSONObject("event")
        val p = e.getJSONObject("params")
        val params = p.keys().asSequence().associateWith { p.get(it) }
        val event = CompanionEvent(
            id = e.getString("id"),
            tsIso = e.getString("ts"),
            kind = e.getString("kind"),
            severity = e.getString("severity"),
            summaryKey = e.getString("summary_key"),
            params = params,
            familyVisible = e.getBoolean("family_visible"),
        )
        return OutboxItem(event, o.getLong("enqueued_at_ms"), o.getInt("attempts"), o.getLong("next_attempt_at_ms"))
    }
}
