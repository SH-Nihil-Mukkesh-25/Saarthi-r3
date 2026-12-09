package ai.saarthi.perception.ocr

import ai.saarthi.perception.ObservationId
import ai.saarthi.perception.OcrResult
import ai.saarthi.perception.OcrScript
import ai.saarthi.perception.PixelFrame
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented NCNN test: renders one synthetic bitmap per script (Latin, Tamil, Devanagari)
 * and runs [PpOcrV5Engine]. Skips cleanly via [Assume.assumeTrue] when models are not installed
 * on the device/emulator.
 */
@RunWith(AndroidJUnit4::class)
class PpOcrV5InstrumentedTest {

    private fun renderSyntheticText(label: String): PixelFrame {
        val w = 480
        val h = 160
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply {
            color = Color.BLACK
            textSize = 48f
            isAntiAlias = true
        }
        canvas.drawText(label, 32f, 96f, paint)
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        bmp.recycle()
        val obs = ObservationId("ai.saarthi.test", "syn", "w", 0, w, h, "", "", false, 1L, 1_000L)
        return PixelFrame(w, h, px, obs)
    }

    @Test
    fun syntheticRenderedScriptsRunOnDeviceWhenModelsInstalled() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val store = OcrModelStore.create(ctx, "https://example.invalid/ocr")
        assumeTrue("PP-OCRv5 detector model not installed on device", store.activeDetectorFiles() != null)
        assumeTrue("PP-OCRv5 native library not loaded", NativeNcnnBridge.isAvailable)

        val engine = PpOcrV5Engine(store)
        try {
            val cases = listOf(
                OcrScript.LATIN to "Settings",
                OcrScript.TAMIL to "அமைப்புகள்",
                OcrScript.DEVANAGARI to "सेटिंग्स",
            )
            for ((script, text) in cases) {
                assumeTrue("Model for $script not installed", store.activeRecognizerFiles(script) != null)
                val res = engine.recognize(renderSyntheticText(text), setOf(script))
                assertTrue("Expected Success for $script, got $res", res is OcrResult.Success)
            }
        } finally {
            engine.shutdown()
        }
    }
}
