package ai.saarthi.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** U8: window C — the only touchable guidance window — holds small controls placed away from the target. */
class GuidanceControlsTest {

    private val all = GuidanceControls.Available(pause = true, slower = true, help = true)

    @Test fun `controls are Pause Repeat Slower Help Stop with no Next or Back`() {
        val ids = GuidanceControls.buttons("en", paused = false, available = all).map { it.id }
        assertEquals(
            listOf(GuidanceControls.Id.PAUSE, GuidanceControls.Id.REPEAT, GuidanceControls.Id.SLOWER, GuidanceControls.Id.HELP, GuidanceControls.Id.STOP),
            ids,
        )
    }

    @Test fun `Pause becomes Resume while paused`() {
        val first = GuidanceControls.buttons("en", paused = true, available = all).first()
        assertEquals(GuidanceControls.Id.RESUME, first.id)
        assertEquals("Resume", first.label)
    }

    @Test fun `controls without a handler are hidden, Repeat and Stop always exist`() {
        val ids = GuidanceControls.buttons("en", paused = false, available = GuidanceControls.Available()).map { it.id }
        assertEquals(listOf(GuidanceControls.Id.REPEAT, GuidanceControls.Id.STOP), ids)
    }

    @Test fun `labels are localized and every button has a full spoken description`() {
        for (lang in listOf("en", "ta", "hi")) {
            val b = GuidanceControls.buttons(lang, paused = false, available = all)
            b.forEach {
                assertTrue(it.label.isNotBlank())
                assertTrue(it.contentDescription.length >= it.label.length)
            }
            if (lang != "en") assertTrue(b.none { it.label.any { c -> c in 'a'..'z' } })
        }
        assertEquals("I need help", GuidanceControls.buttons("en", false, all).first { it.id == GuidanceControls.Id.HELP }.contentDescription)
    }

    // ---- placement ----
    private val screenW = 1080f
    private val screenH = 2400f
    private val insets = CardPlacement.Insets(statusBarTop = 80f, gestureBottom = 60f)
    private val size = 140f to 900f // controls height, width (px)

    private fun place(card: CardPlacement.RectF, target: CardPlacement.RectF?, kbTop: Float? = null) =
        ControlsPlacement.place(screenW, screenH, insets, card, target, controlsWidth = size.second, controlsHeight = size.first, keyboardTopPx = kbTop, gapPx = 16f)

    private fun overlaps(a: CardPlacement.RectF, b: CardPlacement.RectF) =
        a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom

    @Test fun `controls sit next to the callout and never cover the target or the callout`() {
        val card = CardPlacement.RectF(40f, 1900f, 1040f, 2200f)
        val target = CardPlacement.RectF(100f, 1700f, 500f, 1800f)
        val r = place(card, target)
        assertFalse(overlaps(r, target))
        assertFalse(overlaps(r, card))
        assertTrue(r.top >= insets.statusBarTop && r.bottom <= screenH - insets.gestureBottom)
        assertEquals(screenW / 2f, (r.left + r.right) / 2f, 1f)
    }

    @Test fun `controls stay above the keyboard`() {
        val card = CardPlacement.RectF(40f, 300f, 1040f, 600f)
        val target = CardPlacement.RectF(100f, 700f, 900f, 800f)
        val r = place(card, target, kbTop = 1500f)
        assertTrue(r.bottom <= 1500f)
        assertFalse(overlaps(r, target))
    }

    @Test fun `with no target the controls go just below a top callout`() {
        val card = CardPlacement.RectF(40f, 100f, 1040f, 400f)
        val r = place(card, null)
        assertEquals(416f, r.top, 0.5f)
    }

    // ---- which window is touchable ----
    @Test fun `the callout card is touchable only when it holds choices or end-of-guide actions`() {
        assertFalse(OverlayManager.cardIsInteractive(isCompletion = false, isHold = false, optionCount = 0))
        assertTrue(OverlayManager.cardIsInteractive(isCompletion = false, isHold = false, optionCount = 2))
        assertTrue(OverlayManager.cardIsInteractive(isCompletion = true, isHold = false, optionCount = 0))
        assertTrue(OverlayManager.cardIsInteractive(isCompletion = false, isHold = true, optionCount = 0))
    }
}
