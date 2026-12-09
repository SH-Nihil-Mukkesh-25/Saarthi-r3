package ai.saarthi.perception.ocr

import ai.saarthi.perception.HeuristicRegionProposer
import ai.saarthi.perception.LocalVisualPipeline
import ai.saarthi.perception.OcrFailure
import ai.saarthi.perception.OcrResult
import ai.saarthi.perception.OcrScript
import ai.saarthi.perception.PerceptionFixtures.obs
import ai.saarthi.perception.SyntheticFrames
import android.content.ComponentCallbacks2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PpOcrV5EngineTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeBackend(
        override val isAvailable: Boolean = true,
        private val sleepMs: Long = 0L,
        private val failDetect: Boolean = false,
        private val throwOnDetect: Boolean = false,
    ) : OcrNativeBackend {
        var nextHandle = 1L
        val released = mutableListOf<Long>()

        override fun createNet(paramPath: String, binPath: String, useFp16: Boolean, numThreads: Int): Long =
            nextHandle++

        override fun releaseNet(handle: Long) {
            released += handle
        }

        override fun detect(
            handle: Long,
            argb: IntArray,
            imgW: Int,
            imgH: Int,
            targetW: Int,
            targetH: Int,
            padW: Int,
            padH: Int,
            outDims: IntArray,
        ): FloatArray? {
            if (sleepMs > 0) Thread.sleep(sleepMs)
            if (throwOnDetect) throw RuntimeException("simulated JNI failure")
            if (failDetect) return null
            outDims[0] = 40
            outDims[1] = 40
            val map = FloatArray(40 * 40)
            for (y in 10 until 15) {
                for (x in 5 until 25) {
                    map[y * 40 + x] = 0.9f
                }
            }
            return map
        }

        override fun recognize(handle: Long, cropArgb: IntArray, cropW: Int, cropH: Int): FloatArray {
            // Token sequence "OK": O=1, K=2
            return floatArrayOf(1f, 0.92f, 2f, 0.94f)
        }
    }

    private fun seedStore(version: String = "v5"): OcrModelStore {
        val root = tmp.newFolder("ocr_models")
        val vdir = File(root, version).apply { mkdirs() }
        File(vdir, "PP-OCRv5_mobile_det.param").writeText("p")
        File(vdir, "PP-OCRv5_mobile_det.bin").writeText("b")
        File(vdir, "en_PP-OCRv5_mobile_rec.param").writeText("p")
        File(vdir, "en_PP-OCRv5_mobile_rec.bin").writeText("b")
        File(vdir, "en_PP-OCRv5_mobile_rec.dict.txt").writeText("O\nK\n")
        return OcrModelStore(root, "https://example.com/ocr", smartSightEnabled = { true })
    }

    @Test
    fun endToEndRecognizesTextTagsExactObservationAndReleasesOnTrimMemory() {
        val store = seedStore()
        val backend = FakeBackend()
        val engine = PpOcrV5Engine(store, backend = backend)
        val o = obs(w = 400, h = 400, frameSeq = 42L)
        val frame = SyntheticFrames.Canvas(400, 400).frame(o)

        val res = engine.recognize(frame, setOf(OcrScript.LATIN))
        assertTrue(res is OcrResult.Success)
        res as OcrResult.Success
        assertEquals(o, res.observationId)
        assertEquals(1, res.lines.size)
        assertEquals("OK", res.lines[0].text)
        assertEquals(o, res.lines[0].observationId)
        assertEquals(OcrScript.LATIN, res.lines[0].script)

        engine.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        engine.shutdown()
        // Both det + en_rec handles released.
        assertTrue(backend.released.size >= 2)
    }

    @Test
    fun timeoutAndJniFailureDegradeInLocalVisualPipeline() {
        val store = seedStore()
        val slowEngine = PpOcrV5Engine(store, backend = FakeBackend(sleepMs = 200L), frameBudgetMs = 30L)
        val o = obs(w = 540, h = 1200, frameSeq = 1L)
        val frame = SyntheticFrames.screen().frame(o)

        val slowPipeline = LocalVisualPipeline(slowEngine, HeuristicRegionProposer(), sdkInt = 34)
        val slowAnalysis = slowPipeline.analyze(frame, emptyList(), o, 1_500L, setOf(OcrScript.LATIN))
        assertEquals(OcrFailure.TIMEOUT, slowAnalysis.ocrFailure)
        assertEquals(LocalVisualPipeline.Availability.AVAILABLE, slowAnalysis.availability)
        assertEquals(3, slowAnalysis.fused!!.candidates.size)
        slowEngine.shutdown()

        val crashEngine = PpOcrV5Engine(store, backend = FakeBackend(throwOnDetect = true))
        val crashPipeline = LocalVisualPipeline(crashEngine, HeuristicRegionProposer(), sdkInt = 34)
        val crashAnalysis = crashPipeline.analyze(frame, emptyList(), o, 1_500L, setOf(OcrScript.LATIN))
        assertEquals(OcrFailure.INFERENCE_FAILED, crashAnalysis.ocrFailure)
        assertEquals(3, crashAnalysis.fused!!.candidates.size)
        crashEngine.shutdown()
    }

    @Test
    fun missingModelsAndStaleObservationsFailOrDropCleanly() {
        val emptyRoot = tmp.newFolder("empty_ocr")
        val emptyStore = OcrModelStore(emptyRoot, "", smartSightEnabled = { true })
        val engineMissing = PpOcrV5Engine(emptyStore, backend = FakeBackend())
        val o1 = obs(w = 400, h = 400, frameSeq = 10L)
        assertEquals(
            OcrResult.Failure(OcrFailure.MODEL_NOT_AVAILABLE, PpOcrV5Engine.ENGINE_ID),
            engineMissing.recognize(SyntheticFrames.Canvas(400, 400).frame(o1), setOf(OcrScript.LATIN)),
        )
        engineMissing.shutdown()

        // Stale frameSeq (< latestFrameSeq) is dropped even after inference returns.
        val store = seedStore()
        val engine = PpOcrV5Engine(store, backend = FakeBackend())
        val newer = obs(w = 400, h = 400, frameSeq = 20L)
        assertTrue(engine.recognize(SyntheticFrames.Canvas(400, 400).frame(newer), setOf(OcrScript.LATIN)) is OcrResult.Success)
        val older = obs(w = 400, h = 400, frameSeq = 19L)
        val staleRes = engine.recognize(SyntheticFrames.Canvas(400, 400).frame(older), setOf(OcrScript.LATIN))
        assertEquals(OcrResult.Failure(OcrFailure.TIMEOUT, PpOcrV5Engine.ENGINE_ID), staleRes)
        engine.shutdown()
    }
}
