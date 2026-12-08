package ai.saarthi.overlay

import ai.saarthi.overlay.TargetGeometryValidator.Reason
import ai.saarthi.overlay.TargetGeometryValidator.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** U9: a ring is drawn only for geometry that passes every check (docs/OVERLAY_ARCHITECTURE.md). */
class TargetGeometryValidatorTest {
    private val w = 1080f
    private val h = 2400f
    private val insets = CardPlacement.Insets(statusBarTop = 80f, gestureBottom = 60f)

    private fun check(
        r: CardPlacement.RectF,
        keyboardTop: Float? = null,
        visible: Boolean = true,
        sameWindow: Boolean = true,
        fresh: Boolean = true,
    ) = TargetGeometryValidator.validate(r, w, h, insets, keyboardTop, visible, sameWindow, fresh)

    private fun reason(res: Result) = (res as Result.Invalid).reason

    @Test fun `a normal on-screen row is valid`() {
        assertTrue(check(CardPlacement.RectF(0f, 600f, 1080f, 760f)) is Result.Valid)
    }

    @Test fun `empty or tiny boxes are rejected`() {
        assertEquals(Reason.EMPTY, reason(check(CardPlacement.RectF(10f, 10f, 10f, 50f))))
        assertEquals(Reason.TOO_SMALL, reason(check(CardPlacement.RectF(100f, 600f, 105f, 640f))))
    }

    @Test fun `boxes outside the display are rejected`() {
        assertEquals(Reason.OFF_SCREEN, reason(check(CardPlacement.RectF(1200f, 600f, 1400f, 700f))))
        assertEquals(Reason.OFF_SCREEN, reason(check(CardPlacement.RectF(0f, 2500f, 300f, 2600f))))
    }

    @Test fun `more than 40 percent clipped by the status bar or navigation bar is rejected`() {
        // 100px tall, only 30px below the 80px status bar -> 70% hidden.
        assertEquals(Reason.CLIPPED, reason(check(CardPlacement.RectF(0f, 10f, 500f, 110f))))
        // 20% hidden is fine.
        assertTrue(check(CardPlacement.RectF(0f, 60f, 500f, 160f)) is Result.Valid)
        // Under the navigation bar.
        assertEquals(Reason.CLIPPED, reason(check(CardPlacement.RectF(0f, 2320f, 500f, 2400f))))
    }

    @Test fun `targets under the keyboard are rejected`() {
        assertEquals(Reason.UNDER_KEYBOARD, reason(check(CardPlacement.RectF(0f, 1800f, 500f, 1900f), keyboardTop = 1500f)))
        assertTrue(check(CardPlacement.RectF(0f, 1200f, 500f, 1300f), keyboardTop = 1500f) is Result.Valid)
    }

    @Test fun `invisible nodes, other windows and stale snapshots are rejected`() {
        val r = CardPlacement.RectF(0f, 600f, 1080f, 760f)
        assertEquals(Reason.NOT_VISIBLE, reason(check(r, visible = false)))
        assertEquals(Reason.OTHER_WINDOW, reason(check(r, sameWindow = false)))
        assertEquals(Reason.STALE, reason(check(r, fresh = false)))
    }

    @Test fun `a valid result returns the box clipped to the safe area`() {
        val res = check(CardPlacement.RectF(0f, 60f, 500f, 160f)) as Result.Valid
        assertEquals(80f, res.box.top, 0.01f)
        assertEquals(160f, res.box.bottom, 0.01f)
    }
}
