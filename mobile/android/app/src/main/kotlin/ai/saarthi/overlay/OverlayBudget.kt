package ai.saarthi.overlay

/**
 * Phase 1b A1/A2 — how much of the screen Saarthi's solid UI (card, controls) covers. The dim
 * scrim is excluded: it is see-through and never takes touches. Rects are in screen pixels.
 */
object OverlayBudget {
    /** Proposed default-state budget: at most about 15% of the screen height (owner may change). */
    const val DEFAULT_HEIGHT_BUDGET = 0.15f

    fun withinDefaultBudget(heightFraction: Float): Boolean = heightFraction <= DEFAULT_HEIGHT_BUDGET + 1e-4f

    /** Union of the rects' vertical extents, as a share of [screenHeight]. */
    fun heightFraction(rects: List<CardPlacement.RectF>, screenHeight: Float): Float {
        if (screenHeight <= 0f) return 0f
        return union(rects.filter { it.bottom > it.top }.map { it.top to it.bottom }) / screenHeight
    }

    /** Union area of the rects, as a share of the screen area. */
    fun areaFraction(rects: List<CardPlacement.RectF>, screenWidth: Float, screenHeight: Float): Float {
        if (screenWidth <= 0f || screenHeight <= 0f) return 0f
        val valid = rects.filter { it.right > it.left && it.bottom > it.top }
        val ys = valid.flatMap { listOf(it.top, it.bottom) }.distinct().sorted()
        var area = 0f
        for (i in 0 until ys.size - 1) {
            val y0 = ys[i]
            val y1 = ys[i + 1]
            val spans = valid.filter { it.top <= y0 && it.bottom >= y1 }.map { it.left to it.right }
            area += union(spans) * (y1 - y0)
        }
        return area / (screenWidth * screenHeight)
    }

    private fun union(spans: List<Pair<Float, Float>>): Float {
        var total = 0f
        var curStart = Float.NaN
        var curEnd = Float.NaN
        for ((s, e) in spans.sortedBy { it.first }) {
            if (curStart.isNaN() || s > curEnd) {
                if (!curStart.isNaN()) total += curEnd - curStart
                curStart = s
                curEnd = e
            } else if (e > curEnd) {
                curEnd = e
            }
        }
        if (!curStart.isNaN()) total += curEnd - curStart
        return total
    }
}
