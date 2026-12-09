package ai.saarthi.perception.ocr

import ai.saarthi.overlay.CardPlacement
import kotlin.math.max
import kotlin.math.min

/**
 * Pure Kotlin DBNet post-processor for PP-OCRv5 detection probability maps.
 *
 * Parameters match PP-OCRv5 mobile defaults:
 * - [binaryThresh] = 0.3f
 * - [boxThresh] = 0.6f
 * - [unclipRatio] = 1.5f
 * - [minBoxPx] = 3f
 * - [maxBoxes] = 100
 *
 * Boxes are returned in original frame pixels, sorted top-to-bottom then left-to-right.
 */
object DbPostProcessor {
    const val DEFAULT_BINARY_THRESH = 0.3f
    const val DEFAULT_BOX_THRESH = 0.6f
    const val DEFAULT_UNCLIP_RATIO = 1.5f
    const val DEFAULT_MIN_BOX_PX = 3f
    const val DEFAULT_MAX_BOXES = 100

    data class DetectedBox(
        val boxPx: CardPlacement.RectF,
        val score: Float,
    )

    fun extractBoxes(
        probMap: FloatArray,
        mapW: Int,
        mapH: Int,
        resizeScale: Float,
        frameW: Int,
        frameH: Int,
        binaryThresh: Float = DEFAULT_BINARY_THRESH,
        boxThresh: Float = DEFAULT_BOX_THRESH,
        unclipRatio: Float = DEFAULT_UNCLIP_RATIO,
        minBoxPx: Float = DEFAULT_MIN_BOX_PX,
        maxBoxes: Int = DEFAULT_MAX_BOXES,
    ): List<DetectedBox> {
        if (mapW <= 0 || mapH <= 0 || probMap.size < mapW * mapH) return emptyList()
        if (resizeScale <= 0f || frameW <= 0 || frameH <= 0) return emptyList()

        val binary = BooleanArray(mapW * mapH)
        for (i in 0 until mapW * mapH) {
            binary[i] = probMap[i] > binaryThresh
        }

        val labels = IntArray(mapW * mapH)
        val stack = IntArray(mapW * mapH)
        val out = ArrayList<DetectedBox>()
        val invScale = 1f / resizeScale

        for (start in binary.indices) {
            if (!binary[start] || labels[start] != 0) continue
            val compId = out.size + 1
            var sp = 0
            stack[sp++] = start
            labels[start] = compId

            var minX = mapW
            var minY = mapH
            var maxX = -1
            var maxY = -1
            var probSum = 0.0
            var count = 0

            while (sp > 0) {
                val idx = stack[--sp]
                val x = idx % mapW
                val y = idx / mapW
                if (x < minX) minX = x
                if (y < minY) minY = y
                if (x > maxX) maxX = x
                if (y > maxY) maxY = y
                probSum += probMap[idx].coerceIn(0f, 1f)
                count++

                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny !in 0 until mapH) continue
                    for (dx in -1..1) {
                        val nx = x + dx
                        if (nx !in 0 until mapW) continue
                        val j = ny * mapW + nx
                        if (binary[j] && labels[j] == 0) {
                            labels[j] = compId
                            stack[sp++] = j
                        }
                    }
                }
            }

            if (count == 0 || maxX < minX || maxY < minY) continue
            val meanScore = (probSum / count).toFloat()
            if (meanScore < boxThresh) continue

            val bw = (maxX - minX + 1).toFloat()
            val bh = (maxY - minY + 1).toFloat()
            val area = bw * bh
            val perimeter = 2f * (bw + bh)
            // DBNet Vatti-style unclip distance: d = area * unclip_ratio / perimeter
            val d = if (perimeter > 0f && unclipRatio > 1f) {
                (area * (unclipRatio - 1f) / perimeter).coerceAtLeast(0f)
            } else {
                0f
            }

            val left = ((minX - d) * invScale).coerceIn(0f, frameW.toFloat())
            val top = ((minY - d) * invScale).coerceIn(0f, frameH.toFloat())
            val right = ((maxX + 1f + d) * invScale).coerceIn(0f, frameW.toFloat())
            val bottom = ((maxY + 1f + d) * invScale).coerceIn(0f, frameH.toFloat())

            val wPx = right - left
            val hPx = bottom - top
            if (min(wPx, hPx) < minBoxPx || max(wPx, hPx) <= 0f) continue

            out += DetectedBox(CardPlacement.RectF(left, top, right, bottom), meanScore)
        }

        return sortTopToBottomLeftToRight(out).take(maxBoxes)
    }

    /**
     * Orders reading boxes top-to-bottom, then left-to-right for boxes sharing the same horizontal band.
     */
    fun sortTopToBottomLeftToRight(boxes: List<DetectedBox>): List<DetectedBox> {
        if (boxes.size <= 1) return boxes
        val sortedByY = boxes.sortedWith(compareBy<DetectedBox> { it.boxPx.top }.thenBy { it.boxPx.left })
        val result = ArrayList<DetectedBox>(sortedByY.size)
        val lineGroup = ArrayList<DetectedBox>()
        var lineAnchorTop = sortedByY[0].boxPx.top
        var lineAnchorHeight = (sortedByY[0].boxPx.bottom - sortedByY[0].boxPx.top).coerceAtLeast(1f)

        for (b in sortedByY) {
            val h = (b.boxPx.bottom - b.boxPx.top).coerceAtLeast(1f)
            val rowTol = min(lineAnchorHeight, h) * 0.5f
            if (lineGroup.isEmpty() || kotlin.math.abs(b.boxPx.top - lineAnchorTop) <= rowTol) {
                lineGroup += b
            } else {
                result.addAll(lineGroup.sortedBy { it.boxPx.left })
                lineGroup.clear()
                lineGroup += b
                lineAnchorTop = b.boxPx.top
                lineAnchorHeight = h
            }
        }
        if (lineGroup.isNotEmpty()) {
            result.addAll(lineGroup.sortedBy { it.boxPx.left })
        }
        return result
    }
}
