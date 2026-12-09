package ai.saarthi.perception.ocr

import ai.saarthi.overlay.CardPlacement
import ai.saarthi.perception.PerceptionFixtures.obs
import ai.saarthi.perception.PixelFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CropPreprocessorTest {

    @Test
    fun detectorDimsClampLongSideTo960AndAlignToStride32() {
        val dims = CropPreprocessor.computeDetectorDims(1080, 2400)!!
        assertEquals(960, dims.targetH)
        assertEquals(432, dims.targetW)
        assertEquals(0, dims.padW % 32)
        assertEquals(0, dims.padH % 32)
        assertEquals(448, dims.padW)
        assertEquals(960, dims.padH)
    }

    @Test
    fun verticalRotationRuleTriggersOnlyWhenHeightExceeds1Point5TimesWidth() {
        assertFalse(CropPreprocessor.shouldRotateVertical(100f, 150f))
        assertTrue(CropPreprocessor.shouldRotateVertical(100f, 151f))
    }

    @Test
    fun cropResizesToHeight48CapsWidth320AndReusesScratchBuffer() {
        val o = obs(w = 600, h = 400)
        val px = IntArray(600 * 400) { 0xFF112233.toInt() }
        val frame = PixelFrame(600, 400, px, o)
        val scratch = IntArray(48 * 320)

        val horiz = CropPreprocessor.cropForRecognition(frame, CardPlacement.RectF(20f, 20f, 520f, 70f), scratch = scratch)
        assertNotNull(horiz)
        assertEquals(48, horiz!!.height)
        assertTrue(horiz.width in 1..320)
        assertFalse(horiz.rotated90)
        assertSame(scratch, horiz.buffer)

        val vert = CropPreprocessor.cropForRecognition(frame, CardPlacement.RectF(20f, 20f, 50f, 220f), scratch = scratch)
        assertNotNull(vert)
        assertEquals(48, vert!!.height)
        assertTrue(vert.rotated90)
        assertEquals(320, vert.width) // 200/30 * 48 = 320
        assertSame(scratch, vert.buffer)
    }
}
