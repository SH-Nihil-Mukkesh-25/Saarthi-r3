package ai.saarthi.perception.detector

import ai.saarthi.overlay.CardPlacement
import ai.saarthi.perception.PixelFrame
import ai.saarthi.perception.RegionProposer
import ai.saarthi.perception.VisualRegion
import ai.saarthi.perception.ocr.NativeNcnnBridge
import ai.saarthi.perception.ocr.OcrModelStore
import ai.saarthi.perception.ocr.OcrNativeBackend
import android.content.ComponentCallbacks2

/**
 * On-device PP-PicoDet UI region proposer backed by the shared CPU-only NCNN runtime.
 *
 * Feature-flagged OFF by default via [PerceptionFeatureFlags.learnedDetectorEnabled].
 * Outputs region proposals with device coordinates and [EvidenceSource.LOCAL_LEARNED_DETECTOR]
 * provenance only; never draws highlights directly and never throws into guidance.
 */
class LearnedRegionDetector(
    private val modelStore: OcrModelStore,
    private val backend: OcrNativeBackend = NativeNcnnBridge,
    private val flags: () -> PerceptionFeatureFlags = { PerceptionFeatureFlags.DEFAULT },
    private val useFp16: Boolean = true,
    private val inputWidth: Int = DEFAULT_INPUT_SIZE,
    private val inputHeight: Int = DEFAULT_INPUT_SIZE,
    private val minScore: Float = PicoDetPostProcessor.DEFAULT_MIN_SCORE,
) : RegionProposer {

    override val id: String = DETECTOR_ID

    @Volatile
    private var netHandle: Long = 0L

    override fun propose(frame: PixelFrame, textBoxes: List<CardPlacement.RectF>): List<VisualRegion> {
        if (!flags().learnedDetectorEnabled) return emptyList()
        if (!frame.isValid || !backend.isAvailable) return emptyList()

        return runCatching {
            val handle = ensureLoaded() ?: return@runCatching emptyList()
            val outDims = IntArray(2)
            val raw = backend.detectRegions(
                handle = handle,
                argb = frame.argb,
                imgW = frame.width,
                imgH = frame.height,
                targetW = inputWidth,
                targetH = inputHeight,
                outDims = outDims,
            ) ?: return@runCatching emptyList()
            PicoDetPostProcessor.decode(
                raw = raw,
                cols = outDims[0],
                rows = outDims[1],
                inputW = inputWidth,
                inputH = inputHeight,
                frameW = frame.width,
                frameH = frame.height,
                minScore = minScore,
            )
        }.getOrDefault(emptyList())
    }

    @Synchronized
    private fun ensureLoaded(): Long? {
        if (netHandle != 0L) return netHandle
        val files = modelStore.activeLearnedDetectorFiles() ?: return null
        val h = backend.createNet(files.paramFile.absolutePath, files.binFile.absolutePath, useFp16, NUM_THREADS)
        if (h == 0L) return null
        netHandle = h
        return h
    }

    fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            releaseModels()
        }
    }

    @Synchronized
    fun releaseModels() {
        val h = netHandle
        if (h != 0L) {
            netHandle = 0L
            runCatching { backend.releaseNet(h) }
        }
    }

    companion object {
        const val DETECTOR_ID = "pp-picodet-ui-ncnn"
        const val DEFAULT_INPUT_SIZE = 320
        private const val NUM_THREADS = 1
    }
}
