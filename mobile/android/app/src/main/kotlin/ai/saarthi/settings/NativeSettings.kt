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
    private const val MIN_RATE = 0.6f
    private const val MAX_RATE = 1.2f

    private const val PREFS = "saarthi_native_settings"
    private const val KEY_SMART_SIGHT = "smart_sight"
    private const val KEY_RATE = "speech_rate"

    fun clampRate(rate: Float): Float = if (rate.isNaN()) DEFAULT_RATE else rate.coerceIn(MIN_RATE, MAX_RATE)

    fun save(context: Context, smartSight: Boolean, speechRate: Float) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_SMART_SIGHT, smartSight)
            .putFloat(KEY_RATE, clampRate(speechRate))
            .apply()
    }

    fun smartSight(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SMART_SIGHT, DEFAULT_SMART_SIGHT)

    fun speechRate(context: Context): Float =
        clampRate(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat(KEY_RATE, DEFAULT_RATE))
}
