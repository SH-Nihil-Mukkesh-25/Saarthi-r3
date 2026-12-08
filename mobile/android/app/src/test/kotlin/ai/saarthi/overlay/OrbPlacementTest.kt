package ai.saarthi.overlay

import org.junit.Assert.assertEquals
import org.junit.Test

/** U17b: the orb starts where the user left it, always fully on screen. */
class OrbPlacementTest {
    private val safe = CardPlacement.RectF(0f, 50f, 1080f, 2200f)
    private val size = 150

    @Test fun `no saved spot uses the default`() {
        assertEquals(900 to 900, OrbPlacement.start(saved = null, default = 900 to 900, size = size, safe = safe))
    }

    @Test fun `saved spot is reused`() {
        assertEquals(20 to 400, OrbPlacement.start(saved = 20 to 400, default = 900 to 900, size = size, safe = safe))
    }

    @Test fun `saved spot off screen after rotation is pulled back inside`() {
        assertEquals(930 to 2050, OrbPlacement.start(saved = 2000 to 3000, default = 900 to 900, size = size, safe = safe))
        assertEquals(0 to 50, OrbPlacement.start(saved = -40 to 0, default = 900 to 900, size = size, safe = safe))
    }

    @Test fun `move action sends the orb to the other side`() {
        val density = 2.75f
        val margin = AssistantPlacement.snapMarginPx(density)
        assertEquals(margin, OrbPlacement.otherSide(x = 930 - margin, size = size, safe = safe, density = density))
        assertEquals(1080 - size - margin, OrbPlacement.otherSide(x = margin, size = size, safe = safe, density = density))
    }
}
