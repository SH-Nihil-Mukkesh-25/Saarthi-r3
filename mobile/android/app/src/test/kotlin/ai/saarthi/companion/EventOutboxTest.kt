package ai.saarthi.companion

import ai.saarthi.companion.CompanionEventPoster.SendResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EventOutboxTest {

    private var now = 1_000_000L
    private val store = InMemoryOutboxStore()
    private val sent = mutableListOf<String>()
    private val replies = ArrayDeque<SendResult>()
    private var fallback = SendResult.DELIVERED

    private fun outbox(policy: OutboxPolicy = OutboxPolicy()) = EventOutbox(
        store = store,
        send = { e -> sent += e.id; replies.removeFirstOrNull() ?: fallback },
        clock = { now },
        policy = policy,
    )

    private fun ev(n: Int, kind: String = "dose_taken") = CompanionEvent(
        id = "00000000-0000-0000-0000-%012d".format(n),
        tsIso = "2026-12-10T08:00:00Z",
        kind = kind,
        severity = if (kind == "dose_taken") "info" else "high",
        summaryKey = if (kind == "red_flag") "redflag.raised" else "med.dose.taken",
        params = mapOf("dose_time" to "08:00"),
    )

    @Test
    fun deliversQueuedEventsOldestFirstAndEmptiesTheQueue() {
        val box = outbox()
        box.enqueue(ev(1)); box.enqueue(ev(2))
        val report = box.flush()
        assertEquals(listOf(ev(1).id, ev(2).id), sent)
        assertEquals(2, report.delivered)
        assertTrue(box.pending().isEmpty())
        assertNull(report.nextAttemptAtMs)
    }

    @Test
    fun sameIdIsQueuedOnceEvenAfterDelivery() {
        val box = outbox()
        assertTrue(box.enqueue(ev(1)))
        assertFalse(box.enqueue(ev(1)))
        box.flush()
        assertFalse(box.enqueue(ev(1)))
        box.flush()
        assertEquals(listOf(ev(1).id), sent)
    }

    @Test
    fun invalidEventsAreNeverQueued() {
        assertFalse(outbox().enqueue(ev(1).copy(params = mapOf("label" to "OTP 482913"))))
        assertTrue(store.load().items.isEmpty())
    }

    @Test
    fun retryBacksOffExponentiallyWithACap() {
        val box = outbox()
        fallback = SendResult.RETRY
        box.enqueue(ev(1))
        val delays = mutableListOf<Long>()
        repeat(9) {
            val next = box.flush().nextAttemptAtMs!!
            delays += next - now
            now = next
        }
        assertEquals(listOf(30_000L, 60_000L, 120_000L, 240_000L, 480_000L, 960_000L, 1_800_000L, 1_800_000L, 1_800_000L), delays)
        assertEquals(9, sent.size)
    }

    @Test
    fun notDueItemsAreNotSent() {
        val box = outbox()
        replies += SendResult.RETRY
        box.enqueue(ev(1))
        box.flush()
        now += 10_000L
        box.flush()
        assertEquals(1, sent.size)
        now += 20_000L
        box.flush()
        assertEquals(2, sent.size)
        assertTrue(box.pending().isEmpty())
    }

    @Test
    fun offlineQueueSurvivesProcessDeath() {
        fallback = SendResult.RETRY
        outbox().apply { enqueue(ev(1)); enqueue(ev(2)); flush() }
        fallback = SendResult.DELIVERED
        now += 31_000L
        val reborn = outbox()
        assertEquals(2, reborn.pending().size)
        assertEquals(2, reborn.flush().delivered)
        assertTrue(store.load().items.isEmpty())
    }

    @Test
    fun droppedEventsLeaveTheQueue() {
        val box = outbox()
        replies += SendResult.DROP
        box.enqueue(ev(1))
        assertEquals(1, box.flush().dropped)
        assertTrue(box.pending().isEmpty())
    }

    @Test
    fun eventsOlderThanMaxAgeAreDroppedUnsent() {
        val box = outbox()
        fallback = SendResult.RETRY
        box.enqueue(ev(1))
        box.flush()
        now += 7 * 24 * 3_600_000L + 1
        val report = box.flush()
        assertEquals(1, report.expired)
        assertEquals(1, sent.size)
        assertTrue(box.pending().isEmpty())
    }

    @Test
    fun capKeepsTheNewestItems() {
        val box = outbox(OutboxPolicy(maxItems = 3))
        (1..5).forEach { box.enqueue(ev(it)) }
        assertEquals(listOf(ev(3).id, ev(4).id, ev(5).id), box.pending().map { it.event.id })
    }

    @Test
    fun purgeRemovesMatchingItemsBeforeTheyLeave() {
        val box = outbox()
        box.enqueue(ev(1, "red_flag")); box.enqueue(ev(2))
        assertEquals(1, box.purge { it.kind == "red_flag" })
        box.flush()
        assertEquals(listOf(ev(2).id), sent)
    }

    @Test
    fun eventPurgedWhileASendIsInFlightIsNotRequeued() {
        lateinit var box: EventOutbox
        box = EventOutbox(
            store = store,
            send = { e -> sent += e.id; box.purge { true }; SendResult.RETRY },
            clock = { now },
        )
        box.enqueue(ev(1))
        box.flush()
        assertTrue(box.pending().isEmpty())
    }

    @Test
    fun codecRoundTripsTheQueue() {
        val box = outbox()
        fallback = SendResult.RETRY
        box.enqueue(ev(1).copy(params = mapOf("dose_time" to "08:00", "label" to "white tablet", "count" to 2, "consent_on" to true)))
        box.flush()
        val state = store.load()
        assertEquals(state, OutboxCodec.decode(OutboxCodec.encode(state)))
        assertEquals(OutboxState(), OutboxCodec.decode("{broken"))
    }
}
