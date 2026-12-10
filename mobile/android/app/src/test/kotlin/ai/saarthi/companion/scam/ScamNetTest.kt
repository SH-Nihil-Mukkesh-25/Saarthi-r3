package ai.saarthi.companion.scam

import ai.saarthi.companion.CompanionEvent
import ai.saarthi.companion.CompanionEventPoster
import ai.saarthi.companion.FamilyLink
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class ScamNetTest {

    private lateinit var server: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(1, TimeUnit.SECONDS).build()
    private fun base() = server.url("/").toString().trimEnd('/')

    @Before fun start() { server = MockWebServer().apply { start() } }
    @After fun stop() { server.shutdown() }

    private fun client() = ScamCheckClient(baseUrl = { base() }, jwt = { "jwt-1" }, http = http)

    @Test
    fun tier2SendsRedactedTextAndParsesTheVerdict() {
        server.enqueue(MockResponse().setBody("""{"scam_type":"kyc","confidence":0.82,"tier":"llm","fallback":null}"""))
        val r = client().check(CompanionRedactedText.from("KYC expired, OTP 482913"), MessageSource.SMS, 0.4, "ta_mixed")!!
        assertEquals(ScamType.KYC, r.scamType)
        assertEquals(0.82, r.confidence, 1e-9)
        assertNull(r.fallback)
        val req = server.takeRequest()
        assertEquals("/v1/scam/check", req.path)
        assertEquals("Bearer jwt-1", req.getHeader("Authorization"))
        val body = JSONObject(req.body.readUtf8())
        assertFalse(body.getString("redacted_text").contains("482913"))
        assertEquals("sms", body.getString("source"))
        assertEquals("ta", body.getString("lang"))
        assertEquals(0.4, body.getDouble("tier1_score"), 1e-9)
    }

    @Test
    fun tier2FallbackAndCleanVerdicts() {
        server.enqueue(MockResponse().setBody("""{"scam_type":null,"confidence":0.0,"tier":"fallback","fallback":"cap"}"""))
        assertEquals("cap", client().check(CompanionRedactedText.from("x"), MessageSource.SHARE, 0.3, "en")!!.fallback)
        server.enqueue(MockResponse().setBody("""{"scam_type":null,"confidence":0.7,"tier":"llm","fallback":null}"""))
        val clean = client().check(CompanionRedactedText.from("x"), MessageSource.SHARE, 0.3, "en")!!
        assertNull(clean.scamType)
        assertNull(clean.fallback)
    }

    @Test
    fun tier2ReturnsNullOnErrorsTimeoutsAndNoBackend() {
        server.enqueue(MockResponse().setResponseCode(500))
        assertNull(client().check(CompanionRedactedText.from("x"), MessageSource.SMS, 0.3, "en"))
        server.enqueue(MockResponse().setBody("not json"))
        assertNull(client().check(CompanionRedactedText.from("x"), MessageSource.SMS, 0.3, "en"))
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        assertNull(client().check(CompanionRedactedText.from("x"), MessageSource.SMS, 0.3, "en"))
        assertNull(ScamCheckClient({ null }, { null }, http).check(CompanionRedactedText.from("x"), MessageSource.SMS, 0.3, "en"))
    }

    private class MemLink(var id: String?) : FamilyLink {
        override fun familyId() = id
        override fun familyName(): String? = null
        override fun familyPhone(): String? = null
    }

    private val event = CompanionEvent.scam("kyc", false, "sms", "123e4567-e89b-12d3-a456-426614174000", "2026-12-10T09:30:00Z")

    @Test
    fun eventPosterPostsOnlyWithConsentAndPairing() {
        var share = false
        val link = MemLink(null)
        val poster = CompanionEventPoster({ base() }, { "jwt-1" }, link, { share }, http)
        assertFalse(poster.post(event))
        share = true
        assertFalse(poster.post(event))
        link.id = "fam-1"
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"stored":true}"""))
        assertTrue(poster.post(event))
        val req = server.takeRequest()
        assertEquals("/v1/family/fam-1/events", req.path)
        assertEquals("Bearer jwt-1", req.getHeader("Authorization"))
        val body = JSONObject(req.body.readUtf8())
        assertTrue(body.get("params") is JSONObject)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun eventPosterDropsInvalidEventsBeforeSending() {
        val poster = CompanionEventPoster({ base() }, { "jwt-1" }, MemLink("fam-1"), { true }, http)
        assertFalse(poster.post(event.copy(params = mapOf("label" to "OTP 482913"))))
        assertEquals(0, server.requestCount)
    }
}
