package ai.saarthi.perception

/**
 * Every perception threshold in one place, so calibration (P6) can propose new values without
 * touching code.
 *
 * Defaults equal the values that were hard-coded before this class existed, plus the new OCR
 * fusion thresholds (P4). All values are UNCALIBRATED until a reviewed dataset exists; they are not
 * accuracy claims.
 */
data class PerceptionThresholds(
    /** Minimum fused score for a local visual match to resolve (was ConfidenceEvaluator.RESOLVE_MIN). */
    val resolveMin: Float = 0.55f,
    /** Top-2 scores closer than this (and not the same target) → abstain as AMBIGUOUS. */
    val rivalMargin: Float = 0.15f,
    /** Two candidates with IoU ≥ this are treated as the same target, not rivals. */
    val sameTargetIou: Float = 0.3f,
    /** Bonus when accessibility text and OCR text agree on one candidate. */
    val agreementBonus: Float = 0.1f,
    /** An uncovered OCR line matching the target at least this well makes the evaluator abstain. */
    val uncoveredTextMin: Float = 0.75f,
    /** OCR line attaches to a candidate when IoU ≥ this (or its centre lies inside the candidate). */
    val ocrAttachIou: Float = 0.3f,
    /** Visual region attaches to an accessibility candidate when IoU ≥ this. */
    val visualAttachIou: Float = 0.5f,
    /** Visual region overlapping an accessibility candidate above this (but below attach) is dropped. */
    val visualDropIou: Float = 0.1f,
    /** Non-maximum suppression IoU among visual regions. */
    val nmsIou: Float = 0.5f,
    /** OCR lines below this mean max-probability are dropped by the decoder. */
    val ocrMinConfidence: Float = 0.5f,
    /** Maximum observation age before candidates must be re-perceived (was FreshnessPolicy.DEFAULT_MAX_AGE_MS). */
    val freshnessMaxAgeMs: Long = 10_000L,
) {
    init {
        val unit = listOf(
            resolveMin, rivalMargin, sameTargetIou, agreementBonus, uncoveredTextMin,
            ocrAttachIou, visualAttachIou, visualDropIou, nmsIou, ocrMinConfidence,
        )
        require(unit.all { it in 0f..1f }) { "perception thresholds must lie in 0..1" }
        require(visualDropIou <= visualAttachIou) { "visualDropIou must not exceed visualAttachIou" }
        require(freshnessMaxAgeMs > 0) { "freshnessMaxAgeMs must be positive" }
    }

    companion object {
        val DEFAULT = PerceptionThresholds()
    }
}
