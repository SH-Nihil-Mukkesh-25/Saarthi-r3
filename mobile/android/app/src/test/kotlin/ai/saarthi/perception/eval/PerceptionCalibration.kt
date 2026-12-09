package ai.saarthi.perception.eval

import ai.saarthi.net.model.TargetSpecDto
import ai.saarthi.overlay.CardPlacement
import ai.saarthi.perception.ConfidenceEvaluator
import ai.saarthi.perception.EvidenceFuser
import ai.saarthi.perception.PerceptionResolution
import ai.saarthi.perception.PerceptionThresholds
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

/**
 * Confidence calibration tooling (P6) in the test/eval harness.
 *
 * Computes reliability curves, Expected Calibration Error (ECE), per-language / per-control-type
 * splits, and a grid sweep over [PerceptionThresholds.resolveMin] and [PerceptionThresholds.rivalMargin]
 * minimizing false-highlight rate subject to recall >= `recallFloor`.
 *
 * Proposals are written ONLY to an explicit private directory outside the repository root — never
 * back into git automatically. Without a reviewed dataset, defaults stay unchanged (`NOT MEASURED`).
 */
object PerceptionCalibration {

    data class CalibrationSample(
        val confidence: Float,
        val correct: Boolean,
        val resolved: Boolean,
        val abstained: Boolean,
        val falseHighlight: Boolean,
        val language: String,
        val controlType: String,
    )

    data class ReliabilityBin(
        val lower: Float,
        val upper: Float,
        val count: Int,
        val meanConfidence: Double,
        val empiricalAccuracy: Double,
    )

    data class SplitMetrics(
        val total: Int,
        val groundingAccuracy: Double,
        val falseHighlightRate: Double,
        val abstentionRate: Double,
    )

    data class SweepCase(
        val spec: TargetSpecDto,
        val fused: EvidenceFuser.Fused,
        val expectedBoxPx: CardPlacement.RectF?,
        val language: String = "en",
        val controlType: String = "BUTTON",
    )

    data class CalibrationReport(
        val proposedThresholds: PerceptionThresholds,
        val overall: SplitMetrics,
        val byLanguage: Map<String, SplitMetrics>,
        val byControlType: Map<String, SplitMetrics>,
        val reliabilityBins: List<ReliabilityBin>,
        val expectedCalibrationError: Double,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("thresholds", JSONObject(proposedThresholds.toJson()))
            .put("overall", splitJson(overall))
            .put("by_language", JSONObject().apply { byLanguage.forEach { (k, v) -> put(k, splitJson(v)) } })
            .put("by_control_type", JSONObject().apply { byControlType.forEach { (k, v) -> put(k, splitJson(v)) } })
            .put("ece", expectedCalibrationError)
            .put(
                "reliability_bins",
                JSONArray().apply {
                    for (b in reliabilityBins) {
                        put(
                            JSONObject()
                                .put("lower", b.lower.toDouble())
                                .put("upper", b.upper.toDouble())
                                .put("count", b.count)
                                .put("mean_confidence", b.meanConfidence)
                                .put("empirical_accuracy", b.empiricalAccuracy),
                        )
                    }
                },
            )

        private fun splitJson(s: SplitMetrics) = JSONObject()
            .put("total", s.total)
            .put("grounding_accuracy", s.groundingAccuracy)
            .put("false_highlight_rate", s.falseHighlightRate)
            .put("abstention_rate", s.abstentionRate)
    }

    fun reliabilityCurve(samples: List<CalibrationSample>, bins: Int = 10): List<ReliabilityBin> {
        require(bins > 0) { "bins must be positive" }
        val resolved = samples.filter { it.resolved }
        val step = 1f / bins
        return (0 until bins).map { i ->
            val lo = i * step
            val hi = if (i == bins - 1) 1.0001f else (i + 1) * step
            val bucket = resolved.filter { it.confidence in lo..<hi }
            if (bucket.isEmpty()) {
                ReliabilityBin(lo, minOf(1f, (i + 1) * step), 0, 0.0, 0.0)
            } else {
                ReliabilityBin(
                    lower = lo,
                    upper = minOf(1f, (i + 1) * step),
                    count = bucket.size,
                    meanConfidence = bucket.map { it.confidence.toDouble() }.average(),
                    empiricalAccuracy = bucket.count { it.correct }.toDouble() / bucket.size,
                )
            }
        }
    }

    fun expectedCalibrationError(samples: List<CalibrationSample>, bins: Int = 10): Double {
        val resolved = samples.filter { it.resolved }
        if (resolved.isEmpty()) return 0.0
        val curve = reliabilityCurve(resolved, bins)
        val n = resolved.size.toDouble()
        return curve.sumOf { b ->
            if (b.count == 0) 0.0 else (b.count / n) * abs(b.empiricalAccuracy - b.meanConfidence)
        }
    }

