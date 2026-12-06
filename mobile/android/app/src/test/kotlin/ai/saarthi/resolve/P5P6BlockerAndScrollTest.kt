package ai.saarthi.resolve

import ai.saarthi.net.model.ScrollHint
import ai.saarthi.overlay.CardPlacement
import ai.saarthi.screen.RedactedElement
import ai.saarthi.screen.RedactedSnapshot
import ai.saarthi.screen.SnapshotBuilder
import ai.saarthi.screen.SnapshotBuilder.PxRect
import ai.saarthi.screen.SnapshotBuilder.RawTreeNode
import ai.saarthi.screen.SnapshotBuilder.RawWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class P5P6BlockerAndScrollTest {

    private fun el(
        id: String,
        text: String? = null,
        desc: String? = null,
        viewId: String? = null,
        clickable: Boolean = true,
        bounds: List<Float> = listOf(0.1f, 0.3f, 0.9f, 0.4f),
    ) = RedactedElement(
        id = id,
        text = text,
        contentDesc = desc,
        viewId = viewId,
        role = "button",
        boundsNorm = bounds,
        region = "middle_center",
        clickable = clickable,
        visible = true,
    )

    private fun snap(
        id: String,
        pkg: String,
        els: List<RedactedElement>,
    ) = RedactedSnapshot(
        snapshotId = id,
        packageName = pkg,
        windowClass = null,
        elements = els,
        truncated = false,
        imeVisible = false,
        uiLocaleGuess = null,
        signature = "sig_$id",
    )

    @Test
    fun `P5 BlockerDetector detects rating, update, pip, heads_up, shade, and permission dialogs`() {
        val ratingSnap = snap(
            "r1",
            "com.ubercab",
            listOf(
                el("e0", text = "How was your ride?", clickable = false),
                el("e1", text = "Skip", bounds = listOf(0.2f, 0.7f, 0.8f, 0.8f)),
            ),
        )
        val rBlocker = BlockerDetector.detect(ratingSnap)
        assertEquals(BlockerDetector.Kind.RATING_SHEET, rBlocker?.kind)
        assertEquals("e1", rBlocker?.dismissElementId)

        val updateSnap = snap(
            "u1",
            "com.whatsapp",
            listOf(
                el("e0", text = "Update available", clickable = false),
                el("e1", text = "Later"),
            ),
        )
        val uBlocker = BlockerDetector.detect(updateSnap)
        assertEquals(BlockerDetector.Kind.UPDATE_SHEET, uBlocker?.kind)
        assertEquals("e1", uBlocker?.dismissElementId)

        val w = 1080
        val h = 2400
        val pipScreen = SnapshotBuilder.build(
            1L,
            listOf(
                RawWindow(0, SnapshotBuilder.WINDOW_TYPE_APPLICATION, "com.ubercab", 0, PxRect(0, 0, w, h)),
                RawWindow(1, SnapshotBuilder.WINDOW_TYPE_APPLICATION, "com.google.android.youtube", 3, PxRect(680, 120, 1060, 420)),
            ),
            listOf(
                RawTreeNode(-1, 0, "android.widget.Button", "com.ubercab:id/ride", "Ride", null, PxRect(100, 1200, 980, 1320), clickable = true),
                RawTreeNode(-1, 1, "android.widget.ImageButton", "com.google.android.youtube:id/pip_close", null, "Close", PxRect(980, 130, 1050, 200), clickable = true),
            ),
            w,
            h,
        )
        val pipBlocker = BlockerDetector.detect(pipScreen)
        assertEquals(BlockerDetector.Kind.PIP_WINDOW, pipBlocker?.kind)

        val headsUpSnap = snap(
            "h1",
            "com.ubercab",
            listOf(
                el("e0", text = "New message", viewId = "com.android.systemui:id/heads_up_status_bar_view", bounds = listOf(0.02f, 0.02f, 0.98f, 0.15f)),
            ),
        )
        assertEquals(BlockerDetector.Kind.HEADS_UP_BANNER, BlockerDetector.detect(headsUpSnap)?.kind)

        val shadeSnap = snap(
            "sh1",
            "com.android.systemui",
            listOf(
                el("e0", text = "Clear all", viewId = "com.android.systemui:id/dismiss_text", bounds = listOf(0.7f, 0.85f, 0.95f, 0.92f)),
            ),
        )
        assertEquals(BlockerDetector.Kind.NOTIFICATION_SHADE, BlockerDetector.detect(shadeSnap)?.kind)

        val permSnap = snap(
            "p1",
            "com.google.android.permissioncontroller",
            listOf(
                el("e0", text = "Allow WhatsApp to access contacts?", clickable = false),
                el("e1", text = "Allow"),
                el("e2", text = "Don't allow"),
            ),
        )
        val pBlocker = BlockerDetector.detect(permSnap)
        assertEquals(BlockerDetector.Kind.PERMISSION_DIALOG, pBlocker?.kind)
        assertNotNull(pBlocker?.dismissElementId)
    }

    @Test
    fun `P6 ScrollHintState stops scroll loop when post-scroll hash repeats twice`() {
        val state = ScrollHintState()
        state.start(ScrollHint.DOWN)
        assertFalse(state.exhausted)

        assertFalse(state.onScreenAfterScroll("hash_page_1"))
        assertFalse(state.exhausted)

        assertTrue(state.onScreenAfterScroll("hash_page_1"))
        assertTrue(state.exhausted)
    }

    @Test
    fun `P6 LiveBoundsTracker updates shifted target locally without calling backend`() {
        val before = CardPlacement.RectF(100f, 300f, 900f, 400f)
        val shifted = CardPlacement.RectF(100f, 440f, 900f, 540f)
        val update = LiveBoundsTracker.realignOnContentChanged(
            previousBounds = before,
            updatedBounds = shifted,
            initialScreenSent = true,
            triggeredByContentChangeOnly = true,
        )
        assertTrue(update.shouldUpdateOverlayLocally)
        assertFalse(update.shouldCallBackend)
        assertEquals(shifted, update.bounds)
    }
}
