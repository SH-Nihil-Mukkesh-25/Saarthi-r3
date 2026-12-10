package ai.saarthi.companion

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionEventTest {

    private fun ev(params: Map<String, Any>, kind: String = "scam_flagged", key: String = "scam.flagged.kyc") =
        CompanionEvent(
            id = "123e4567-e89b-12d3-a456-426614174000",
            tsIso = "2026-12-10T09:30:00Z",
            kind = kind,
            severity = "warn",
            summaryKey = key,
            params = params,
        )

    @Test
    fun validEventHasNoErrorsAndParamsSerialiseAsANestedObject() {
        val e = ev(mapOf("scam_type" to "kyc", "source" to "sms", "count" to 1))
        assertEquals(emptyList<String>(), e.validate())
        val json = JSONObject(e.toJson().toString())
        // Contract: a nested field must arrive as an object, never as a JSON string.
        assertTrue(json.get("params") is JSONObject)
        assertEquals("kyc", json.getJSONObject("params").getString("scam_type"))
        assertEquals(true, json.getBoolean("family_visible"))
    }

    @Test
    fun rejectsFreeTextUnknownKeysAndSensitiveValues() {
        listOf(
            mapOf("message" to "share your otp"),
            mapOf("label" to "OTP 482913"),
            mapOf("label" to "ABCDE1234F"),
            mapOf("scam_type" to "other"),
            mapOf("count" to "1"),
        ).forEach { p -> assertTrue(p.toString(), ev(p).validate().isNotEmpty()) }
        assertTrue(ev(emptyMap(), kind = "free_text").validate().isNotEmpty())
        assertTrue(ev(emptyMap(), key = "Your OTP is 1234").validate().isNotEmpty())
    }

    @Test
    fun scamEventFactory() {
        val high = CompanionEvent.scam(
            typeWire = "digital_arrest", high = true, sourceWire = "call",
            id = "123e4567-e89b-12d3-a456-426614174001", tsIso = "2026-12-10T09:31:00Z",
        )
        assertEquals("scam_high", high.kind)
        assertEquals("high", high.severity)
        assertEquals("scam.high.digital_arrest", high.summaryKey)
        assertEquals(emptyList<String>(), high.validate())
        val generic = CompanionEvent.scam(null, false, "share", "123e4567-e89b-12d3-a456-426614174002", "2026-12-10T09:32:00Z")
        assertEquals("scam.flagged.generic", generic.summaryKey)
        assertEquals(emptyList<String>(), generic.validate())
    }

    @Test
    fun skillIdAcceptsDottedCurriculumIdsOnly() {
        assertEquals(emptyList<String>(), ev(mapOf("skill_id" to "wa.video_call"), kind = "task_done", key = "family.task.done").validate())
        listOf("Wa.video", "wa..x", "wa.video call", "a.b.c.d").forEach { id ->
            assertTrue(id, ev(mapOf("skill_id" to id), kind = "task_done", key = "family.task.done").validate().isNotEmpty())
        }
    }

    @Test
    fun doseTimeIsHhmmOnlyAsOnTheServer() {
        listOf("08:00", "23:59", "00:00").forEach { t ->
            assertEquals(t, emptyList<String>(), ev(mapOf("dose_time" to t), kind = "missed_dose", key = "med.dose.missed").validate())
        }
        listOf<Any>("8:00", "24:00", "08:60", "08:00 BP", 800, "").forEach { t ->
            assertTrue(t.toString(), ev(mapOf("dose_time" to t), kind = "missed_dose", key = "med.dose.missed").validate().isNotEmpty())
        }
    }
}