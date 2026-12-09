package ai.saarthi.perception

import ai.saarthi.net.model.TargetSpecDto
import ai.saarthi.resolve.StepResolver

/**
 * Visual intelligence Phase 2A — decides whether fused local evidence identifies a step's target.
 *
 * score = textMatch × sourceWeight × interactivityWeight (+ agreement bonus), in 0..1.
 * - textMatch compares the spec's labels with the candidate's device-side label/OCR text.
 * - sourceWeight trusts accessibility text more than OCR text (OCR text is scaled by engine confidence).
 * - A candidate with no text (unlabelled visual region) scores 0: it can never be resolved locally.
 *   Such regions are only offered to a later, consented selection step (Phase 3).
 * - The winner must carry on-device pixel evidence (OCR or visual); accessibility-only matches stay
 *   StepResolver's decision.
 * - Only highlightable candidates compete ([PerceptionCandidate.isHighlightable]): OCR alone never
 *   authorises a highlight.
 * - Uncovered text: when the target text is visible (OCR) but on no highlightable candidate, the
 *   evaluator abstains instead of picking some other candidate.
 * - Resolve only when the best score ≥ resolveMin and no non-overlapping rival is within the rival
 *   margin; otherwise AMBIGUOUS (with rivals) or NOT_FOUND (abstain).
 * - Text comparison is script-aware ([LabelNormalizer]).
 *
 * Thresholds come from [PerceptionThresholds]; the defaults mirror StepResolver's (0.55 / 0.15) and
 * are UNCALIBRATED placeholders until the genuine-screenshot benchmark exists.
 */
object ConfidenceEvaluator {
    /** Compile-time copy of [PerceptionThresholds.resolveMin]'s default (used in const contexts). */
    const val RESOLVE_MIN = 0.55f
    val AMBIGUITY_MARGIN: Float get() = PerceptionThresholds.DEFAULT.rivalMargin

    data class Scored(val candidate: PerceptionCandidate, val score: Float)

    fun evaluate(
        spec: TargetSpecDto,
        fused: EvidenceFuser.Fused,
        thresholds: PerceptionThresholds = PerceptionThresholds.DEFAULT,
    ): PerceptionResolution {
        val wanted = (spec.labels + spec.textAny + spec.descAny)
            .map { LabelNormalizer.normalize(it) }
            .filter { it.isNotEmpty() }
            .distinct()
        if (wanted.isEmpty()) return abstain("no_target_text")

        val inScope = fused.candidates
            .filter { it.visible && BoxMath.isValid(it.boundsPx) }
            .filter { spec.packageName == null || it.observation.packageName == spec.packageName }
        val scored = inScope
            .filter { it.isHighlightable }
            .map { Scored(it, score(it, wanted, thresholds)) }
            .filter { it.score > 0f }
            .sortedByDescending { it.score }

        // Target text visible on screen but on no highlightable candidate: we cannot tell which
        // control it belongs to, so abstain rather than highlight something else.
        val uncovered = inScope.any { c ->
            !c.isHighlightable && c.provenance.any { e ->
                e.source == EvidenceSource.LOCAL_OCR && !e.text.isNullOrBlank() &&
                    e.score >= thresholds.ocrMinConfidence &&
                    textMatch(e.text, wanted) >= thresholds.uncoveredTextMin
            }
        }
        if (uncovered) return abstain("uncovered_text")

        if (scored.isEmpty()) return abstain("no_text_match")
        val best = scored[0]
        if (best.score < thresholds.resolveMin) return abstain("below_threshold")
        // Level 1 (StepResolver) already judged accessibility-only evidence; Level 2 never overrides it
        // without on-device pixel evidence of its own.
        if (best.candidate.sources.none {
                it == EvidenceSource.LOCAL_OCR ||
                    it == EvidenceSource.LOCAL_VISION ||
                    it == EvidenceSource.LOCAL_LEARNED_DETECTOR
            }
        ) {
            return abstain("no_pixel_evidence")
        }

        val rivals = scored.drop(1).filter {
            best.score - it.score < thresholds.rivalMargin &&
                BoxMath.iou(best.candidate.boundsPx!!, it.candidate.boundsPx!!) < thresholds.sameTargetIou
        }
        val runnerUp = scored.drop(1).firstOrNull()?.score ?: 0f
        val margin = best.score - runnerUp
        if (rivals.isNotEmpty()) {
            return PerceptionResolution(
                status = PerceptionResolution.Status.AMBIGUOUS,
                target = null,
                alternatives = (listOf(best) + rivals).map { it.candidate.copy(localConfidence = it.score, ambiguityMargin = margin) },
                level = PerceptionResolution.Level.LOCAL_VISUAL,
                reason = "close_tie",
            )
        }
        return PerceptionResolution(
            status = PerceptionResolution.Status.RESOLVED,
            target = best.candidate.copy(localConfidence = best.score, ambiguityMargin = margin),
            level = PerceptionResolution.Level.LOCAL_VISUAL,
            reason = "local_match",
        )
    }

