package ai.saarthi.perception.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DbPostProcessorTest {

    private fun fillRect(map: FloatArray, w: Int, l: Int, t: Int, r: Int, b: Int, v: Float) {
        for (y in t until b) {
            for (x in l until r) {
                map[y * w + x] = v
            }
        }
    }

    @Test
    fun extractsThresholdsUnclipsAndSortsBoxes() {
        val w = 120
        val h = 120
        val map = FloatArray(w * h)

        // Row 1 right box (x: 60..90, y: 12..22), high score 0.9
        fillRect(map, w, 60, 12, 90, 22, 0.9f)
        // Row 1 left box (x: 10..40, y: 10..20), high score 0.85 (same horizontal band)
        fillRect(map, w, 10, 10, 40, 20, 0.85f)
        // Row 2 box (x: 15..55, y: 70..85), high score 0.88
        fillRect(map, w, 15, 70, 55, 85, 0.88f)
        // Low-score blob (0.45 < boxThresh 0.6) -> must be dropped
        fillRect(map, w, 70, 70, 100, 85, 0.45f)
        // Tiny 1x1 noise (< minBoxPx 3) -> must be dropped
        fillRect(map, w, 5, 100, 6, 101, 0.95f)

        val boxes = DbPostProcessor.extractBoxes(
            probMap = map,
            mapW = w,
            mapH = h,
            resizeScale = 0.5f, // frame is 240x240
            frameW = 240,
            frameH = 240,
        )

        assertEquals(3, boxes.size)
        // Order: Row 1 left, Row 1 right, Row 2
        assertTrue(boxes[0].boxPx.left < boxes[1].boxPx.left)
        assertTrue(boxes[1].boxPx.top < boxes[2].boxPx.top)
        // Unclipped + scaled by 2x -> original [10..40] at 0.5x becomes wider than [20..80]
        assertTrue(boxes[0].boxPx.left < 20f && boxes[0].boxPx.right > 80f)
    }

    @Test
    fun capsAtMaximum100Boxes() {
        val w = 240
        val h = 240
        val map = FloatArray(w * h)
        var placed = 0
        for (row in 0 until 15) {
            for (col in 0 until 10) {
                val x = col * 20 + 2
                val y = row * 15 + 2
                fillRect(map, w, x, y, x + 8, y + 6, 0.95f)
                placed++
            }
        }
        assertEquals(150, placed)
        val boxes = DbPostProcessor.extractBoxes(map, w, h, resizeScale = 1f, frameW = w, frameH = h)
        assertEquals(100, boxes.size)
    }
}
