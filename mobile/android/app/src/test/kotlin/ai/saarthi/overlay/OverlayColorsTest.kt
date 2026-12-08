package ai.saarthi.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** U21b (B-10): the guide card and controls follow the phone's dark mode, with readable contrast. */
class OverlayColorsTest {
    private fun assertContrast(name: String, fg: Int, bg: Int, min: Double) {
        val r = SaarthiOverlayTheme.contrastRatio(fg, bg)
        assertTrue("$name contrast ${"%.2f".format(r)} < $min", r >= min)
    }

    @Test fun `every text pair is readable in light and dark`() {
        for (dark in listOf(false, true)) {
            val c = OverlayColors.of(dark)
            val m = if (dark) "dark" else "light"
            assertContrast("$m caption", c.ink, c.cardBg, 4.5)
            assertContrast("$m muted", c.inkMuted, c.cardBg, 4.5)
            assertContrast("$m notice", c.noticeInk, c.noticeBg, 4.5)
            assertContrast("$m tonal button", c.tonalFg, c.tonalBg, 4.5)
            assertContrast("$m primary button", c.primaryFg, c.primaryBg, 4.5)
            assertContrast("$m controls label", c.ink, c.controlsBg, 4.5)
            assertContrast("$m controls icon", c.primary, c.controlsButtonBg, 3.0)
        }
    }

    @Test fun `light mode keeps today's colours`() {
        val c = OverlayColors.of(false)
        assertEquals(SaarthiOverlayTheme.CARD_WARM_SURFACE, c.cardBg)
        assertEquals(SaarthiOverlayTheme.INK_DARK, c.ink)
        assertEquals(SaarthiOverlayTheme.NOTICE_BG, c.noticeBg)
        assertEquals(SaarthiOverlayTheme.TERRACOTTA, c.primary)
    }

    @Test fun `dark mode uses the dark tokens`() {
        val c = OverlayColors.of(true)
        assertEquals(SaarthiTokens.DARK.surface, c.cardBg)
        assertEquals(SaarthiTokens.DARK.ink, c.ink)
    }
}
