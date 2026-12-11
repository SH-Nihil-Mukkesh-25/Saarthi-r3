package ai.saarthi.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsentStoreTest {

    private class MemoryStore : ConsentBackingStore {
        val values = mutableMapOf<String, String>()
        override fun read(key: String): String? = values[key]
        override fun write(key: String, value: String) {
            values[key] = value
        }
    }

    @Test
    fun everyConsentDefaultsOff() {
        val store = ConsentStore(MemoryStore(), clock = { 1L })
        ConsentKey.values().forEach { key ->
            assertFalse("${key.wire} must default OFF", store.isOn(key))
            assertNull(store.record(key))
        }
    }

    @Test
    fun settingRecordsTimestampAndSource() {
        val store = ConsentStore(MemoryStore(), clock = { 1_765_340_000_000L })
        val rec = store.set(ConsentKey.SCAM_READ_MESSAGES, on = true, source = ConsentSource.VOICE)
        assertTrue(store.isOn(ConsentKey.SCAM_READ_MESSAGES))
        assertEquals(1_765_340_000_000L, rec.atMs)
        assertEquals(ConsentSource.VOICE, store.record(ConsentKey.SCAM_READ_MESSAGES)?.source)
        assertFalse(store.isOn(ConsentKey.SHARE_WITH_FAMILY))
    }

    @Test
    fun revokeRunsHooksOnlyOnOnToOff() {
        val store = ConsentStore(MemoryStore(), clock = { 1L })
        var cleared = 0
        store.onRevoke(ConsentKey.SCAM_READ_MESSAGES) { cleared++ }
        store.set(ConsentKey.SCAM_READ_MESSAGES, on = false, source = ConsentSource.SETTINGS)
        assertEquals(0, cleared)
        store.set(ConsentKey.SCAM_READ_MESSAGES, on = true, source = ConsentSource.SETTINGS)
        store.set(ConsentKey.SCAM_READ_MESSAGES, on = false, source = ConsentSource.SETTINGS)
        assertEquals(1, cleared)
        assertFalse(store.isOn(ConsentKey.SCAM_READ_MESSAGES))
    }

    @Test
    fun aFailingHookDoesNotStopOtherHooksOrTheRevoke() {
        val store = ConsentStore(MemoryStore(), clock = { 1L })
        var second = false
        store.onRevoke(ConsentKey.MEMORY_SAVE) { error("boom") }
        store.onRevoke(ConsentKey.MEMORY_SAVE) { second = true }
        store.set(ConsentKey.MEMORY_SAVE, on = true, source = ConsentSource.SETTINGS)
        store.set(ConsentKey.MEMORY_SAVE, on = false, source = ConsentSource.SETTINGS)
        assertTrue(second)
        assertFalse(store.isOn(ConsentKey.MEMORY_SAVE))
    }

    @Test
    fun corruptStoredValueReadsAsOff() {
        val backing = MemoryStore().apply { values["scam_read_messages"] = "garbage" }
        assertFalse(ConsentStore(backing, clock = { 1L }).isOn(ConsentKey.SCAM_READ_MESSAGES))
    }

    @Test
    fun wireNamesMatchTheContract() {
        assertEquals(
            listOf(
                "scam_read_messages", "share_with_family", "emergency_sharing",
                "camera_reading", "medicine_from_family", "memory_save", "memory_family_share",
            ),
            ConsentKey.values().map { it.wire },
        )
        assertEquals(ConsentKey.CAMERA_READING, ConsentKey.fromWire("camera_reading"))
        assertNull(ConsentKey.fromWire("sms_access"))
    }
}
