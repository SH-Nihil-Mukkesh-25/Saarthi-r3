package ai.saarthi.perception

import ai.saarthi.overlay.CardPlacement

/** SYNTHETIC drawn frames for detector/pipeline tests. Not real screens; results are not accuracy claims. */
object SyntheticFrames {
    const val WHITE = 0xFFFFFFFF.toInt()
    const val DARK = 0xFF202020.toInt()
    const val GREY = 0xFF808080.toInt()

    class Canvas(val w: Int, val h: Int, bg: Int = WHITE) {
        val px = IntArray(w * h) { bg }

        fun rect(l: Int, t: Int, r: Int, b: Int, color: Int = DARK): Canvas {
            for (y in t.coerceAtLeast(0) until b.coerceAtMost(h)) {
                for (x in l.coerceAtLeast(0) until r.coerceAtMost(w)) px[y * w + x] = color
            }
            return this
        }

        fun frame(observation: ObservationId) = PixelFrame(w, h, px.copyOf(), observation)
    }

    fun box(l: Number, t: Number, r: Number, b: Number) = CardPlacement.RectF(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat())

    /** 540×1200 screen: hamburger (top-left), grey panel, wide button, bottom-right icon, a 3 px dot. */
    fun screen(): Canvas = Canvas(540, 1200)
        .rect(20, 40, 68, 48).rect(20, 54, 68, 62).rect(20, 68, 68, 76) // hamburger: 3 bars, 6 px gaps
        .rect(20, 150, 520, 450, GREY) // large panel (not a control)
        .rect(120, 700, 420, 760) // wide button
        .rect(420, 1100, 480, 1160) // icon in bottom bar zone
        .rect(300, 900, 303, 903) // dot (noise)

    val HAMBURGER = box(20, 40, 68, 76)
    val BUTTON = box(120, 700, 420, 760)
    val ICON = box(420, 1100, 480, 1160)
}