    fun summarizeSplits(samples: List<CalibrationSample>): SplitMetrics {
        if (samples.isEmpty()) return SplitMetrics(0, 0.0, 0.0, 0.0)
        val n = samples.size.toDouble()
        return SplitMetrics(
            total = samples.size,
            groundingAccuracy = samples.count { it.correct } / n,
            falseHighlightRate = samples.count { it.falseHighlight } / n,
            abstentionRate = samples.count { it.abstained } / n,
        )
    }

    fun evaluateCases(
        cases: List<SweepCase>,
        thresholds: PerceptionThresholds,
        iouThreshold: Float = PerceptionMetrics.DEFAULT_IOU,
    ): List<Pair<SweepCase, CalibrationSample>> = cases.map { c ->
        val res = ConfidenceEvaluator.evaluate(c.spec, c.fused, thresholds)
        val highlighted = if (res.status == PerceptionResolution.Status.RESOLVED) res.target?.boundsPx else null
        val outcome = PerceptionMetrics.classify(c.expectedBoxPx, highlighted, iouThreshold)
        val conf = res.target?.localConfidence ?: 0f
        val sample = CalibrationSample(
            confidence = conf,
            correct = outcome == PerceptionMetrics.Grounding.CORRECT ||
                outcome == PerceptionMetrics.Grounding.ABSTAINED_CORRECTLY,
            resolved = highlighted != null,
            abstained = highlighted == null,
            falseHighlight = outcome == PerceptionMetrics.Grounding.WRONG_HIGHLIGHT ||
                outcome == PerceptionMetrics.Grounding.FALSE_HIGHLIGHT,
            language = c.language,
            controlType = c.controlType,
        )
        c to sample
    }

    fun sweepThresholds(
        cases: List<SweepCase>,
        base: PerceptionThresholds = PerceptionThresholds.DEFAULT,
        recallFloor: Double = 0.70,
        resolveMinGrid: List<Float> = listOf(0.45f, 0.50f, 0.55f, 0.60f, 0.65f, 0.70f, 0.75f, 0.80f),
        rivalMarginGrid: List<Float> = listOf(0.05f, 0.10f, 0.15f, 0.20f, 0.25f),
    ): CalibrationReport {
        require(cases.isNotEmpty()) { "calibration sweep requires at least one case" }
        var bestThresholds = base
        var bestPairs = evaluateCases(cases, base)
        var bestFalseHighlight = Double.MAX_VALUE
        var bestAccuracy = -1.0

        val positiveTotal = cases.count { it.expectedBoxPx != null }.toDouble()

        for (rMin in resolveMinGrid) {
            for (margin in rivalMarginGrid) {
                val cand = base.copy(resolveMin = rMin, rivalMargin = margin)
                val pairs = evaluateCases(cases, cand)
                val samples = pairs.map { it.second }
                val summary = summarizeSplits(samples)
                val recall = if (positiveTotal == 0.0) {
                    1.0
                } else {
                    pairs.count { (c, s) -> c.expectedBoxPx != null && s.resolved && s.correct } / positiveTotal
                }
                if (recall < recallFloor) continue
                if (summary.falseHighlightRate < bestFalseHighlight ||
                    (summary.falseHighlightRate == bestFalseHighlight && summary.groundingAccuracy > bestAccuracy)
                ) {
                    bestFalseHighlight = summary.falseHighlightRate
                    bestAccuracy = summary.groundingAccuracy
                    bestThresholds = cand
                    bestPairs = pairs
                }
            }
        }

        val finalSamples = bestPairs.map { it.second }
        return CalibrationReport(
            proposedThresholds = bestThresholds,
            overall = summarizeSplits(finalSamples),
            byLanguage = finalSamples.groupBy { it.language }.mapValues { (_, v) -> summarizeSplits(v) }.toSortedMap(),
            byControlType = finalSamples.groupBy { it.controlType }.mapValues { (_, v) -> summarizeSplits(v) }.toSortedMap(),
            reliabilityBins = reliabilityCurve(finalSamples),
            expectedCalibrationError = expectedCalibrationError(finalSamples),
        )
    }

    /**
     * Writes a proposed [PerceptionThresholds] JSON file strictly to a private folder outside [repoRoot].
     */
    fun writeProposedThresholds(outFile: File, thresholds: PerceptionThresholds, repoRoot: File) {
        require(!PerceptionEval.isInside(outFile, repoRoot)) {
            "refusing to write proposed perception_thresholds.json inside git repository: $outFile"
        }
        outFile.parentFile?.mkdirs()
        outFile.writeText(thresholds.toJson(), Charsets.UTF_8)
    }
}
