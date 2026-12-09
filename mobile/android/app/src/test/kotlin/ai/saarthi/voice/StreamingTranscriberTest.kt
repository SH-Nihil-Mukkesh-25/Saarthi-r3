package ai.saarthi.voice

import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.TimeUnit

class StreamingTranscriberTest {
    private val server = MockWebServer()
    private val client = OkHttpClient.Builder().readTimeout(5, TimeUnit.SECONDS).build()

    @After
    fun tearDown() {
        server.shutdown()
    }

    /** Fake /v1/voice/listen: a partial per binary frame, final on "end" with all bytes counted. */
    private inner class FakeListen(private val turn: String, private val reply: String = "final") :
        WebSocketListener() {
        val frames: MutableList<Int> = Collections.synchronizedList(mutableListOf())

        override fun onOpen(webSocket: WebSocket, response: Response) {}

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            frames += bytes.size
            webSocket.send(JSONObject().put("type", "partial").put("text", "heard ${frames.size}").put("turn_id", turn).toString())
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (JSONObject(text).optString("type") != "end") return
            val total = frames.sum()
            val msg = if (reply == "final") {
                JSONObject().put("type", "final").put("text", "open whatsapp $total").put("language", "ta")
            } else {
                JSONObject().put("type", "error").put("code", "stt_unavailable")
            }
            webSocket.send(msg.put("turn_id", turn).toString())
        }
    }

    private fun endpoint() = NeuralVoicePlayer.Endpoint(server.url("/").toString().trimEnd('/'), "jwt-9")

    @Test
    fun streamsFramesIncludingPreRollAndReturnsFinal() {
        server.enqueue(MockResponse().withWebSocketUpgrade(FakeListen("turn-1")))
        server.start()
        val partials = Collections.synchronizedList(mutableListOf<String>())

        val st = StreamingTranscriber.open("ta", { partials += it }, endpoint(), client, "turn-1")!!
        repeat(3) { st.send(ByteArray(640)) } // likely before the socket opens: pre-roll
        Thread.sleep(200)
        st.send(ByteArray(640))
        val final = st.finish(3_000)

        assertEquals("open whatsapp 2560", final?.text)
        assertEquals("ta", final?.language)
        assertTrue(partials.isNotEmpty())
        val req = server.takeRequest()
        assertEquals("Bearer jwt-9", req.getHeader("Authorization"))
        assertEquals("/v1/voice/listen?language=ta&turn_id=turn-1", req.path)
    }

    @Test
    fun serverErrorMeansFallbackToUpload() {
        server.enqueue(MockResponse().withWebSocketUpgrade(FakeListen("t", reply = "error")))
        server.start()
        val st = StreamingTranscriber.open("en", {}, endpoint(), client, "t")!!
        st.send(ByteArray(640))
        assertNull(st.finish(3_000))
    }

    @Test
    fun answersForAnotherTurnAreIgnored() {
        server.enqueue(MockResponse().withWebSocketUpgrade(FakeListen("someone-else")))
        server.start()
        val st = StreamingTranscriber.open("en", {}, endpoint(), client, "mine")!!
        st.send(ByteArray(640))
        assertNull(st.finish(500))
    }

    @Test
    fun unreachableBackendMeansFallbackToUpload() {
        val dead = NeuralVoicePlayer.Endpoint("http://127.0.0.1:1", "jwt")
        val st = StreamingTranscriber.open("en", {}, dead, client, "t")!!
        st.send(ByteArray(640))
        assertNull(st.finish(3_000))
    }

    @Test
    fun noBackendMeansNoStreaming() {
        assertNull(StreamingTranscriber.open("en", {}, endpoint = null))
    }

    @Test
    fun listenUrlUsesWebSocketScheme() {
        assertEquals(
            "wss://api.test/v1/voice/listen?language=hi&turn_id=a+b",
            StreamingTranscriber.listenUrl("https://api.test/", "hi", "a b"),
        )
        assertEquals(
            "ws://10.0.2.2:8000/v1/voice/listen?language=en&turn_id=x",
            StreamingTranscriber.listenUrl("http://10.0.2.2:8000", "en", "x"),
        )
    }
}
