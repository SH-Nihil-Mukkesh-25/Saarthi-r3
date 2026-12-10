package ai.saarthi.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * TtsSpeaker (P9, 02 §9) — speaks guidance in en-IN / ta-IN / hi-IN.
 * - Natural voice first (Sarvam / ElevenLabs via [NeuralVoicePlayer]) when online and enabled;
 *   the pre-warmed Android TextToSpeech takes the line if no audio arrives within 1.2 s or offline.
 * - Default rate 0.85f (SLOWER -0.1f down to 0.6f)
 * - AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK so background media ducks without stopping
 * - Sentence chunking (<= 2 sentences per utterance)
 * - Replay cache for instant REPEAT without backend call
 */
class TtsSpeaker(
    private val context: Context,
    private val neural: NeuralVoicePlayer = NeuralVoicePlayer(
        cache = sharedClipCache,
        endpoint = {
            if (OfflinePromptPlayer.isOnline(context)) NeuralVoicePlayer.configuredEndpoint() else null
        },
    ),
    private val bargeIn: BargeInMonitor = BargeInMonitor(context),
    // Last, so callers can pass it as a trailing lambda.
    private val isListeningCheck: () -> Boolean = { ListeningState.active },
) {

    private var tts: TextToSpeech? = null
    private var ready = false
    /** U16: starts from the user's saved speech rate (Settings). */
    private var speechRate = ai.saarthi.settings.NativeSettings.speechRate(context)
    private var lastSpokenText: String? = null
    private var lastLocale: Locale = Locale("ta", "IN")
    private var pendingText: String? = null
    private var pendingLocale: Locale = lastLocale
    var onSpeakingStateChanged: ((Boolean) -> Unit)? = null

    /**
     * A07: while Saarthi speaks and "Stop when I speak" is on, the user's voice stops the line.
     * Off (the default): the mic is never opened here.
     */
    private fun speakingChanged(speaking: Boolean) {
        if (speaking && ai.saarthi.settings.NativeSettings.stopWhenISpeak(context)) {
            bargeIn.start { stop() }
        } else if (!speaking) {
            bargeIn.stop()
        }
        onSpeakingStateChanged?.invoke(speaking)
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    fun init(onReady: (Boolean) -> Unit = {}) {
        tts = TextToSpeech(context) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                tts?.setSpeechRate(speechRate)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        speakingChanged(true)
                    }
                    override fun onDone(utteranceId: String?) {
                        abandonFocus()
                        speakingChanged(false)
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        abandonFocus()
                        speakingChanged(false)
                    }
                })
                val queued = pendingText
                val queuedLocale = pendingLocale
                pendingText = null
                if (!queued.isNullOrBlank()) {
                    speak(queued, queuedLocale)
                }
            }
            onReady(ready)
        }
    }

    fun isLocaleAvailable(locale: Locale): Boolean {
        val res = tts?.isLanguageAvailable(locale) ?: TextToSpeech.LANG_MISSING_DATA
        return res >= TextToSpeech.LANG_AVAILABLE
    }

    fun isTamilAvailable(): Boolean = isLocaleAvailable(Locale("ta", "IN"))

    fun isHindiAvailable(): Boolean = isLocaleAvailable(Locale("hi", "IN"))

    fun speak(text: String, locale: Locale = lastLocale) {
        if (text.isBlank()) return
        lastSpokenText = text
        lastLocale = locale
        if (isListeningCheck()) return

        tts?.stop()
        if (ai.saarthi.settings.NativeSettings.naturalVoice(context) && speakNeural(text, locale)) {
            return
        }
        neural.stop()
        speakViaAndroidTts(text, locale)
    }

    /** True when the natural voice took the line (it may still hand it back via onFallback). */
    private fun speakNeural(text: String, locale: Locale): Boolean {
        val language = NeuralVoicePlayer.languageFor(IndianLanguageScript.safeTtsLocale(text, locale))
        val voice = ai.saarthi.settings.NativeSettings.voice(context)
        return neural.play(text, language, speechRate, voice = voice, listener = object : NeuralVoicePlayer.Listener {
            override fun onStart() {
                requestDuckFocus()
                speakingChanged(true)
            }

            override fun onDone() {
                abandonFocus()
                speakingChanged(false)
            }

            override fun onFallback() {
                mainHandler.post {
                    if (lastSpokenText == text && !isListeningCheck()) speakViaAndroidTts(text, locale)
                }
            }
        })
    }

    private fun speakViaAndroidTts(text: String, locale: Locale) {
        if (!ready) {
            pendingText = text
            pendingLocale = locale
            return
        }
        val scriptSafeLocale = IndianLanguageScript.safeTtsLocale(text, locale)
        val targetLocale = when {
            isLocaleAvailable(scriptSafeLocale) -> scriptSafeLocale
            scriptSafeLocale.language == "en" -> Locale.ENGLISH
            else -> Locale("en", "IN")
        }
        tts?.language = targetLocale
        tts?.setSpeechRate(speechRate)
        requestDuckFocus()

        val chunks = chunkSentences(
            IndianLanguageScript.formatForTts(text, targetLocale),
            maxSentences = 2,
        )
        chunks.forEachIndexed { idx, chunk ->
            val mode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            tts?.speak(chunk, mode, null, "saarthi_$idx")
        }
    }

    /** True while Android TTS or cached audio is still playing. */
    fun isSpeaking(): Boolean =
        tts?.isSpeaking == true || neural.isPlaying || pendingText != null

    fun repeat() {
        lastSpokenText?.let { speak(it, lastLocale) }
    }

    /** U16: apply a new rate chosen in Settings. */
    fun setRate(rate: Float) {
        speechRate = ai.saarthi.settings.NativeSettings.clampRate(rate)
        tts?.setSpeechRate(speechRate)
    }

    fun slower() {
        speechRate = maxOf(0.6f, speechRate - 0.1f)
        repeat()
    }

    fun stop() {
        pendingText = null
        neural.stop()
        tts?.stop()
        abandonFocus()
        speakingChanged(false)
    }

    fun shutdown() {
        stop()
        neural.shutdown()
        tts?.shutdown()
    }

    private fun chunkSentences(text: String, maxSentences: Int): List<String> {
        val sentences = text.split(Regex("(?<=[.!?])\\s+")).filter { it.isNotBlank() }
        return if (sentences.size <= maxSentences) listOf(text)
        else sentences.chunked(maxSentences).map { it.joinToString(" ") }
    }

    private fun requestDuckFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .build()
            focusRequest = req
            audioManager.requestAudioFocus(req)
        }
    }

    companion object {
        /** One clip cache for every speaker (service, overlay, app), so REPEAT works across them. */
        val sharedClipCache = PcmClipCache()
    }

    private fun abandonFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        }
    }
}
