package ai.saarthi.debug

import ai.saarthi.perception.PerceptionStageTimings
import ai.saarthi.screen.ScreenSnapshot
import ai.saarthi.screen.SnapNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Visual intelligence Phase 5c — pure parts of the debug capture tool (no device). */
class PerceptionCaptureRecorderTest {

    private fun node(id: String, b: List<Float>, clickable: Boolean, text: String? = null) =
        SnapNode(id = id, resourceId = null, className = null, role = "button", text = text, desc = null, boundsNorm = b, clickable = clickable)

    private val snap = ScreenSnapshot(
        snapshotId = 1L,
        packageName = "com.example.app",
        windows = emptyList(),
        activityClass = null,
        nodes = listOf(
            node("ok", listOf(0.1f, 0.5f, 0.5f, 0.6f), clickable = true, text = "[redacted]"),
            node("label", listOf(0f, 0f, 1f, 0.1f), clickable = false, text = "Title"),
            node("edge", listOf(0.9f, 0.9f, 1.2f, 1.1f), clickable = true),
            node("empty", listOf(0.3f, 0.3f, 0.3f, 0.4f), clickable = true),
        ),
    )

    @Test
    fun draftItemIsPrefilledButDeliberatelyIncomplete() {
        val item = PerceptionCaptureRecorder.draftItem(null, "s1", 1000, 2000, snap)
        assertEquals("GENUINE", item.getString("source"))
        assertEquals("s1.png", item.getString("image"))
        assertEquals(0, item.getJSONArray("languages").length())
        assertTrue("target is left for the labeller", item.isNull("target"))
        assertTrue("no review until a person reviews", !item.has("review"))
        val controls = item.getJSONArray("controls")
        assertEquals("clickable nodes with area only", 2, controls.length())
        val ok = controls.getJSONObject(0)
        assertEquals("ok", ok.getString("id"))
        val box = ok.getJSONArray("box")
        assertEquals(100.0, box.getDouble(0), 1e-3)
        assertEquals(1000.0, box.getDouble(1), 1e-3)
        assertEquals(500.0, box.getDouble(2), 1e-3)
        assertEquals(1200.0, box.getDouble(3), 1e-3)
        assertTrue(ok.getBoolean("a11y_node"))
        val edge = controls.getJSONObject(1).getJSONArray("box")
        assertEquals("clamped to the image", 1000.0, edge.getDouble(2), 1e-3)
        assertEquals(2000.0, edge.getDouble(3), 1e-3)
    }

    @Test
    fun namesAreSanitised() {
        assertEquals("a_b_c.png", PerceptionCaptureRecorder.safeName("a/b c.png"))
        assertEquals(80, PerceptionCaptureRecorder.safeName("x".repeat(200)).length)
    }

    @Test
    fun timingJsonCarriesNumbersOnly() {
        val t = PerceptionStageTimings("overlay_free", 80.0, 42.0, 9.0, 0.0, 30.0, 2.0, 1.0, 125.0, false)
        val j = PerceptionCaptureRecorder.timingJson(t)
        assertEquals("overlay_free", j.getString("route"))
        assertEquals(42.0, j.getDouble("transparent_ms"), 0.0)
        assertEquals(125.0, j.getDouble("total_ms"), 0.0)
        val window = PerceptionCaptureRecorder.timingJson(t.copy(captureRoute = "window", transparentMs = null))
        assertTrue(window.isNull("transparent_ms"))
    }
}
