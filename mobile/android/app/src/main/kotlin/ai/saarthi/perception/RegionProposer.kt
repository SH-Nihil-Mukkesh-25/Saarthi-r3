package ai.saarthi.perception

import ai.saarthi.overlay.CardPlacement
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Visual intelligence Phase 2A — on-device proposals for controls the accessibility tree may not expose.
 *
 * Proposals carry device-owned pixel geometry and an *uncalibrated prior* score; they are never
 * highlighted on their own (see [ConfidenceEvaluator]: an unlabelled visual region cannot resolve a step).
 */
data class VisualRegion(
    val boxPx: CardPlacement.RectF,
    val kind: Kind,
    /** Heuristic prior in 0..0.5; not a probability. */
    val score: Float,
    /** Which on-device proposer produced the box (heuristic or learned detector); kept as provenance. */
    val source: EvidenceSource = EvidenceSource.LOCAL_VISION,
) {
    init {
        require(source == EvidenceSource.LOCAL_VISION || source == EvidenceSource.LOCAL_LEARNED_DETECTOR) {
            "visual regions come only from on-device proposers"
        }
    }

    enum class Kind { ICON, BUTTON, ICON_BUTTON, TEXT_FIELD, CHECKBOX, TAB, MENU, OTHER }
}

interface RegionProposer {
    val id: String

    /** Blocking; call from a worker thread. [textBoxes] are OCR line boxes to exclude (text is OCR's job). */
    fun propose(frame: PixelFrame, textBoxes: List<CardPlacement.RectF> = emptyList()): List<VisualRegion>
}

/**
 * Model-free detector: downscaled luminance → edge mask → dilation (joins icon strokes) →
 * 8-connected components → shape filters. No model asset, no native code, O(pixels).
 *
 * Detects compact high-contrast blobs (icon-like) and wide bordered shapes (button-like). Known limits:
 * low-contrast controls, controls drawn as plain text (left to OCR), and busy image backgrounds
 * (many false blobs; scores stay low and nothing is highlighted from this alone).
 */
