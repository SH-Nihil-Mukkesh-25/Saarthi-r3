package ai.saarthi.overlay

import kotlin.math.hypot

/**
 * The line between the instruction card and the target.
 *
 * A full-length line crossed several rows of the app on the phone and read as
 * pointing at the wrong control (Phase 1b A7). Only a short stub is drawn,
 * ending at the target and pointing back toward the card. When the card is
 * already next to the target no stub is drawn.
 */
object ConnectorStub {
    data class Segment(val startX: Float, val startY: Float, val endX: Float, val endY: Float)

    fun segment(fromX: Float, fromY: Float, toX: Float, toY: Float, maxLenPx: Float): Segment? {
        val dx = fromX - toX
        val dy = fromY - toY
        val dist = hypot(dx, dy)
        if (dist <= maxLenPx || maxLenPx <= 0f) return null
        val k = maxLenPx / dist
        return Segment(toX + dx * k, toY + dy * k, toX, toY)
    }
}
