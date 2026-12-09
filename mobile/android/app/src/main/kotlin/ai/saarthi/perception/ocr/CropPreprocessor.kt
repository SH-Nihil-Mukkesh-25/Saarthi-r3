package ai.saarthi.perception.ocr

import ai.saarthi.overlay.CardPlacement
import ai.saarthi.perception.PixelFrame
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure Kotlin geometric preprocessing for PP-OCRv5 detection and recognition:
 * - Detector: resize long side ≤ 960 px and pad to stride 32.
 * - Recogniser: crop box, rotate 90° when `height > 1.5 * width`, resize to height = 48,
 *   width ≤ 320 (keep aspect, pad right if narrower than minimum width), reusing caller scratch buffers.
 */
object CropPreprocessor {
    const val DET_MAX_LONG_SIDE = 960
    const val DET_STRIDE = 32
    const val REC_TARGET_HEIGHT = 48
    const val REC_MAX_WIDTH = 320
    const val VERTICAL_ASPECT_RATIO = 1.5f
    private const val NEUTRAL_PAD_ARGB = 0xFF727272.toInt()

    data class DetectorDims(
        val targetW: Int,
        val targetH: Int,
        val padW: Int,
        val padH: Int,
        val scale: Float,
    )

    data class CropResult(
        val width: Int,
        val height: Int,
        val buffer: IntArray,
        val rotated90: Boolean,
    )

    fun computeDetectorDims(
        frameW: Int,
        frameH: Int,
        maxLongSide: Int = DET_MAX_LONG_SIDE,
        stride: Int = DET_STRIDE,
    ): DetectorDims? {
        if (frameW <= 0 || frameH <= 0) return null
        val longSide = max(frameW, frameH)
        val scale = if (longSide > maxLongSide) maxLongSide.toFloat() / longSide.toFloat() else 1f
        val targetW = max(1, (frameW * scale).roundToInt())
        val targetH = max(1, (frameH * scale).roundToInt())
        val padW = ((targetW + stride - 1) / stride) * stride
        val padH = ((targetH + stride - 1) / stride) * stride
        return DetectorDims(targetW, targetH, padW, padH, scale)
    }

    fun shouldRotateVertical(boxW: Float, boxH: Float): Boolean =
        boxW > 0f && boxH > VERTICAL_ASPECT_RATIO * boxW

    /**
     * Extracts [box] from [frame] into [scratch] (allocated if null/too small), rotating 90° CCW
     * when `height > 1.5 * width`, resizing to height = [targetHeight], and clamping width ≤ [maxWidth].
     */
    fun cropForRecognition(
        frame: PixelFrame,
        box: CardPlacement.RectF,
        targetHeight: Int = REC_TARGET_HEIGHT,
        maxWidth: Int = REC_MAX_WIDTH,
        scratch: IntArray? = null,
    ): CropResult? {
        if (!frame.isValid || targetHeight <= 0 || maxWidth <= 0) return null
        val l = box.left.coerceIn(0f, (frame.width - 1).toFloat())
        val t = box.top.coerceIn(0f, (frame.height - 1).toFloat())
        val r = box.right.coerceIn(l + 1f, frame.width.toFloat())
        val b = box.bottom.coerceIn(t + 1f, frame.height.toFloat())
        val boxW = r - l
        val boxH = b - t
        if (boxW <= 0f || boxH <= 0f) return null

        val rotated = shouldRotateVertical(boxW, boxH)
        val logicalW = if (rotated) boxH else boxW
        val logicalH = if (rotated) boxW else boxH
        val rawScaledW = ceil(logicalW * targetHeight / logicalH).toInt().coerceAtLeast(1)
        val outW = rawScaledW.coerceAtMost(maxWidth)
        // Keep aspect ratio; pad only when rawScaledW < minWidth (if needed, pad to 1..maxWidth).
        val needed = outW * targetHeight
        val buf = if (scratch != null && scratch.size >= needed) scratch else IntArray(needed)

        for (dy in 0 until targetHeight) {
            val v = (dy + 0.5f) / targetHeight
            for (dx in 0 until outW) {
                if (dx >= rawScaledW) {
                    buf[dy * outW + dx] = NEUTRAL_PAD_ARGB
                    continue
                }
                val u = (dx + 0.5f) / rawScaledW
                val sx: Float
                val sy: Float
                if (!rotated) {
                    sx = l + u * boxW
                    sy = t + v * boxH
                } else {
                    // 90 degrees counter-clockwise: vertical text bottom-to-top or top-to-bottom reading
                    sx = l + v * boxW
                    sy = b - u * boxH
                }
                val ix = sx.toInt().coerceIn(0, frame.width - 1)
                val iy = sy.toInt().coerceIn(0, frame.height - 1)
                buf[dy * outW + dx] = frame.argb[iy * frame.width + ix]
            }
        }
        return CropResult(outW, targetHeight, buf, rotated)
    }
}
