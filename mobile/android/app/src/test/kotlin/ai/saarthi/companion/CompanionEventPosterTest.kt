package ai.saarthi.companion

import ai.saarthi.companion.CompanionEventPoster.SendResult
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class CompanionEventPosterTest {

    private lateinit var server: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(2, TimeUnit.SECONDS).build()
    private var share = true
    private var emergency = false
    private var base: String? = null
    private var jwt: String? = "jwt-1"
    private var familyId: String? = "fam-1"

    private val link = object : FamilyLink {
        override fun familyId() = familyId
        override fun familyName(): String? = null
        override fun familyPhone(): String? = null
    }

    private val dose = CompanionEvent(
        id = "00000000-0000-0000-0000-000000000001",
        tsIso = "2026-12-10T08:00:00Z",
        kind = "dose_taken",
        severity = "info",
        summaryKey = "med.dose.taken",
        params = mapOf("dose_time" to "08:00"),
    )
    private val redFlag = dose.copy(
        id = "00000000-0000-0000-0000-000000000002",
        kind = "red_flag",
        severity = "high",
        summaryKey = "redflag.raised",
        params = emptyMap(),
    )

    private fun poster() = CompanionEventPoster({ base }, { jwt }, link, { share }, http, emergencySharingOn = { emergency })

    @Before fun start() {
        server = MockWebServer().apply { start() }
        base = server.url("/").toString()
    }

    @After fun stop() { server.shutdown() }

    @Test
    fun deliveredOn2xxIncludingConsentOff202() {
        server.enqueue(MockResponse().setResponseCode(201))
        server.enqueue(MockResponse().setResponseCode(202))
        assertEquals(SendResult.DELIVERED, poster().send(dose))
        assertEquals(SendResult.DELIVERED, poster().send(dose))
        val request = server.takeRequest()
        assertEquals("/v1/family/fam-1/events", request.path)
        assertEquals("Bearer jwt-1", request.getHeader("Authorization"))
    }

    @Test
    fun retryOnServerErrorsTimeoutsAuthAndMissingConfig() {
        listOf(500, 503, 429, 408, 401).forEach { code ->
            server.enqueue(MockResponse().setResponseCode(code))
            assertEquals("HTTP $code", SendResult.RETRY, poster().send(dose))
        }
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        assertEquals(SendResult.RETRY, poster().send(dose))
        base = null
        assertEquals(SendResult.RETRY, poster().send(dose))
        base = server.url("/").toString()
        jwt = null
        assertEquals(SendResult.RETRY, poster().send(dose))
    }

    @Test
    fun dropOnRejectionsInvalidEventsAndNoFamily() {
        listOf(400, 403, 404, 422).forEach { code ->
            server.enqueue(MockResponse().setResponseCode(code))
            assertEquals("HTTP $code", SendResult.DROP, poster().send(dose))
        }
        assertEquals(SendResult.DROP, poster().send(dose.copy(params = mapOf("label" to "OTP 482913"))))
        familyId = null
        assertEquals(SendResult.DROP, poster().send(dose))
        assertEquals(4, server.requestCount)
    }

    @Test
    fun ordinaryEventsFollowShareWithFamily() {
        share = false
        emergency = true
        assertEquals(SendResult.DROP, poster().send(dose))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun redFlagFollowsEmergencySharingOnly() {
        share = false
        emergency = true
        server.enqueue(MockResponse().setResponseCode(201))
        assertEquals(SendResult.DELIVERED, poster().send(redFlag))

        share = true
        emergency = false
        assertEquals(SendResult.DROP, poster().send(redFlag))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun postStaysABooleanForExistingCallers() {
        server.enqueue(MockResponse().setResponseCode(201))
        assertTrue(poster().post(dose))
        server.enqueue(MockResponse().setResponseCode(500))
        assertFalse(poster().post(dose))
    }

    @Test
    fun consentKeyPerKind() {
        assertEquals(ConsentKey.EMERGENCY_SHARING, CompanionEventPoster.consentFor("red_flag"))
        assertEquals(ConsentKey.SHARE_WITH_FAMILY, CompanionEventPoster.consentFor("missed_dose"))
    }
}
