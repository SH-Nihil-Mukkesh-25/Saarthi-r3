package ai.saarthi.overlay

/** U17b: where the orb starts (last spot the user left it, else the default), kept fully on screen. */
object OrbPlacement {
    fun start(saved: Pair<Int, Int>?, default: Pair<Int, Int>, size: Int, safe: CardPlacement.RectF): Pair<Int, Int> {
        val (x, y) = saved ?: default
        return AssistantPlacement.clamp(x, y, size, size, safe)
    }

    /** TalkBack "Move to the other side": drag is not possible with TalkBack, so offer a jump. */
    fun otherSide(x: Int, size: Int, safe: CardPlacement.RectF, density: Float): Int {
        val margin = AssistantPlacement.snapMarginPx(density)
        val centre = x + size / 2f
        val mid = (safe.left + safe.right) / 2f
        return if (centre < mid) (safe.right - size - margin).toInt() else (safe.left + margin).toInt()
    }
}
