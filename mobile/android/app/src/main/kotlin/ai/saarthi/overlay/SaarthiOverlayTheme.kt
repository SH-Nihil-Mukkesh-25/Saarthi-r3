package ai.saarthi.overlay

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Unified Android overlay palette matching Flutter's SaarthiColors (app_theme.dart).
 * Defined as compile-time ARGB ints for zero-allocation Canvas drawing and unit-test parity.
 */
object SaarthiOverlayTheme {
    // Core Flutter SaarthiColors equivalents
    val CREAM_BG: Int = SaarthiTokens.LIGHT.bg
    val CARD_WARM: Int = SaarthiTokens.LIGHT.surface
    const val CARD_WARM_SURFACE: Int = 0xFAFDF7F0.toInt()
    val PEACH_SOFT: Int = SaarthiTokens.LIGHT.card
    val PEACH_BORDER: Int = SaarthiTokens.LIGHT.divider
    val TERRACOTTA: Int = SaarthiTokens.LIGHT.primary
    val AMBER_GLOW: Int = SaarthiTokens.LIGHT.accentInk
    val HIGHLIGHT_GOLD: Int = SaarthiTokens.LIGHT.accent
    val INK_DARK: Int = SaarthiTokens.LIGHT.ink
    val INK_MUTED: Int = SaarthiTokens.LIGHT.inkMuted

    // Highlight / Glow / Cursor derived tokens (dual-contrast over light & dark apps)
    const val HIGHLIGHT_FILL: Int = 0x1EFFB300
    const val HIGHLIGHT_CONTRAST_OUTLINE: Int = 0xCC2B1B10.toInt()
    const val GLOW_AMBER_OUTER: Int = 0x44D97736
    const val GLOW_AMBER_MID: Int = 0x88D97736.toInt()
    const val CURSOR_CORE: Int = 0xFFFFFFFF.toInt()
    const val CURSOR_HALO: Int = 0xCCFFB300.toInt()
    const val CURSOR_TRAIL: Int = 0x88D97736.toInt()
    const val TETHER_LINE: Int = 0x66D97736

    // Action / Status semantic tokens
    const val WHITE: Int = 0xFFFFFFFF.toInt()
    const val STATUS_SUCCESS: Int = 0xFF2E7D32.toInt()
    const val STATUS_SPEAKING: Int = 0xFFD97736.toInt()
    const val STATUS_HOLD: Int = 0xFF8C4A1A.toInt()
    const val NOTICE_BG: Int = 0xFFF5E2D0.toInt()
    const val NOTICE_INK: Int = 0xFF6B3813.toInt()
    const val STOP_SURFACE: Int = 0xFFFBE6E2.toInt()
    const val STOP_INK: Int = 0xFF8C261A.toInt()

    // MicBubble / Waveform / Circle-to-Ask accent tokens
    const val BUBBLE_LISTENING: Int = 0xFFD97736.toInt()
    const val BUBBLE_THINKING: Int = 0xFF6B3813.toInt()
    const val ORB_GRADIENT_START: Int = 0xFF9C4B18.toInt()
    const val ORB_GRADIENT_END: Int = 0xFF6B3813.toInt()
    const val WAVEFORM_CORE: Int = 0xFFFFB300.toInt()
    const val WAVEFORM_EDGE: Int = 0x66D97736
    const val CIRCLE_SCRIM: Int = 0xB31A110B.toInt()
    const val CIRCLE_HINT_INK: Int = 0xF0FFFBF5.toInt()

    fun relativeLuminance(argb: Int): Double {
        fun channel(shift: Int): Double {
            val srgb = ((argb ushr shift) and 0xFF) / 255.0
            return if (srgb <= 0.03928) srgb / 12.92 else ((srgb + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    fun contrastRatio(fgArgb: Int, bgArgb: Int): Double {
        val l1 = relativeLuminance(fgArgb)
        val l2 = relativeLuminance(bgArgb)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }
}
