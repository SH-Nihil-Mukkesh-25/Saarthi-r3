package ai.saarthi.overlay

import android.content.Context
import android.content.res.Configuration

/**
 * U21b (B-10): colours for the guide card and controls, picked from the phone's light/dark mode.
 * Light keeps the existing overlay colours exactly; dark uses the shared dark tokens. Pairs are
 * contrast-tested in OverlayColorsTest.
 */
data class OverlayColors(
    val cardBg: Int,
    val cardBorder: Int,
    val ink: Int,
    val inkMuted: Int,
    val primary: Int,
    val noticeBg: Int,
    val noticeInk: Int,
    val tonalBg: Int,
    val tonalFg: Int,
    val primaryBg: Int,
    val primaryFg: Int,
    val controlsBg: Int,
    val controlsBorder: Int,
    val controlsButtonBg: Int,
    val accent: Int,
) {
    companion object {
        fun of(dark: Boolean): OverlayColors = if (!dark) {
            val p = SaarthiTokens.LIGHT
            OverlayColors(
                cardBg = SaarthiOverlayTheme.CARD_WARM_SURFACE,
                cardBorder = SaarthiOverlayTheme.PEACH_BORDER,
                ink = SaarthiOverlayTheme.INK_DARK,
                inkMuted = SaarthiOverlayTheme.INK_MUTED,
                primary = SaarthiOverlayTheme.TERRACOTTA,
                noticeBg = SaarthiOverlayTheme.NOTICE_BG,
                noticeInk = SaarthiOverlayTheme.NOTICE_INK,
                tonalBg = SaarthiOverlayTheme.PEACH_SOFT,
                tonalFg = SaarthiOverlayTheme.TERRACOTTA,
                primaryBg = SaarthiOverlayTheme.TERRACOTTA,
                primaryFg = SaarthiOverlayTheme.WHITE,
                controlsBg = p.surface,
                controlsBorder = p.divider,
                controlsButtonBg = p.card,
                accent = SaarthiOverlayTheme.HIGHLIGHT_GOLD,
            )
        } else {
            val p = SaarthiTokens.DARK
            OverlayColors(
                cardBg = p.surface,
                cardBorder = p.outline,
                ink = p.ink,
                inkMuted = p.inkMuted,
                primary = p.primary,
                noticeBg = p.card,
                noticeInk = p.ink,
                tonalBg = p.card,
                tonalFg = p.primary,
                primaryBg = p.primary,
                primaryFg = p.onPrimary,
                controlsBg = p.surface,
                controlsBorder = p.outline,
                controlsButtonBg = p.card,
                accent = p.accent,
            )
        }

        fun isDark(context: Context): Boolean =
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES

        fun of(context: Context): OverlayColors = of(isDark(context))
    }
}
