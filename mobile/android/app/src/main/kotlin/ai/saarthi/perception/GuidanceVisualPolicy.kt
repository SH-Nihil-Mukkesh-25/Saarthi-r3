package ai.saarthi.perception

import ai.saarthi.overlay.CardPlacement

/**
 * Visual intelligence Phase 4 — the only door from perception into the guidance overlay.
 *
 * [accept] decides whether a Level-2 (local) or Level-3 (cloud-selected) resolution may become the
 * step's visual target. [revalidate] runs immediately before every draw against a fresh observation.
 * Accessibility (Level 1) results never come through here: the existing StepResolver path owns them.
 * Pure Kotlin; no Android types.
 */
object GuidanceVisualPolicy {
    /** Same bar as [ConfidenceEvaluator.RESOLVE_MIN]; uncalibrated until genuine screenshots are measured. */
    const val MIN_LOCAL_CONFIDENCE = ConfidenceEvaluator.RESOLVE_MIN
    const val MIN_CLOUD_SELECTION_CONFIDENCE = 0.6f

    enum class Rejection {
        NOT_RESOLVED, ACCESSIBILITY_LEVEL, NO_TARGET, NO_DEVICE_GEOMETRY, AMBIGUOUS, LOW_CONFIDENCE,
        LOW_CLOUD_CONFIDENCE, CLOUD_WITHOUT_LOCAL_EVIDENCE,

        /** P4: OCR text alone never authorises a highlight. */
        OCR_ONLY,
    }

    sealed interface Decision {
        data class Accept(val candidate: PerceptionCandidate) : Decision
        data class Reject(val reason: Rejection) : Decision
    }

    fun accept(res: PerceptionResolution): Decision {
        if (res.status != PerceptionResolution.Status.RESOLVED) return Decision.Reject(Rejection.NOT_RESOLVED)
        if (res.level == PerceptionResolution.Level.ACCESSIBILITY) return Decision.Reject(Rejection.ACCESSIBILITY_LEVEL)
        val t = res.target ?: return Decision.Reject(Rejection.NO_TARGET)
        if (!BoxMath.isValid(t.boundsPx)) return Decision.Reject(Rejection.NO_DEVICE_GEOMETRY)
        if (!t.isHighlightable) return Decision.Reject(Rejection.OCR_ONLY)
        // ConfidenceEvaluator already reports non-overlapping close rivals as AMBIGUOUS (status check above);
        // overlapping duplicates (a label inside its own button) are one target, not ambiguity.
        if (res.alternatives.isNotEmpty()) return Decision.Reject(Rejection.AMBIGUOUS)
        return when (res.level) {
            PerceptionResolution.Level.LOCAL_VISUAL ->
                if (t.localConfidence < MIN_LOCAL_CONFIDENCE) Decision.Reject(Rejection.LOW_CONFIDENCE) else Decision.Accept(t)
            PerceptionResolution.Level.CLOUD_VISION -> when {
                t.sources.none { it != EvidenceSource.CLOUD_VISION } -> Decision.Reject(Rejection.CLOUD_WITHOUT_LOCAL_EVIDENCE)
                (t.modelSelectionConfidence ?: 0f) < MIN_CLOUD_SELECTION_CONFIDENCE -> Decision.Reject(Rejection.LOW_CLOUD_CONFIDENCE)
                else -> Decision.Accept(t)
            }
            PerceptionResolution.Level.ACCESSIBILITY -> Decision.Reject(Rejection.ACCESSIBILITY_LEVEL)
        }
    }

    /** A target accepted for one guidance step. */
    data class VisualTarget(val candidate: PerceptionCandidate, val stepIndex: Int)

    /**
     * Immediately before drawing: same step, fresh against [current], valid geometry. Returns the box to
     * draw or the reason to drop the target (callers then clear it; nothing stale is ever redrawn).
     */
    fun revalidate(
        target: VisualTarget,
        currentStep: Int,
        current: ObservationId,
        nowMs: Long,
        insets: CardPlacement.Insets = CardPlacement.Insets(),
    ): CandidateValidator.Result {
        if (target.stepIndex != currentStep) {
            return CandidateValidator.Result.Rejected(CandidateValidator.RejectReason.STALE, stale = StaleReason.SCREEN_CHANGED)
        }
        return CandidateValidator.validate(target.candidate, current, nowMs, insets)
    }
}