class HeuristicRegionProposer(
    private val maxGridEdge: Int = 480,
    private val edgeThreshold: Int = 40,
    private val dilateCells: Int = 2,
    private val maxProposals: Int = 40,
) : RegionProposer {
    override val id: String = "heuristic-v1"

    override fun propose(frame: PixelFrame, textBoxes: List<CardPlacement.RectF>): List<VisualRegion> {
        if (!frame.isValid) return emptyList()
        val step = maxOf(1, ceil(maxOf(frame.width, frame.height).toDouble() / maxGridEdge).toInt())
        val gw = frame.width / step
        val gh = frame.height / step
        if (gw < 3 || gh < 3) return emptyList()

        val lum = luminanceGrid(frame, step, gw, gh)
        val edge = BooleanArray(gw * gh)
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                val i = y * gw + x
                val dx = if (x + 1 < gw) abs(lum[i + 1] - lum[i]) else 0
                val dy = if (y + 1 < gh) abs(lum[i + gw] - lum[i]) else 0
                if (maxOf(dx, dy) > edgeThreshold) edge[i] = true
            }
        }
        val dilated = dilate(edge, gw, gh, dilateCells)
        val labels = IntArray(gw * gh)
        val boxes = label(dilated, labels, gw, gh)

        // Tight bounds from undilated edge cells of each component.
        val minX = IntArray(boxes) { Int.MAX_VALUE }
        val minY = IntArray(boxes) { Int.MAX_VALUE }
        val maxX = IntArray(boxes) { -1 }
        val maxY = IntArray(boxes) { -1 }
        val count = IntArray(boxes)
        for (i in edge.indices) {
            if (!edge[i]) continue
            val l = labels[i] - 1
            if (l < 0) continue
            val x = i % gw
            val y = i / gw
            if (x < minX[l]) minX[l] = x
            if (y < minY[l]) minY[l] = y
            if (x > maxX[l]) maxX[l] = x
            if (y > maxY[l]) maxY[l] = y
            count[l]++
        }

        val minDim = minOf(frame.width, frame.height).toFloat()
        val out = ArrayList<VisualRegion>()
        for (l in 0 until boxes) {
            if (count[l] < MIN_EDGE_CELLS || maxX[l] < 0) continue
            // Edge cells sit on the transition, so +1 cell on the far side covers the shape.
            val box = CardPlacement.RectF(
                (minX[l] * step).toFloat(),
                (minY[l] * step).toFloat(),
                ((maxX[l] + 2) * step).toFloat().coerceAtMost(frame.width.toFloat()),
                ((maxY[l] + 2) * step).toFloat().coerceAtMost(frame.height.toFloat()),
            )
            val region = classify(box, minDim, frame.height.toFloat()) ?: continue
            if (textBoxes.any { BoxMath.containment(region.boxPx, it) >= TEXT_COVER }) continue
            out += region
        }
        return out
            .sortedWith(compareByDescending<VisualRegion> { it.score }.thenBy { it.boxPx.top }.thenBy { it.boxPx.left })
            .take(maxProposals)
    }

    private fun classify(box: CardPlacement.RectF, minDim: Float, screenH: Float): VisualRegion? {
        val w = box.right - box.left
        val h = box.bottom - box.top
        if (w <= 0f || h <= 0f) return null
        val minSide = MIN_SIDE_FRAC * minDim
        val aspect = w / h
        val inBar = box.bottom <= BAR_ZONE * screenH || box.top >= (1f - BAR_ZONE) * screenH
        val zoneBonus = if (inBar) 0.05f else 0f
        return when {
            w >= minSide && h >= minSide && w <= ICON_MAX_FRAC * minDim && h <= ICON_MAX_FRAC * minDim &&
                aspect in 0.5f..2f -> {
                val square = if (aspect in 0.8f..1.25f) 0.1f else 0f
                VisualRegion(box, VisualRegion.Kind.ICON, (0.35f + square + zoneBonus).coerceAtMost(0.5f))
            }
            h >= BUTTON_MIN_H_FRAC * minDim && h <= BUTTON_MAX_H_FRAC * minDim && aspect > 2f && aspect <= 10f &&
                w <= 0.95f * minDim -> VisualRegion(box, VisualRegion.Kind.BUTTON, (0.3f + zoneBonus).coerceAtMost(0.5f))
            else -> null
        }
    }

    private fun luminanceGrid(frame: PixelFrame, step: Int, gw: Int, gh: Int): IntArray {
        val out = IntArray(gw * gh)
        for (gy in 0 until gh) {
            for (gx in 0 until gw) {
                var sum = 0
                var n = 0
                val y0 = gy * step
                val x0 = gx * step
                for (y in y0 until minOf(y0 + step, frame.height)) {
                    val row = y * frame.width
                    for (x in x0 until minOf(x0 + step, frame.width)) {
                        val c = frame.argb[row + x]
                        // Rec. 601 luma, integer.
                        sum += (299 * ((c shr 16) and 0xFF) + 587 * ((c shr 8) and 0xFF) + 114 * (c and 0xFF)) / 1000
                        n++
                    }
                }
                out[gy * gw + gx] = if (n == 0) 0 else sum / n
            }
        }
        return out
    }

    private fun dilate(src: BooleanArray, gw: Int, gh: Int, r: Int): BooleanArray {
        if (r <= 0) return src.copyOf()
        // Separable: horizontal then vertical.
        val tmp = BooleanArray(src.size)
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                if (!src[y * gw + x]) continue
                for (dx in -r..r) {
                    val nx = x + dx
                    if (nx in 0 until gw) tmp[y * gw + nx] = true
                }
            }
        }
        val out = BooleanArray(src.size)
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                if (!tmp[y * gw + x]) continue
                for (dy in -r..r) {
                    val ny = y + dy
                    if (ny in 0 until gh) out[ny * gw + x] = true
                }
            }
        }
        return out
    }

    /** 8-connected labelling with an explicit stack; labels are 1-based. Returns the component count. */
    private fun label(mask: BooleanArray, labels: IntArray, gw: Int, gh: Int): Int {
        var next = 0
        val stack = IntArray(mask.size)
        for (start in mask.indices) {
            if (!mask[start] || labels[start] != 0) continue
            next++
            var sp = 0
            stack[sp++] = start
            labels[start] = next
            while (sp > 0) {
                val i = stack[--sp]
                val x = i % gw
                val y = i / gw
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny !in 0 until gh) continue
                    for (dx in -1..1) {
                        val nx = x + dx
                        if (nx !in 0 until gw) continue
                        val j = ny * gw + nx
                        if (mask[j] && labels[j] == 0) {
                            labels[j] = next
                            stack[sp++] = j
                        }
                    }
                }
            }
        }
        return next
    }

    companion object {
        const val MIN_EDGE_CELLS = 6
        const val MIN_SIDE_FRAC = 0.02f
        const val ICON_MAX_FRAC = 0.16f
        const val BUTTON_MIN_H_FRAC = 0.03f
        const val BUTTON_MAX_H_FRAC = 0.2f
        const val BAR_ZONE = 0.12f
        const val TEXT_COVER = 0.6f
    }
}
