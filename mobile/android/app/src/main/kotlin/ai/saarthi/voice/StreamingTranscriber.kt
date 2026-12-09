package ai.saarthi.voice

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * One listening turn streamed to `WS /v1/voice/listen` (Sarvam, ElevenLabs fallback):
 * mic frames go up as they are recorded, live captions come back via [onPartial].
 *
 * Frames recorded before the socket opens are kept and replayed on open (pre-roll), so the
 * first words are never lost. If streaming fails, [finish] returns null and the caller sends the
 * whole recorded clip to `/v1/voice/transcribe` instead.
 */
class StreamingTranscriber internal constructor(
    client: OkHttpClient,
    request: Request,
    private val turnId: String,
    private val onPartial: (String) -> Unit,
) : WebSocketListener() {

    data class Final(val text: String, val language: String?)

    private val lock = Any()
    private val pending = ArrayList<ByteArray>()
    private var pendingBytes = 0
    private var open = false
    private var endRequested = false
    @Volatile private var failed = false
    @Volatile private var result: Final? = null
    private val done = CountDownLatch(1)
    private val socket: WebSocket = client.newWebSocket(request, this)

    /** Queue or send one frame of 16 kHz mono PCM16. */
    fun send(pcm: ByteArray) {
        if (failed || pcm.isEmpty()) return
        synchronized(lock) {
            if (endRequested) return
            if (open) {
                socket.send(pcm.toByteString())
            } else if (pendingBytes + pcm.size <= MAX_PREROLL_BYTES) {
                pending += pcm.copyOf()
                pendingBytes += pcm.size
            }
        }
    }

    /** Tell the server the user stopped and wait for the final text; null on failure or timeout. */
    fun finish(timeoutMs: Long = FINAL_TIMEOUT_MS): Final? {
        synchronized(lock) {
            endRequested = true
            if (open) socket.send(END_MESSAGE)
        }
        val arrived = done.await(timeoutMs, TimeUnit.MILLISECONDS)
        socket.close(NORMAL_CLOSE, null)
        return if (arrived && !failed) result else null
    }

    fun cancel() {
        failed = true
        socket.cancel()
        done.countDown()
    }

    override fun onOpen(webSocket: WebSocket, response: Response) {
        synchronized(lock) {
            open = true
            pending.forEach { webSocket.send(it.toByteString()) }
            pending.clear()
            pendingBytes = 0
            if (endRequested) webSocket.send(END_MESSAGE)
        }
    }

    override fun onMessage(webSocket: WebSocket, text: String) {
        val msg = runCatching { JSONObject(text) }.getOrNull() ?: return
        if (msg.optString("turn_id") != turnId) return // an answer for an older turn
        when (msg.optString("type")) {
            "partial" -> msg.optString("text").takeIf { it.isNotBlank() }?.let(onPartial)
            "final" -> {
                result = Final(msg.optString("text"), msg.optString("language").ifBlank { null })
                done.countDown()
            }
            "error" -> {
                failed = true
                done.countDown()
            }
        }
    }

    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
        failed = true
        done.countDown()
    }

    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
        done.countDown()
    }

    companion object {
        const val FINAL_TIMEOUT_MS = 5_000L
        /** 10 s of audio: plenty for a slow connect, small enough for an old phone. */
        private const val MAX_PREROLL_BYTES = 16_000 * 2 * 10
        private const val NORMAL_CLOSE = 1000
        private const val END_MESSAGE = "{\"type\":\"end\"}"

        private val sharedClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(3, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .pingInterval(15, TimeUnit.SECONDS)
                .build()
        }

        /** Starts a turn, or returns null when the backend is unknown (caller records only). */
        fun open(
            language: String,
            onPartial: (String) -> Unit,
            endpoint: NeuralVoicePlayer.Endpoint? = NeuralVoicePlayer.configuredEndpoint(),
            client: OkHttpClient = sharedClient,
            turnId: String = UUID.randomUUID().toString(),
        ): StreamingTranscriber? {
            val target = endpoint ?: return null
            val request = Request.Builder()
                .url(listenUrl(target.baseUrl, language, turnId))
                .header("Authorization", "Bearer ${target.deviceJwt}")
                .build()
            return StreamingTranscriber(client, request, turnId, onPartial)
        }

        fun listenUrl(baseUrl: String, language: String, turnId: String): String {
            val base = baseUrl.trim().trimEnd('/')
            val ws = when {
                base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
                base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
                else -> base
            }
            val lang = URLEncoder.encode(language, "UTF-8")
            val turn = URLEncoder.encode(turnId, "UTF-8")
            return "$ws/v1/voice/listen?language=$lang&turn_id=$turn"
        }
    }
}
