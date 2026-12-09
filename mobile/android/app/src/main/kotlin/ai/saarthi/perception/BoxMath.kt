package ai.saarthi.perception

import ai.saarthi.overlay.CardPlacement

/** Visual intelligence Phase 2A — box geometry shared by the detector and fusion. Pure, no Android types. */
object BoxMath {

    fun area(r: CardPlacement.RectF): Float =
        (r.right - r.left).coerceAtLeast(0f) * (r.bottom - r.top).coerceAtLeast(0f)

    fun intersection(a: CardPlacement.RectF, b: CardPlacement.RectF): Float {
        val w = minOf(a.right, b.right) - maxOf(a.left, b.left)
        val h = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        return if (w <= 0f || h <= 0f) 0f else w * h
    }

    fun iou(a: CardPlacement.RectF, b: CardPlacement.RectF): Float {
        val inter = intersection(a, b)
        if (inter == 0f) return 0f
        val union = area(a) + area(b) - inter
        return if (union <= 0f) 0f else inter / union
    }

    /** Share of [inner] that lies inside [outer], 0..1. */
    fun containment(inner: CardPlacement.RectF, outer: CardPlacement.RectF): Float {
        val a = area(inner)
        return if (a <= 0f) 0f else intersection(inner, outer) / a
    }

    /** Finite, positive-area box. */
    fun isValid(r: CardPlacement.RectF?): Boolean =
        r != null && listOf(r.left, r.top, r.right, r.bottom).all { it.isFinite() } && r.right > r.left && r.bottom > r.top

    /** Clips [r] to the screen; null when invalid or entirely off-screen. */
    fun clipToScreen(r: CardPlacement.RectF?, widthPx: Int, heightPx: Int): CardPlacement.RectF? {
        if (!isValid(r) || widthPx <= 0 || heightPx <= 0) return null
        r!!
        val c = CardPlacement.RectF(
            r.left.coerceIn(0f, widthPx.toFloat()),
            r.top.coerceIn(0f, heightPx.toFloat()),
            r.right.coerceIn(0f, widthPx.toFloat()),
            r.bottom.coerceIn(0f, heightPx.toFloat()),
        )
        return if (isValid(c)) c else null
    }
}
