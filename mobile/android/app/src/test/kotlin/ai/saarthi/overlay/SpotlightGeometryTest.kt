package ai.saarthi.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** U8: the spotlight window dims the app (45% by default) except for a clear cut-out around the target. */
class SpotlightGeometryTest {
    private val density = 2f
    private val tokens = OverlayTokens()

    @Test fun `cut-out surrounds the target with the configured padding`() {
        val target = CardPlacement.RectF(100f, 400f, 300f, 500f)
        val s = SpotlightGeometry.compute(target, 1080f, 2400f, density, tokens)!!
        val pad = tokens.spotlightPaddingDp * density
        assertEquals(100f - pad, s.cutout.left, 0.01f)
        assertEquals(400f - pad, s.cutout.top, 0.01f)
        assertEquals(300f + pad, s.cutout.right, 0.01f)
        assertEquals(500f + pad, s.cutout.bottom, 0.01f)
        assertEquals(tokens.ringCornerRadiusDp * density, s.cornerRadiusPx, 0.01f)
        assertEquals(tokens.ringThicknessDp * density, s.ringStrokePx, 0.01f)
    }

    @Test fun `tiny targets get a cut-out of at least 48dp, centred`() {
        val target = CardPlacement.RectF(500f, 500f, 510f, 510f)
        val s = SpotlightGeometry.compute(target, 1080f, 2400f, density, tokens)!!
        assertTrue(s.cutout.right - s.cutout.left >= 48f * density - 0.01f)
        assertTrue(s.cutout.bottom - s.cutout.top >= 48f * density - 0.01f)
        assertEquals(505f, (s.cutout.left + s.cutout.right) / 2f, 0.01f)
    }

    @Test fun `cut-out is clamped to the view`() {
        val target = CardPlacement.RectF(-50f, 0f, 200f, 100f)
        val s = SpotlightGeometry.compute(target, 1080f, 2400f, density, tokens)!!
        assertEquals(0f, s.cutout.left, 0.01f)
        assertEquals(0f, s.cutout.top, 0.01f)
    }

    @Test fun `no spotlight for a target entirely off the view or empty`() {
        assertEquals(null, SpotlightGeometry.compute(CardPlacement.RectF(2000f, 0f, 2100f, 50f), 1080f, 2400f, density, tokens))
        assertEquals(null, SpotlightGeometry.compute(CardPlacement.RectF(10f, 10f, 10f, 40f), 1080f, 2400f, density, tokens))
    }

    @Test fun `scrim uses the configured opacity, clamped to 0_6`() {
        assertEquals((0.45f * 255).toInt(), SpotlightGeometry.scrimAlpha(tokens))
        assertEquals((0.6f * 255).toInt(), SpotlightGeometry.scrimAlpha(OverlayTokens(scrimOpacity = 0.95f)))
        assertEquals(0, SpotlightGeometry.scrimAlpha(OverlayTokens(scrimOpacity = 0f)))
    }

    @Test fun `scrim colour is the ink tone, never pure black`() {
        val c = SpotlightGeometry.scrimColor(tokens)
        assertEquals(SpotlightGeometry.scrimAlpha(tokens), c ushr 24)
        assertEquals(SaarthiTokens.LIGHT.ink and 0xFFFFFF, c and 0xFFFFFF)
        assertFalse((c and 0xFFFFFF) == 0)
    }
}
