package ai.saarthi.companion

import ai.saarthi.companion.CompanionEventPoster.SendResult
import org.junit.Assert.assertEquals
import org.junit.Test

/** Revoking a consent must stop the events it covers, even those already queued offline. */
class OutboxConsentTest {

    private class MemoryStore : ConsentBackingStore {
        val values = mutableMapOf<String, String>()
        override fun read(key: String): String? = values[key]
        override fun write(key: String, value: String) { values[key] = value }
    }

    private val consent = ConsentStore(MemoryStore(), clock = { 1L })
    private val outbox = EventOutbox(InMemoryOutboxStore(), send = { SendResult.RETRY }, clock = { 0L })

    private fun ev(n: Int, kind: String) = CompanionEvent(
        id = "00000000-0000-0000-0000-%012d".format(n),
        tsIso = "2026-12-10T08:00:00Z",
        kind = kind,
        severity = "high",
        summaryKey = if (kind == "red_flag") "redflag.raised" else "med.dose.missed",
    )

    init {
        consent.set(ConsentKey.SHARE_WITH_FAMILY, true, ConsentSource.SETTINGS)
        consent.set(ConsentKey.EMERGENCY_SHARING, true, ConsentSource.SETTINGS)
        OutboxConsent.bind(consent, outbox)
        outbox.enqueue(ev(1, "red_flag"))
        outbox.enqueue(ev(2, "missed_dose"))
    }

    @Test
    fun emergencySharingOffPurgesQueuedRedFlagsOnly() {
        consent.set(ConsentKey.EMERGENCY_SHARING, false, ConsentSource.SETTINGS)
        assertEquals(listOf("missed_dose"), outbox.pending().map { it.event.kind })
    }

    @Test
    fun shareWithFamilyOffPurgesEverythingButRedFlags() {
        consent.set(ConsentKey.SHARE_WITH_FAMILY, false, ConsentSource.SETTINGS)
        assertEquals(listOf("red_flag"), outbox.pending().map { it.event.kind })
    }

    @Test
    fun aPurgedEventIsNotQueuedAgainAfterConsentReturns() {
        consent.set(ConsentKey.EMERGENCY_SHARING, false, ConsentSource.SETTINGS)
        consent.set(ConsentKey.EMERGENCY_SHARING, true, ConsentSource.SETTINGS)
        outbox.enqueue(ev(1, "red_flag"))
        assertEquals(listOf("missed_dose"), outbox.pending().map { it.event.kind })
    }
}
