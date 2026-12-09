package ai.saarthi.perception

import ai.saarthi.overlay.CardPlacement
import kotlin.math.ceil

/**
 * Visual intelligence P8 — fail-closed OCR redaction coverage verification and solid-fill masking.
 *
 * Rules:
 * - Redaction coverage is verified ONLY when:
 *   1. [OcrEngine.verifiedForRedaction] is true.
 *   2. [ocr] is [OcrResult.Success] (no timeout or inference error).
 *   3. `ocr.observationId` matches [frame.observation] exactly (non-null), and any per-line
 *      `observationId` matches as well.
 *   4. Every OCR line meets `[thresholds.ocrMinConfidence]`.
 * - Every OCR text box not belonging to a submitted candidate is masked with SOLID OPAQUE FILL
 *   ([SOLID_MASK_ARGB], never blur) before any image could leave the device.
 * - Any failure fails closed (no image may leave the device).
 */
object OcrRedactionCoverage {
    const val SOLID_MASK_ARGB: Int = 0xFF000000.toInt()

    sealed interface CoverageResult {
        data class Verified(
            val nonCandidateBoxes: List<CardPlacement.RectF>,
            val candidateBoxes: List<CardPlacement.RectF>,
        ) : CoverageResult

        data class FailedClosed(val reason: String) : CoverageResult
    }

    fun verify(
        frame: PixelFrame,
        engine: OcrEngine?,
        ocr: OcrResult?,
        submittedCandidates: List<PerceptionCandidate>,
        thresholds: PerceptionThresholds = PerceptionThresholds.DEFAULT,
    ): CoverageResult {
        if (!frame.isValid) return CoverageResult.FailedClosed("invalid_frame")
        if (engine == null) return CoverageResult.FailedClosed("no_ocr_engine")
        if (!engine.verifiedForRedaction) return CoverageResult.FailedClosed("engine_not_verified_for_redaction")
        if (ocr !is OcrResult.Success) {
            val why = (ocr as? OcrResult.Failure)?.reason?.name?.lowercase() ?: "null"
            return CoverageResult.FailedClosed("ocr_not_success:$why")
        }
        if (ocr.observationId == null || ocr.observationId != frame.observation) {
            return CoverageResult.FailedClosed("ocr_observation_mismatch")
        }
        if (ocr.lines.any { it.observationId != null && it.observationId != frame.observation }) {
            return CoverageResult.FailedClosed("ocr_line_observation_mismatch")
        }
        if (ocr.lines.any { it.confidence < thresholds.ocrMinConfidence }) {
            return CoverageResult.FailedClosed("ocr_confidence_below_threshold")
        }

        val sx = frame.width.toFloat() / frame.observation.displayWidthPx.coerceAtLeast(1)
        val sy = frame.height.toFloat() / frame.observation.displayHeightPx.coerceAtLeast(1)
        val candBoxesFrame = submittedCandidates
            .filter { it.visible && BoxMath.isValid(it.boundsPx) }
            .map { r ->
                val b = r.boundsPx!!
                CardPlacement.RectF(b.left * sx, b.top * sy, b.right * sx, b.bottom * sy)
            }

        val nonCandidate = ArrayList<CardPlacement.RectF>()
        val candidateOwned = ArrayList<CardPlacement.RectF>()
        for (line in ocr.lines) {
            if (!BoxMath.isValid(line.boxPx)) continue
            val belongsToCandidate = candBoxesFrame.any { EvidenceFuser.ocrAttaches(line.boxPx, it, thresholds) }
            if (belongsToCandidate) {
                candidateOwned += line.boxPx
            } else {
                nonCandidate += line.boxPx
            }
        }
        return CoverageResult.Verified(nonCandidate, candidateOwned)
    }

    /**
     * Paints solid opaque [color] across every rectangle in [boxes] clipped to `[0, width) x [0, height)`.
     */
    fun solidFillBoxes(
        pixels: IntArray,
        width: Int,
        height: Int,
        boxes: List<CardPlacement.RectF>,
        offsetX: Int = 0,
        offsetY: Int = 0,
        color: Int = SOLID_MASK_ARGB,
    ): Int {
        var filledCount = 0
        for (b in boxes) {
            val l = (b.left - offsetX).toInt().coerceIn(0, width)
            val t = (b.top - offsetY).toInt().coerceIn(0, height)
            val r = ceil(b.right - offsetX).toInt().coerceIn(l, width)
            val btm = ceil(b.bottom - offsetY).toInt().coerceIn(t, height)
            if (r <= l || btm <= t) continue
            for (y in t until btm) {
                val row = y * width
                for (x in l until r) {
                    pixels[row + x] = color
                }
            }
            filledCount++
        }
        return filledCount
    }

    fun verifyAndMaskFullFrame(
        frame: PixelFrame,
        engine: OcrEngine?,
        ocr: OcrResult?,
        submittedCandidates: List<PerceptionCandidate>,
        thresholds: PerceptionThresholds = PerceptionThresholds.DEFAULT,
    ): Pair<CoverageResult, IntArray?> {
        val coverage = verify(frame, engine, ocr, submittedCandidates, thresholds)
        if (coverage !is CoverageResult.Verified) return coverage to null
        val masked = frame.argb.copyOf()
        solidFillBoxes(masked, frame.width, frame.height, coverage.nonCandidateBoxes)
        return coverage to masked
    }
}
