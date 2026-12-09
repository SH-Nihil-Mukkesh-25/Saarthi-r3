package ai.saarthi.perception

import ai.saarthi.overlay.CardPlacement
import ai.saarthi.overlay.TargetGeometryValidator

/**
 * Visual intelligence Phase 1 — the gate between perception and the overlay.
 *
 * A candidate may be highlighted only if it (1) is fresh against the current observation,
 * (2) has device-owned geometry, (3) is visible, and (4) passes [TargetGeometryValidator].
 * The overlay consumes only [Result.Validated.box].
 */
object CandidateValidator {

    enum class RejectReason { STALE, NO_DEVICE_GEOMETRY, NOT_VISIBLE, GEOMETRY }

    sealed interface Result {
        data class Validated(val candidate: PerceptionCandidate, val box: CardPlacement.RectF) : Result

        data class Rejected(
            val reason: RejectReason,
            val stale: StaleReason? = null,
            val geometry: TargetGeometryValidator.Reason? = null,
        ) : Result
    }

    fun validate(
        candidate: PerceptionCandidate,
        current: ObservationId,
        nowMs: Long,
        insets: CardPlacement.Insets = CardPlacement.Insets(),
        keyboardTopPx: Float? = null,
        inGuidedWindow: Boolean = true,
        maxAgeMs: Long = FreshnessPolicy.DEFAULT_MAX_AGE_MS,
    ): Result {
        val freshness = FreshnessPolicy.check(candidate, current, nowMs, maxAgeMs)
        if (freshness is Freshness.Stale) return Result.Rejected(RejectReason.STALE, stale = freshness.reason)
        val box = candidate.boundsPx ?: return Result.Rejected(RejectReason.NO_DEVICE_GEOMETRY)
        if (!candidate.visible) return Result.Rejected(RejectReason.NOT_VISIBLE)
        return when (
            val g = TargetGeometryValidator.validate(
                box,
                current.displayWidthPx.toFloat(),
                current.displayHeightPx.toFloat(),
                insets,
                keyboardTopPx = keyboardTopPx,
                nodeVisibleToUser = true,
                inGuidedWindow = inGuidedWindow,
                snapshotIsCurrent = true,
            )
        ) {
            is TargetGeometryValidator.Result.Valid -> Result.Validated(candidate, g.box)
            is TargetGeometryValidator.Result.Invalid -> Result.Rejected(RejectReason.GEOMETRY, geometry = g.reason)
        }
    }
}