    fun score(
        c: PerceptionCandidate,
        wanted: List<String>,
        thresholds: PerceptionThresholds = PerceptionThresholds.DEFAULT,
    ): Float {
        val a11yText = c.provenance.filter { it.source == EvidenceSource.ACCESSIBILITY }.mapNotNull { it.text }
        val ocr = c.provenance.filter { it.source == EvidenceSource.LOCAL_OCR && !it.text.isNullOrBlank() }

        val a11yMatch = a11yText.maxOfOrNull { textMatch(it, wanted) } ?: 0f
        val ocrMatch = ocr.maxOfOrNull { textMatch(it.text!!, wanted) * it.score.coerceIn(0f, 1f) } ?: 0f

        val textScore = maxOf(a11yMatch * A11Y_WEIGHT, ocrMatch * OCR_WEIGHT)
        if (textScore <= 0f) return 0f
        val agree = if (a11yMatch > 0f && ocrMatch > 0f) thresholds.agreementBonus else 0f
        return ((textScore * interactivityWeight(c.interactivity)) + agree).coerceIn(0f, 1f)
    }

    fun interactivityWeight(i: Interactivity): Float = when (i) {
        Interactivity.A11Y_CLICKABLE, Interactivity.A11Y_ANCESTOR -> 1f
        Interactivity.VISUAL_CONTROL -> 0.9f
        Interactivity.A11Y_SCROLLABLE -> 0.6f
        Interactivity.TEXT_ONLY -> 0.7f
        Interactivity.UNKNOWN -> 0.6f
    }

    /** 1 exact, 0.85 whole-word inside, 0.75 near-exact spelling, else 0. Script-aware word edges. */
    fun textMatch(raw: String, wanted: List<String>): Float {
        val t = LabelNormalizer.normalize(raw)
        if (t.isEmpty()) return 0f
        var best = 0f
        for (w in wanted) {
            val s = when {
                t == w || stripped(t) == stripped(w) && stripped(w).isNotEmpty() -> 1f
                containsWord(t, w) -> 0.85f
                StepResolver.normalizedEditSimilarity(stripped(t), stripped(w)) >= 0.85f -> 0.75f
                else -> 0f
            }
            if (s > best) best = s
        }
        return best
    }

    private const val A11Y_WEIGHT = 1f
    private const val OCR_WEIGHT = 0.9f

    private fun stripped(s: String) = s.replace(Regex("[^\\p{L}\\p{M}\\p{N}]"), "")

    private fun containsWord(haystack: String, needle: String): Boolean =
        needle.isNotEmpty() && Regex("(?<![\\p{L}\\p{M}])${Regex.escape(needle)}(?![\\p{L}\\p{M}])").containsMatchIn(haystack)

    private fun abstain(reason: String) = PerceptionResolution(
        status = PerceptionResolution.Status.NOT_FOUND,
        target = null,
        level = PerceptionResolution.Level.LOCAL_VISUAL,
        reason = "abstain:$reason",
    )
}
