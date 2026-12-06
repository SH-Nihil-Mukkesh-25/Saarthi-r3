package ai.saarthi.resolve

import ai.saarthi.overlay.CardPlacement
import android.graphics.RectF
import kotlin.math.abs

/**
 * Pure P-6 live-tracking decision helper: keeps highlighted overlay boxes aligned locally when
 * TYPE_WINDOW_CONTENT_CHANGED shifts element bounds without calling the backend again.
 */
object LiveBoundsTracker {

    data class BoundsUpdateDecision(
        val bounds: CardPlacement.RectF?,
        val shouldUpdateOverlayLocally: Boolean,
        val shouldCallBackend: Boolean,
    )

    fun realignOnContentChanged(
        previousBounds: CardPlacement.RectF?,
        updatedBounds: CardPlacement.RectF?,
        initialScreenSent: Boolean,
        triggeredByContentChangeOnly: Boolean,
        jitterTolerancePx: Float = 1.5f,
    ): BoundsUpdateDecision {
        if (updatedBounds == null) {
            return BoundsUpdateDecision(
                bounds = null,
                shouldUpdateOverlayLocally = false,
                shouldCallBackend = !triggeredByContentChangeOnly || !initialScreenSent,
            )
        }
        val moved = previousBounds == null ||
            abs(previousBounds.left - updatedBounds.left) > jitterTolerancePx ||
            abs(previousBounds.top - updatedBounds.top) > jitterTolerancePx ||
            abs(previousBounds.right - updatedBounds.right) > jitterTolerancePx ||
            abs(previousBounds.bottom - updatedBounds.bottom) > jitterTolerancePx

        val suppressRpc = triggeredByContentChangeOnly && initialScreenSent
        return BoundsUpdateDecision(
            bounds = updatedBounds,
            shouldUpdateOverlayLocally = moved,
            shouldCallBackend = !suppressRpc,
        )
    }

    fun realignAndroidRectsOnContentChanged(
        previousBounds: RectF?,
        updatedBounds: RectF?,
        initialScreenSent: Boolean,
        triggeredByContentChangeOnly: Boolean,
        jitterTolerancePx: Float = 1.5f,
    ): BoundsUpdateDecision = realignOnContentChanged(
        previousBounds = previousBounds?.let { CardPlacement.RectF(it.left, it.top, it.right, it.bottom) },
        updatedBounds = updatedBounds?.let { CardPlacement.RectF(it.left, it.top, it.right, it.bottom) },
        initialScreenSent = initialScreenSent,
        triggeredByContentChangeOnly = triggeredByContentChangeOnly,
        jitterTolerancePx = jitterTolerancePx,
    )
}
