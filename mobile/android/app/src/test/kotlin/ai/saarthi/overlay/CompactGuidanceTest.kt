package ai.saarthi.overlay

import ai.saarthi.overlay.GuidanceControls.Id
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 1b A2/A3/A6. On the Redmi (J1 step 2, 1080 x 2400) the five-button bar sat at the top over
 * the app's title and the card covered the rows under the target. Controls are now compact (Help,
 * Stop, More), the card and controls are placed as one unit on the side with more room, and the
 * unit never covers the target or the row above or below it.
 */
class CompactGuidanceTest {
    private val all = GuidanceControls.Available(pause = true, slower = true, help = true)

    @Test
    fun `collapsed controls keep Help and Stop one tap away and hide the rest behind More`() {
        val l = GuidanceControls.layout("en", paused = false, available = all, expanded = false)
        assertEquals(listOf(Id.HELP, Id.STOP, Id.MORE), l.main.map { it.id })
        assertTrue(l.extras.isEmpty())
    }

    @Test
    fun `expanded controls add Pause, Repeat, Slower and Move`() {
        val l = GuidanceControls.layout("en", paused = false, available = all, expanded = true)
        assertEquals(listOf(Id.PAUSE, Id.REPEAT, Id.SLOWER, Id.MOVE), l.extras.map { it.id })
        // A6: the move control says what it does for TalkBack.
        assertTrue(l.extras.last().contentDescription.contains("other side"))
        assertEquals(listOf(Id.HELP, Id.STOP, Id.MORE), l.main.map { it.id })
    }

    @Test
    fun `paused shows only Resume and Stop`() {
        val l = GuidanceControls.layout("ta", paused = true, available = all, expanded = true)
        assertEquals(listOf(Id.RESUME, Id.STOP), l.main.map { it.id })
        assertTrue(l.extras.isEmpty())
    }

    @Test
    fun `every control has a label and a spoken description in en ta hi`() {
        for (lang in listOf("en", "ta", "hi")) {
            val l = GuidanceControls.layout(lang, paused = false, available = all, expanded = true)
            (l.main + l.extras).forEach { b ->
                assertTrue("$lang ${b.id}", b.label.isNotBlank() && b.contentDescription.isNotBlank())
            }
        }
        // Without Help the collapsed row still offers Stop and More.
        assertEquals(listOf(Id.STOP, Id.MORE), GuidanceControls.layout("en", false, GuidanceControls.Available(), false).main.map { it.id })
    }

    // J1 step 2 on the Redmi: WLAN row 1350..1550 px, screen 2400 px, 2.75 px/dp.
    private val screenW = 1080f
    private val screenH = 2400f
    private val insets = CardPlacement.Insets(statusBarTop = 96f, gestureBottom = 44f)
    private val wlan = CardPlacement.RectF(0f, 1350f, 1080f, 1550f)

    @Test
    fun `card and controls avoid the target and the rows above and below it`() {
        val unitH = 330f
        val pad = CardPlacement.neighbourPadding(wlan, minPaddingPx = 121f)
        val p = CardPlacement.computeBannerPlacement(
            screenWidth = screenW, screenHeight = screenH, targetInScreen = wlan, bannerHeight = unitH,
            insets = insets, collisionPaddingPx = pad,
            preferBottom = CardPlacement.preferBottomFor(wlan, screenH),
        )
        val rowAbove = CardPlacement.RectF(0f, 1150f, 1080f, 1350f)
        val rowBelow = CardPlacement.RectF(0f, 1550f, 1080f, 1750f)
        for (r in listOf(wlan, rowAbove, rowBelow)) {
            assertFalse("unit ${p.cardRect} covers $r", overlaps(p.cardRect, r))
        }
        // Target is in the lower half, so the unit goes to the top, below the status bar.
        assertEquals(CardPlacement.Position.TOP, p.position)
    }

    @Test
    fun `target in the upper half puts the unit at the bottom`() {
        val title = CardPlacement.RectF(0f, 250f, 1080f, 400f)
        assertTrue(CardPlacement.preferBottomFor(title, screenH))
        assertFalse(CardPlacement.preferBottomFor(wlan, screenH))
    }

    @Test
    fun `coverage counts the union of solid overlay rows as a share of screen height`() {
        val card = CardPlacement.RectF(54f, 140f, 1026f, 330f)
        val controls = CardPlacement.RectF(200f, 340f, 880f, 480f)
        val overlapping = CardPlacement.RectF(300f, 300f, 400f, 360f)
        val h = OverlayBudget.heightFraction(listOf(card, controls, overlapping), screenH)
        assertEquals((480f - 140f) / screenH, h, 1e-4f)
        assertTrue(OverlayBudget.withinDefaultBudget(h))
        assertFalse(OverlayBudget.withinDefaultBudget(0.30f))
        val area = OverlayBudget.areaFraction(listOf(card, controls), screenW, screenH)
        assertEquals(((972f * 190f) + (680f * 140f)) / (screenW * screenH), area, 1e-4f)
        // Overlapping rects are counted once.
        val withOverlap = OverlayBudget.areaFraction(listOf(card, card), screenW, screenH)
        assertEquals((972f * 190f) / (screenW * screenH), withOverlap, 1e-4f)
    }

    private fun overlaps(a: CardPlacement.RectF, b: CardPlacement.RectF) =
        a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom
}
