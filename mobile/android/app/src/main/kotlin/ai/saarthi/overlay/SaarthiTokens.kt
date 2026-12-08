package ai.saarthi.overlay

/**
 * Design tokens for the native overlay — the Kotlin copy of mobile/design_tokens.json
 * (Flutter: lib/core/design_tokens.dart). SaarthiTokensTest keeps both in sync. See docs/DESIGN_SYSTEM.md.
 */
object SaarthiTokens {
    data class Palette(
        val bg: Int,
        val surface: Int,
        val card: Int,
        val ink: Int,
        val inkMuted: Int,
        val primary: Int,
        val onPrimary: Int,
        val accent: Int,
        val accentInk: Int,
        val success: Int,
        val successBg: Int,
        val danger: Int,
        val outline: Int,
        val divider: Int,
    ) {
        fun asMap(): Map<String, Int> = mapOf(
            "bg" to bg, "surface" to surface, "card" to card, "ink" to ink, "inkMuted" to inkMuted,
            "primary" to primary, "onPrimary" to onPrimary, "accent" to accent, "accentInk" to accentInk,
            "success" to success, "successBg" to successBg, "danger" to danger, "outline" to outline,
            "divider" to divider,
        )
    }

    val LIGHT = Palette(
        bg = 0xFFFBF6F0.toInt(), surface = 0xFFFFFFFF.toInt(), card = 0xFFF5E8DA.toInt(),
        ink = 0xFF2B1B10.toInt(), inkMuted = 0xFF6B5444.toInt(), primary = 0xFF7A3E12.toInt(),
        onPrimary = 0xFFFFFFFF.toInt(), accent = 0xFFF2A93B.toInt(), accentInk = 0xFF8A4B0F.toInt(),
        success = 0xFF1E6B34.toInt(), successBg = 0xFFE6F4EA.toInt(), danger = 0xFF9E2A1C.toInt(),
        outline = 0xFF8C7262.toInt(), divider = 0xFFE7D6C6.toInt(),
    )

    val DARK = Palette(
        bg = 0xFF1E1611.toInt(), surface = 0xFF2A201A.toInt(), card = 0xFF33271F.toInt(),
        ink = 0xFFF7EDE4.toInt(), inkMuted = 0xFFCDBBAE.toInt(), primary = 0xFFF0B27A.toInt(),
        onPrimary = 0xFF2B1B10.toInt(), accent = 0xFFF6B651.toInt(), accentInk = 0xFFF6B651.toInt(),
        success = 0xFF7FD39A.toInt(), successBg = 0xFF1F3A28.toInt(), danger = 0xFFFF9C8C.toInt(),
        outline = 0xFFA08878.toInt(), divider = 0xFF3E3129.toInt(),
    )

    fun palette(isDark: Boolean): Palette = if (isDark) DARK else LIGHT

    const val MIN_TARGET_DP = 48
    const val PRIMARY_BUTTON_DP = 56
    const val BODY_SP = 18
    const val TITLE_SP = 22
    const val DISPLAY_SP = 28
}

/** Configurable overlay visuals; values shared with Flutter `OverlayTokens`. */
data class OverlayTokens(
    val scrimOpacity: Float = 0.45f,
    val ringThicknessDp: Float = 4f,
    val ringOutlineDp: Float = 2f,
    val ringCornerRadiusDp: Float = 12f,
    val spotlightPaddingDp: Float = 8f,
    val ringGlowBlurDp: Float = 12f,
    val calloutMaxWords: Int = 12,
    val idleOfferMs: Long = 15_000L,
) {
    /** Clamped below Android's 0.8 obscuring-opacity limit and so the app stays readable. */
    val effectiveScrimOpacity: Float get() = scrimOpacity.coerceIn(0f, SCRIM_OPACITY_MAX)
    val scrimAlpha255: Int get() = (effectiveScrimOpacity * 255).toInt()

    companion object {
        const val SCRIM_OPACITY_MAX = 0.6f

        @Volatile
        var current: OverlayTokens = OverlayTokens()
    }
}
