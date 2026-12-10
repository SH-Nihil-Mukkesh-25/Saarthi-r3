package ai.saarthi.voice

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class PcmClipCacheTest {
    @Test
    fun keyIncludesLanguageAndRate() {
        val base = PcmClipCache.key("Tap", "en", 0.85f)
        assertTrue(base != PcmClipCache.key("Tap", "en", 0.7f))
        assertTrue(base != PcmClipCache.key("Tap", "hi", 0.85f))
        assertEquals(base, PcmClipCache.key("  Tap ", "en", 0.85f))
    }

    @Test
    fun evictsLeastRecentlyUsedPastByteLimit() {
        val cache = PcmClipCache(maxBytes = 10)
        cache.put("a", ByteArray(4))
        cache.put("b", ByteArray(4))
        assertNotNull(cache.get("a")) // a is now most recent
        cache.put("c", ByteArray(4))
        assertNull(cache.get("b"))
        assertNotNull(cache.get("a"))
        assertNotNull(cache.get("c"))
        assertEquals(8, cache.sizeBytes())
    }

    @Test
    fun ignoresEmptyAndOversizedClips() {
        val cache = PcmClipCache(maxBytes = 10)
        cache.put("empty", ByteArray(0))
        cache.put("huge", ByteArray(11))
        assertEquals(0, cache.sizeBytes())
    }
}

class NeuralVoicePlayerTest {
    private val endpoint = NeuralVoicePlayer.Endpoint("http://backend.test", "jwt-1")

    private class RecordingSink : NeuralVoicePlayer.PcmSink {
        val bytes = ByteArrayOutputStream()
        var finished = false
        override fun start() {}
        override fun write(pcm: ByteArray, length: Int) {
            assertEquals("writes stay sample aligned", 0, length % 2)
            bytes.write(pcm, 0, length)
        }
        override fun finish() { finished = true }
        override fun stop() {}
    }

    private class Events : NeuralVoicePlayer.Listener {
        val done = CountDownLatch(1)
        @Volatile var started = 0
        @Volatile var fallbacks = 0
        override fun onStart() { started++ }
        override fun onDone() { done.countDown() }
        override fun onFallback() { fallbacks++; done.countDown() }
        fun await() = assertTrue("listener not called", done.await(5, TimeUnit.SECONDS))
    }

    private fun client(handler: (Request) -> Response): OkHttpClient =
        OkHttpClient.Builder().addInterceptor(Interceptor { chain -> handler(chain.request()) }).build()

    private fun pcmResponse(req: Request, body: ByteArray, code: Int = 200): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("x")
            .body(body.toResponseBody("audio/L16".toMediaType()))
            .build()

    @Test
    fun streamsPcmPostsTheRightRequestAndCachesTheClip() {
        val seen = mutableListOf<Request>()
        val pcm = ByteArray(9001) { (it % 251).toByte() } // odd length: last byte dropped
        val sink = RecordingSink()
        val cache = PcmClipCache()
        val player = NeuralVoicePlayer(
            cache = cache,
            client = client { req -> seen += req; pcmResponse(req, pcm) },
            endpoint = { endpoint },
            sinkFactory = { sink },
        )
        val events = Events()

        assertTrue(player.play("Tap the green button", "ta", 0.85f, events))
        events.await()

        val req = seen.single()
        assertEquals("http://backend.test/v1/voice/tts/stream", req.url.toString())
        assertEquals("Bearer jwt-1", req.header("Authorization"))
        val body = JSONObject(Buffer().also { req.body!!.writeTo(it) }.readUtf8())
        assertEquals("Tap the green button", body.getString("text"))
        assertEquals("ta", body.getString("language"))
        assertEquals(0.85, body.getDouble("speech_rate"), 0.001)
        assertEquals(1, events.started)
        assertEquals(0, events.fallbacks)
        assertTrue(sink.finished)
        assertArrayEquals(pcm.copyOf(9000), sink.bytes.toByteArray())
        assertArrayEquals(pcm.copyOf(9000), cache.get(PcmClipCache.key("Tap the green button", "ta", 0.85f)))
    }

    @Test
    fun voiceIsSentAndCachedSeparately() {
        val seen = mutableListOf<Request>()
        val cache = PcmClipCache()
        val player = NeuralVoicePlayer(
            cache = cache,
            client = client { req -> seen += req; pcmResponse(req, ByteArray(8) { 3 }) },
            endpoint = { endpoint },
            sinkFactory = { RecordingSink() },
        )
        val events = Events()

        assertTrue(player.play("Hello", "en", 1f, events, voice = "son"))
        events.await()

        val body = JSONObject(Buffer().also { seen.single().body!!.writeTo(it) }.readUtf8())
        assertEquals("son", body.getString("voice"))
        assertNotNull(cache.get(PcmClipCache.key("Hello", "en", 1f, "son")))
        assertNull(cache.get(PcmClipCache.key("Hello", "en", 1f)))
    }

    @Test
    fun daughterVoiceKeepsTheOldCacheKey() {
        assertEquals(PcmClipCache.key("Hi", "en", 1f), PcmClipCache.key("Hi", "en", 1f, "daughter"))
    }

    @Test
    fun cachedClipPlaysWithoutNetworkOrBackend() {
        val cache = PcmClipCache().apply { put(PcmClipCache.key("Hi", "en", 1f), ByteArray(4) { 7 }) }
        val sink = RecordingSink()
        val player = NeuralVoicePlayer(
            cache = cache,
            client = client { error("no network expected") },
            endpoint = { null },
            sinkFactory = { sink },
        )
        val events = Events()
        assertTrue(player.play("Hi", "en", 1f, events))
        events.await()
        assertEquals(4, sink.bytes.size())
        assertEquals(0, events.fallbacks)
    }

    @Test
    fun serverErrorFallsBackToPhoneVoice() {
        val player = NeuralVoicePlayer(
            client = client { req -> pcmResponse(req, ByteArray(0), code = 503) },
            endpoint = { endpoint },
            sinkFactory = { RecordingSink() },
        )
        val events = Events()
        assertTrue(player.play("Hello", "en", 1f, events))
        events.await()
        assertEquals(1, events.fallbacks)
        assertEquals(0, events.started)
    }

    @Test
    fun slowFirstByteFallsBackOnce() {
        val player = NeuralVoicePlayer(
            client = client { req -> Thread.sleep(2_000); pcmResponse(req, ByteArray(100)) },
            endpoint = { endpoint },
            sinkFactory = { RecordingSink() },
            firstByteTimeoutMs = 100,
        )
        val events = Events()
        player.play("Hello", "en", 1f, events)
        events.await()
        Thread.sleep(300)
        assertEquals(1, events.fallbacks)
        assertEquals(0, events.started)
    }

    @Test
    fun nothingStartsWithoutBackendOrForLongText() {
        val player = NeuralVoicePlayer(endpoint = { null }, sinkFactory = { RecordingSink() })
        assertFalse(player.play("Hello", "en", 1f, Events()))
        val online = NeuralVoicePlayer(endpoint = { endpoint }, sinkFactory = { RecordingSink() })
        assertFalse(online.play("x".repeat(301), "en", 1f, Events()))
        assertFalse(online.play("   ", "en", 1f, Events()))
    }

    @Test
    fun languageForMapsLocales() {
        assertEquals("ta", NeuralVoicePlayer.languageFor(Locale("ta", "IN")))
        assertEquals("hi", NeuralVoicePlayer.languageFor(Locale("hi", "IN")))
        assertEquals("en", NeuralVoicePlayer.languageFor(Locale.ENGLISH))
    }
}
