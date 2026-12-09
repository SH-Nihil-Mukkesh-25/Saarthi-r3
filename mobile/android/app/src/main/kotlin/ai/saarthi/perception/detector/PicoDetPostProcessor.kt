package ai.saarthi.perception.detector

import ai.saarthi.overlay.CardPlacement
import ai.saarthi.perception.BoxMath
import ai.saarthi.perception.EvidenceSource
import ai.saarthi.perception.VisualRegion

/**
 * Decodes PP-PicoDet NCNN flat detection tensors (`outDims = [cols, rows]`, `cols >= 6`,
 * rows of `[classId, score, x1, y1, x2, y2]` in input or normalized `[0..1]` space)
 * into capped, NMS-filtered [VisualRegion] proposals with [EvidenceSource.LOCAL_LEARNED_DETECTOR].
 */
object PicoDetPostProcessor {
    const val DEFAULT_MIN_SCORE = 0.35f
    const val DEFAULT_NMS_IOU = 0.5f
    const val DEFAULT_MAX_DETECTIONS = 64
    const val MIN_BOX_PX = 4f

    val CLASSES: List<VisualRegion.Kind> = listOf(
        VisualRegion.Kind.BUTTON,
        VisualRegion.Kind.ICON_BUTTON,
        VisualRegion.Kind.TEXT_FIELD,
        VisualRegion.Kind.CHECKBOX,
        VisualRegion.Kind.TAB,
        VisualRegion.Kind.MENU,
        VisualRegion.Kind.OTHER,
    )

    fun mapClass(classId: Int): VisualRegion.Kind =
        CLASSES.getOrElse(classId) { VisualRegion.Kind.OTHER }

    fun decode(
        raw: FloatArray,
        cols: Int,
        rows: Int,
        inputW: Int,
        inputH: Int,
        frameW: Int,
        frameH: Int,
        minScore: Float = DEFAULT_MIN_SCORE,
        nmsIou: Float = DEFAULT_NMS_IOU,
        maxDetections: Int = DEFAULT_MAX_DETECTIONS,
    ): List<VisualRegion> {
        if (cols < 6 || rows <= 0 || inputW <= 0 || inputH <= 0 || frameW <= 0 || frameH <= 0) {
            return emptyList()
        }
        val needed = cols * rows
        if (raw.size < needed) return emptyList()

        val candidates = ArrayList<VisualRegion>()
        for (r in 0 until rows) {
            val base = r * cols
            val clsId = raw[base].toInt()
            val score = raw[base + 1]
            if (!score.isFinite() || score < minScore) continue

            var x1 = raw[base + 2]
            var y1 = raw[base + 3]
            var x2 = raw[base + 4]
            var y2 = raw[base + 5]
            if (!x1.isFinite() || !y1.isFinite() || !x2.isFinite() || !y2.isFinite()) continue

            // Support normalized [0..1] coordinates as well as input-pixel coordinates.
            val looksNormalized = maxOf(x1, y1, x2, y2) <= 1.05f && minOf(x1, y1, x2, y2) >= -0.05f
            val sx = if (looksNormalized) frameW.toFloat() else frameW.toFloat() / inputW.toFloat()
            val sy = if (looksNormalized) frameH.toFloat() else frameH.toFloat() / inputH.toFloat()

            x1 = (x1 * sx).coerceIn(0f, frameW.toFloat())
            y1 = (y1 * sy).coerceIn(0f, frameH.toFloat())
            x2 = (x2 * sx).coerceIn(0f, frameW.toFloat())
            y2 = (y2 * sy).coerceIn(0f, frameH.toFloat())

            if (x2 - x1 < MIN_BOX_PX || y2 - y1 < MIN_BOX_PX) continue

            candidates += VisualRegion(
                boxPx = CardPlacement.RectF(x1, y1, x2, y2),
                kind = mapClass(clsId),
                score = score.coerceIn(0f, 1f),
                source = EvidenceSource.LOCAL_LEARNED_DETECTOR,
            )
        }

        val sorted = candidates.sortedWith(
            compareByDescending<VisualRegion> { it.score }
                .thenBy { it.boxPx.top }
                .thenBy { it.boxPx.left },
        )
        val kept = ArrayList<VisualRegion>(minOf(sorted.size, maxDetections))
        for (cand in sorted) {
            if (kept.size >= maxDetections) break
            if (kept.none { BoxMath.iou(it.boxPx, cand.boxPx) > nmsIou }) {
                kept += cand
            }
        }
        return kept
    }
}
