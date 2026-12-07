package ai.saarthi.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ElderOverlayUxAuditTest {

    @Test
    fun overlayTheme_primaryAndOrbForegroundsMeetWcagContrast() {
        val terracottaRatio = SaarthiOverlayTheme.contrastRatio(
            SaarthiOverlayTheme.WHITE,
            SaarthiOverlayTheme.TERRACOTTA,
        )
        assertTrue("Terracotta white contrast=$terracottaRatio", terracottaRatio >= 4.5)

        val orbStartRatio = SaarthiOverlayTheme.contrastRatio(
            SaarthiOverlayTheme.WHITE,
            SaarthiOverlayTheme.ORB_GRADIENT_START,
        )
        val orbEndRatio = SaarthiOverlayTheme.contrastRatio(
            SaarthiOverlayTheme.WHITE,
            SaarthiOverlayTheme.ORB_GRADIENT_END,
        )
        assertTrue("Orb start contrast=$orbStartRatio", orbStartRatio >= 4.5)
        assertTrue("Orb end contrast=$orbEndRatio", orbEndRatio >= 4.5)

        val captionRatio = SaarthiOverlayTheme.contrastRatio(
            SaarthiOverlayTheme.INK_DARK,
            SaarthiOverlayTheme.CARD_WARM_SURFACE,
        )
        assertTrue("Caption contrast=$captionRatio", captionRatio >= 4.5)
    }

    @Test
    fun stepCardLayoutSpec_enforcesElderTargetsAndTypography() {
        assertTrue(StepCardView.MIN_TOUCH_TARGET_DP >= 48f)
        assertTrue(StepCardView.PRIMARY_CTA_MIN_HEIGHT_DP >= 56f)
        assertTrue(StepCardView.CAPTION_TEXT_SIZE_SP >= 18f)
        assertTrue(StepCardView.CAPTION_MAX_LINES >= 4)
        assertEquals(48f, StepCardView.MIN_TOUCH_TARGET_DP, 0.01f)
    }
}
