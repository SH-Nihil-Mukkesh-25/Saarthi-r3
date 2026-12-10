package ai.saarthi.settings

import android.content.Context

/**
 * U16 — the settings native guidance needs, saved by Flutter through `applySettings`, so they also
 * hold when the accessibility service starts before the app UI. Smart sight (visual fallback)
 * defaults OFF and is a separate consent.
 */
object NativeSettings {
    const val DEFAULT_RATE = 0.85f
    const val DEFAULT_SMART_SIGHT = false
    const val DEFAULT_ORB_ALWAYS_AVAILABLE = false
    /** Natural (Sarvam / ElevenLabs) voice when online; the phone voice is always the offline fallback. */
    const val DEFAULT_NATURAL_VOICE = true
    const val DEFAULT_OCR_WIFI_ONLY = true
    private const val MIN_RATE = 0.6f
    private const val MAX_RATE = 1.2f

    private const val PREFS = "saarthi_native_settings"
    private const val KEY_SMART_SIGHT = "smart_sight"
    private const val KEY_RATE = "speech_rate"
    private const val KEY_ORB = "orb_always_available"
    private const val KEY_NATURAL_VOICE = "natural_voice"
    private const val KEY_OCR_WIFI_ONLY = "ocr_wifi_only"
    private const val KEY_VOICE = "voice"
    private const val KEY_STOP_WHEN_I_SPEAK = "stop_when_i_speak"
    /** A07 barge-in ships OFF until a device run shows no false stops. */
    const val DEFAULT_STOP_WHEN_I_SPEAK = false

    fun clampRate(rate: Float): Float = if (rate.isNaN()) DEFAULT_RATE else rate.coerceIn(MIN_RATE, MAX_RATE)

    fun save(context: Context, smartSight: Boolean, speechRate: Float) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_SMART_SIGHT, smartSight)
            .putFloat(KEY_RATE, clampRate(speechRate))
            .apply()
    }

    /** U17: show the Saarthi bubble in other apps even when no guide is running. Off by default. */
    fun saveOrbAlwaysAvailable(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ORB, on).apply()
    }

    fun saveNaturalVoice(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_NATURAL_VOICE, on).apply()
    }

    /** A09: "daughter" or "son"; anything else is saved as the default. */
    fun saveVoice(context: Context, voice: String) {
        val v = if (voice in ai.saarthi.voice.NeuralVoicePlayer.VOICES) voice else ai.saarthi.voice.NeuralVoicePlayer.DEFAULT_VOICE
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_VOICE, v).apply()
    }

    fun voice(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_VOICE, null) ?: ai.saarthi.voice.NeuralVoicePlayer.DEFAULT_VOICE

    fun saveStopWhenISpeak(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_STOP_WHEN_I_SPEAK, on).apply()
    }

    fun stopWhenISpeak(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_STOP_WHEN_I_SPEAK, DEFAULT_STOP_WHEN_I_SPEAK)

    fun naturalVoice(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_NATURAL_VOICE, DEFAULT_NATURAL_VOICE)

    fun orbAlwaysAvailable(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ORB, DEFAULT_ORB_ALWAYS_AVAILABLE)

    fun smartSight(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SMART_SIGHT, DEFAULT_SMART_SIGHT)

    // ---- Visual intelligence Phase 3: Cloud Vision consent (separate from Smart sight; OFF by default) ----
    private const val KEY_CLOUD_VISION = "cloud_vision_consent"
    private const val KEY_CLOUD_VISION_VERSION = "cloud_vision_disclosure_version"
    private const val KEY_CLOUD_VISION_SERVER = "cloud_vision_server_enabled"

    data class CloudVisionConsent(val granted: Boolean, val disclosureVersion: String?, val serverEnabled: Boolean)

    fun saveCloudVisionConsent(context: Context, granted: Boolean, disclosureVersion: String?, serverEnabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_CLOUD_VISION, granted && !disclosureVersion.isNullOrBlank())
            .putString(KEY_CLOUD_VISION_VERSION, if (granted) disclosureVersion else null)
            .putBoolean(KEY_CLOUD_VISION_SERVER, serverEnabled)
            .apply()
    }

    fun cloudVisionConsent(context: Context): CloudVisionConsent {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return CloudVisionConsent(
            granted = p.getBoolean(KEY_CLOUD_VISION, false),
            disclosureVersion = p.getString(KEY_CLOUD_VISION_VERSION, null),
            serverEnabled = p.getBoolean(KEY_CLOUD_VISION_SERVER, false),
        )
    }

    fun speechRate(context: Context): Float =
        clampRate(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat(KEY_RATE, DEFAULT_RATE))

    fun saveOcrWifiOnly(context: Context, wifiOnly: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_OCR_WIFI_ONLY, wifiOnly).apply()
    }

    fun ocrWifiOnly(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_OCR_WIFI_ONLY, DEFAULT_OCR_WIFI_ONLY)
}
