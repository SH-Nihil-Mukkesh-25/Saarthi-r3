package ai.saarthi.overlay

/**
 * U8 — pure geometry for window A (spotlight): a scrim over the whole screen with a fully clear,
 * rounded cut-out around the target, outlined by the amber ring. Bounds always come from the
 * accessibility tree / on-device text boxes (see docs/OVERLAY_ARCHITECTURE.md), never from a model.
 */
object SpotlightGeometry {
    data class Spotlight(
        val cutout: CardPlacement.RectF,
        val cornerRadiusPx: Float,
        val ringStrokePx: Float,
    )

    private const val MIN_CUTOUT_DP = 48f

    /** Null when the target is empty or entirely outside the view: then no scrim and no ring is drawn. */
    fun compute(
        target: CardPlacement.RectF,
        viewWidth: Float,
        viewHeight: Float,
        density: Float,
        tokens: OverlayTokens = OverlayTokens.current,
    ): Spotlight? {
        if (target.right <= target.left || target.bottom <= target.top) return null
        if (target.right <= 0f || target.bottom <= 0f || target.left >= viewWidth || target.top >= viewHeight) return null
        val pad = tokens.spotlightPaddingDp * density
        val minSize = MIN_CUTOUT_DP * density
        val cx = (target.left + target.right) / 2f
        val cy = (target.top + target.bottom) / 2f
        val halfW = maxOf(target.right - target.left + pad * 2f, minSize) / 2f
        val halfH = maxOf(target.bottom - target.top + pad * 2f, minSize) / 2f
        val cut = CardPlacement.RectF(
            (cx - halfW).coerceAtLeast(0f),
            (cy - halfH).coerceAtLeast(0f),
            (cx + halfW).coerceAtMost(viewWidth),
            (cy + halfH).coerceAtMost(viewHeight),
        )
        return Spotlight(cut, tokens.ringCornerRadiusDp * density, tokens.ringThicknessDp * density)
    }

    fun scrimAlpha(tokens: OverlayTokens = OverlayTokens.current): Int = tokens.scrimAlpha255

    /** Warm ink tone (not pure black) at the clamped scrim opacity. */
    fun scrimColor(tokens: OverlayTokens = OverlayTokens.current): Int =
        (scrimAlpha(tokens) shl 24) or (SaarthiTokens.LIGHT.ink and 0xFFFFFF)
}
