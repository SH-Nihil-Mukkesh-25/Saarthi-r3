package ai.saarthi.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import ai.saarthi.net.BackendConfig
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Neural voice (Sarvam, ElevenLabs fallback) streamed from `POST /v1/voice/tts/stream` and played
 * as it arrives through an AudioTrack. Raw 16 kHz mono PCM16.
 *
 * - No first audio within [firstByteTimeoutMs] (or any error before audio): [Listener.onFallback],
 *   so the caller speaks the line with the phone voice instead. Elders never wait in silence.
 * - A failure after audio started just ends the line: switching voice mid-sentence is worse.
 * - Finished clips go to [cache] so REPEAT plays instantly and offline.
 */
class NeuralVoicePlayer(
    private val cache: PcmClipCache = PcmClipCache(),
    private val client: OkHttpClient = defaultClient,
    private val endpoint: () -> Endpoint? = ::configuredEndpoint,
    private val sinkFactory: () -> PcmSink = { AudioTrackSink() },
    private val firstByteTimeoutMs: Long = FIRST_BYTE_TIMEOUT_MS,
) {
    data class Endpoint(val baseUrl: String, val deviceJwt: String)

    interface Listener {
        fun onStart()
        fun onDone()
        fun onFallback()
    }

    /** Where PCM goes. AudioTrack on the phone; a recorder in tests. */
    interface PcmSink {
        fun start()
        fun write(pcm: ByteArray, length: Int)
        /** Block until everything written has been heard. */
        fun finish()
        fun stop()
    }

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "saarthi-neural-voice") }
    private val timer: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
    private val generation = AtomicInteger(0)
    @Volatile private var activeCall: Call? = null
    @Volatile private var activeSink: PcmSink? = null
    @Volatile var isPlaying: Boolean = false
        private set

    /** True when the backend URL and device token are known, so a neural line can be tried. */
    fun isAvailable(): Boolean = endpoint() != null

    /**
     * Start speaking [text]. Returns false (nothing started) when neural voice cannot be tried at all,
     * e.g. no backend yet or the line is too long; the caller then uses the phone voice directly.
     */
    fun play(
        text: String,
        language: String,
        rate: Float,
        listener: Listener,
        voice: String = DEFAULT_VOICE,
    ): Boolean {
        val clean = text.trim()
        if (clean.isEmpty() || clean.length > MAX_TEXT_CHARS) return false
        val spokenBy = if (voice in VOICES) voice else DEFAULT_VOICE
        val key = PcmClipCache.key(clean, language, rate, spokenBy)
        val cached = cache.get(key)
        val target = endpoint()
        if (cached == null && target == null) return false
        val gen = cancelCurrent()
        worker.execute {
            if (cached != null) playCached(gen, cached, listener)
            else streamLine(gen, target!!, Line(clean, language, rate, spokenBy), key, listener)
        }
        return true
    }

    fun stop() {
        cancelCurrent()
    }

    fun shutdown() {
        stop()
        worker.shutdownNow()
        timer.shutdownNow()
    }

    private fun cancelCurrent(): Int {
        val gen = generation.incrementAndGet()
        activeCall?.cancel()
        activeSink?.let { runCatching { it.stop() } }
        activeSink = null
        isPlaying = false
        return gen
    }

    private fun current(gen: Int) = generation.get() == gen

    private fun playCached(gen: Int, pcm: ByteArray, listener: Listener) {
        if (!current(gen)) return
        val sink = sinkFactory()
        activeSink = sink
        isPlaying = true
        listener.onStart()
        runCatching {
            sink.start()
            sink.write(pcm, pcm.size)
            if (current(gen)) sink.finish()
        }
        finishLine(gen, sink, listener)
    }

    /** One line to speak, as the backend needs it. */
    private data class Line(val text: String, val language: String, val rate: Float, val voice: String)

    private fun streamLine(
        gen: Int,
        target: Endpoint,
        line: Line,
        key: String,
        listener: Listener,
    ) {
        val call = client.newCall(buildRequest(target, line))
        activeCall = call
        // PENDING -> PLAYING (first audio) or PENDING -> GAVE_UP (timeout / error): exactly one wins.
        val state = AtomicInteger(PENDING)
        val fallbackOnce = {
            if (state.compareAndSet(PENDING, GAVE_UP) && current(gen)) listener.onFallback()
        }
        val watchdog = timer.schedule({
            if (state.get() == PENDING) {
                fallbackOnce()
                call.cancel()
            }
        }, firstByteTimeoutMs, TimeUnit.MILLISECONDS)

        var sink: PcmSink? = null
        try {
            call.execute().use { resp ->
                if (resp.code != 200) {
                    fallbackOnce()
                    return
                }
                val source = resp.body?.byteStream() ?: run { fallbackOnce(); return }
                val whole = ByteArrayOutputStream()
                val buf = ByteArray(READ_CHUNK)
                var carry = -1 // odd byte held back so writes stay sample aligned
                while (current(gen)) {
                    val n = source.read(buf, if (carry >= 0) 1 else 0, buf.size - 1)
                    if (n < 0) break
                    var len = n
                    if (carry >= 0) {
                        buf[0] = carry.toByte()
                        len += 1
                        carry = -1
                    }
                    if (len % 2 == 1) {
                        carry = buf[len - 1].toInt() and 0xFF
                        len -= 1
                    }
                    if (len == 0) continue
                    if (sink == null) {
                        if (!state.compareAndSet(PENDING, PLAYING)) return
                        sink = sinkFactory().also { it.start() }
                        activeSink = sink
                        isPlaying = true
                        listener.onStart()
                    }
                    sink.write(buf, len)
                    whole.write(buf, 0, len)
                }
                if (sink == null) {
                    fallbackOnce()
                    return
                }
                if (current(gen)) {
                    sink.finish()
                    cache.put(key, whole.toByteArray())
                }
            }
        } catch (_: IOException) {
            if (sink == null) fallbackOnce()
        } catch (_: RuntimeException) {
            if (sink == null) fallbackOnce()
        } finally {
            watchdog.cancel(false)
            if (activeCall === call) activeCall = null
            sink?.let { finishLine(gen, it, listener) }
        }
    }

    private fun finishLine(gen: Int, sink: PcmSink, listener: Listener) {
        runCatching { sink.stop() }
        if (activeSink === sink) activeSink = null
        if (current(gen)) {
            isPlaying = false
            listener.onDone()
        }
    }

    private fun buildRequest(target: Endpoint, line: Line): Request {
        val body = JSONObject()
            .put("text", line.text)
            .put("language", line.language)
            .put("speech_rate", line.rate.toDouble().coerceIn(0.5, 1.5))
            .put("voice", line.voice)
            .toString()
            .toRequestBody(JSON)
        return Request.Builder()
            .url("${target.baseUrl}/v1/voice/tts/stream")
            .header("Authorization", "Bearer ${target.deviceJwt}")
            .post(body)
            .build()
    }

    /** Streams PCM to the speaker with accessibility usage, so it ducks music but is not muted. */
    class AudioTrackSink : PcmSink {
        private var track: AudioTrack? = null
        private var framesWritten = 0L

        override fun start() {
            val minBuf = AudioTrack.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
            )
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build(),
                )
                .setBufferSizeInBytes(maxOf(minBuf, SAMPLE_RATE / 2)) // >= 250 ms
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
                .also { it.play() }
            framesWritten = 0
        }

        override fun write(pcm: ByteArray, length: Int) {
            val t = track ?: return
            var off = 0
            while (off < length) {
                val n = t.write(pcm, off, length - off)
                if (n <= 0) return
                off += n
            }
            framesWritten += length / 2
        }

        override fun finish() {
            val t = track ?: return
            val deadline = System.currentTimeMillis() + framesWritten * 1000 / SAMPLE_RATE + 1000
            while (track === t && System.currentTimeMillis() < deadline &&
                (t.playbackHeadPosition.toLong() and 0xFFFFFFFFL) < framesWritten
            ) {
                Thread.sleep(20)
            }
        }

        override fun stop() {
            val t = track ?: return
            track = null
            runCatching { t.pause(); t.flush(); t.stop() }
            t.release()
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FIRST_BYTE_TIMEOUT_MS = 1_200L
        const val MAX_TEXT_CHARS = 300
        /** A09: Saarthi's voice, the elder's choice in Settings. Daughter is the voice shipped before. */
        const val DEFAULT_VOICE = "daughter"
        val VOICES = setOf("daughter", "son")
        private const val READ_CHUNK = 4096
        private const val PENDING = 0
        private const val PLAYING = 1
        private const val GAVE_UP = 2
        private val JSON = "application/json".toMediaType()

        private val defaultClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(3, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .build()
        }

        fun configuredEndpoint(): Endpoint? {
            val url = BackendConfig.baseUrl ?: return null
            val jwt = BackendConfig.deviceJwt ?: return null
            return Endpoint(url, jwt)
        }

        /** Backend language code for a speaking locale (the backend also checks the script). */
        fun languageFor(locale: java.util.Locale): String = when (locale.language) {
            "ta" -> "ta"
            "hi" -> "hi"
            else -> "en"
        }
    }
}
