package ai.saarthi.perception

/**
 * Visual intelligence Phase 2A — one screen image in plain ARGB ints, tied to the observation it was taken in.
 *
 * Pure Kotlin so the detector and pipeline run in JVM tests. On a phone the caller converts the
 * `takeScreenshot` bitmap (API 30+) with `Bitmap.getPixels` on a worker thread and drops the buffer after use.
 * Never persisted, never uploaded by Phase 2A code.
 */
class PixelFrame(
    val width: Int,
    val height: Int,
    /** Row-major ARGB, size == width * height. */
    val argb: IntArray,
    val observation: ObservationId,
) {
    val isValid: Boolean get() = width > 0 && height > 0 && argb.size == width * height

    /** Cheap content hash over a sparse grid, used to skip re-processing an unchanged frame. */
    fun contentHash(samples: Int = 64): Int {
        if (!isValid) return 0
        var h = 17
        h = 31 * h + width
        h = 31 * h + height
        val stepX = maxOf(1, width / samples)
        val stepY = maxOf(1, height / samples)
        var y = 0
        while (y < height) {
            var x = 0
            while (x < width) {
                h = 31 * h + argb[y * width + x]
                x += stepX
            }
            y += stepY
        }
        return h
    }

    companion object {
        /** API level where `AccessibilityService.takeScreenshot` exists. Below it, perception stays accessibility-only. */
        const val MIN_SCREENSHOT_SDK = 30

        fun screenshotsSupported(sdkInt: Int): Boolean = sdkInt >= MIN_SCREENSHOT_SDK
    }
}
