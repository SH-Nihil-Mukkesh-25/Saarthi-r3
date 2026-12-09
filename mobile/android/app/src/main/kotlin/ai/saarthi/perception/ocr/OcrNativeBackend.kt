package ai.saarthi.perception.ocr

/**
 * Native NCNN inference abstraction so all OCR logic (pre/post-processing, CTC decode, LRU routing,
 * timeouts, and cancellation) is deterministic and JVM unit-testable without JNI loaded.
 */
interface OcrNativeBackend {
    val isAvailable: Boolean

    /** Loads an NCNN net from [paramPath] and [binPath]; returns 0L on failure. */
    fun createNet(paramPath: String, binPath: String, useFp16: Boolean = true, numThreads: Int = 1): Long

    fun releaseNet(handle: Long)

    /**
     * Runs DBNet text detection on [argb] (`imgW x imgH`) resized to `targetW x targetH` and padded
     * to `padW x padH`. Returns flattened probability map (`outDims[0] * outDims[1]`) or null.
     */
    fun detect(
        handle: Long,
        argb: IntArray,
        imgW: Int,
        imgH: Int,
        targetW: Int,
        targetH: Int,
        padW: Int,
        padH: Int,
        outDims: IntArray,
    ): FloatArray?

    /**
     * Runs CRNN/SVTR recognition on a `cropW x cropH` ARGB strip.
     * Returns flattened pairs `[tokenId_0, prob_0, tokenId_1, prob_1, ...]` or null.
     */
    fun recognize(
        handle: Long,
        cropArgb: IntArray,
        cropW: Int,
        cropH: Int,
    ): FloatArray?

    /**
     * Runs a learned UI region detector on [argb] (`imgW x imgH`) resized to `targetW x targetH`.
     * Returns flattened output tensor (`outDims[0] * outDims[1]`) or null.
     */
    fun detectRegions(
        handle: Long,
        argb: IntArray,
        imgW: Int,
        imgH: Int,
        targetW: Int,
        targetH: Int,
        outDims: IntArray,
    ): FloatArray? = null
}

/**
 * Production JNI bridge into `libsaarthi_ocr.so` (NCNN CPU-only).
 * Loads lazily via [runCatching] so JVM unit tests and missing-ABI environments degrade gracefully.
 */
object NativeNcnnBridge : OcrNativeBackend {
    private val loaded: Boolean by lazy {
        runCatching {
            System.loadLibrary("saarthi_ocr")
            true
        }.getOrDefault(false)
    }

    override val isAvailable: Boolean
        get() = loaded

    override fun createNet(paramPath: String, binPath: String, useFp16: Boolean, numThreads: Int): Long {
        if (!loaded) return 0L
        return runCatching { nativeCreateNet(paramPath, binPath, useFp16, numThreads) }.getOrDefault(0L)
    }

    override fun releaseNet(handle: Long) {
        if (!loaded || handle == 0L) return
        runCatching { nativeReleaseNet(handle) }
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
        if (!loaded || handle == 0L) return null
        return runCatching { nativeDetect(handle, argb, imgW, imgH, targetW, targetH, padW, padH, outDims) }.getOrNull()
    }

    override fun recognize(
        handle: Long,
        cropArgb: IntArray,
        cropW: Int,
        cropH: Int,
    ): FloatArray? {
        if (!loaded || handle == 0L) return null
        return runCatching { nativeRecognize(handle, cropArgb, cropW, cropH) }.getOrNull()
    }

    override fun detectRegions(
        handle: Long,
        argb: IntArray,
        imgW: Int,
        imgH: Int,
        targetW: Int,
        targetH: Int,
        outDims: IntArray,
    ): FloatArray? {
        if (!loaded || handle == 0L) return null
        return runCatching { nativeDetectRegions(handle, argb, imgW, imgH, targetW, targetH, outDims) }.getOrNull()
    }

    private external fun nativeCreateNet(paramPath: String, binPath: String, useFp16: Boolean, numThreads: Int): Long
    private external fun nativeReleaseNet(handle: Long)
    private external fun nativeDetect(
        handle: Long,
        argb: IntArray,
        imgW: Int,
        imgH: Int,
        targetW: Int,
        targetH: Int,
        padW: Int,
        padH: Int,
        outDims: IntArray,
    ): FloatArray?
    private external fun nativeRecognize(
        handle: Long,
        cropArgb: IntArray,
        cropW: Int,
        cropH: Int,
    ): FloatArray?
    private external fun nativeDetectRegions(
        handle: Long,
        argb: IntArray,
        imgW: Int,
        imgH: Int,
        targetW: Int,
        targetH: Int,
        outDims: IntArray,
    ): FloatArray?
}
