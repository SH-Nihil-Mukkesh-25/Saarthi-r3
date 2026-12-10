package ai.saarthi.voice

/**
 * In-memory LRU of neural-voice clips (raw 16 kHz mono PCM16), bounded by total bytes.
 * REPEAT and recently spoken steps replay instantly without a network call.
 * Keyed on everything that changes the sound: text, language and speech rate.
 */
class PcmClipCache(private val maxBytes: Int = DEFAULT_MAX_BYTES) {

    private val clips = object : LinkedHashMap<String, ByteArray>(16, 0.75f, true) {}
    private var totalBytes = 0

    @Synchronized
    fun get(key: String): ByteArray? = clips[key]

    @Synchronized
    fun put(key: String, pcm: ByteArray) {
        if (pcm.isEmpty() || pcm.size > maxBytes) return
        clips.remove(key)?.let { totalBytes -= it.size }
        clips[key] = pcm
        totalBytes += pcm.size
        val it = clips.entries.iterator()
        while (totalBytes > maxBytes && it.hasNext()) {
            val eldest = it.next()
            totalBytes -= eldest.value.size
            it.remove()
        }
    }

    @Synchronized
    fun sizeBytes(): Int = totalBytes

    companion object {
        /** About 4 minutes of speech at 32 KB/s. */
        const val DEFAULT_MAX_BYTES = 8 * 1024 * 1024

        /** A09: the son voice gets its own keys; the daughter voice keeps the keys it had before. */
        fun key(text: String, language: String, rate: Float, voice: String = NeuralVoicePlayer.DEFAULT_VOICE): String {
            val base = "$language|${"%.2f".format(java.util.Locale.ROOT, rate)}|${text.trim()}"
            return if (voice == NeuralVoicePlayer.DEFAULT_VOICE) base else "$voice|$base"
        }
    }
}
