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
    private const val MIN_RATE = 0.6f
    private const val MAX_RATE = 1.2f

    private const val PREFS = "saarthi_native_settings"
    private const val KEY_SMART_SIGHT = "smart_sight"
    private const val KEY_RATE = "speech_rate"
    private const val KEY_ORB = "orb_always_available"
    private const val KEY_NATURAL_VOICE = "natural_voice"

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

    fun naturalVoice(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_NATURAL_VOICE, DEFAULT_NATURAL_VOICE)

    fun orbAlwaysAvailable(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ORB, DEFAULT_ORB_ALWAYS_AVAILABLE)

    fun smartSight(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SMART_SIGHT, DEFAULT_SMART_SIGHT)

    fun speechRate(context: Context): Float =
        clampRate(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat(KEY_RATE, DEFAULT_RATE))
}
