package ai.saarthi.perception

import android.content.Context
import org.json.JSONObject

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

    fun toJson(): String = JSONObject()
        .put("resolveMin", resolveMin.toDouble())
        .put("rivalMargin", rivalMargin.toDouble())
        .put("sameTargetIou", sameTargetIou.toDouble())
        .put("agreementBonus", agreementBonus.toDouble())
        .put("uncoveredTextMin", uncoveredTextMin.toDouble())
        .put("ocrAttachIou", ocrAttachIou.toDouble())
        .put("visualAttachIou", visualAttachIou.toDouble())
        .put("visualDropIou", visualDropIou.toDouble())
        .put("nmsIou", nmsIou.toDouble())
        .put("ocrMinConfidence", ocrMinConfidence.toDouble())
        .put("freshnessMaxAgeMs", freshnessMaxAgeMs)
        .toString(2) + "\n"

    companion object {
        const val ASSET_NAME = "perception_thresholds.json"
        val DEFAULT = PerceptionThresholds()

        fun fromJson(raw: String): PerceptionThresholds {
            val o = JSONObject(raw)
            val d = DEFAULT
            return PerceptionThresholds(
                resolveMin = o.optDouble("resolveMin", d.resolveMin.toDouble()).toFloat(),
                rivalMargin = o.optDouble("rivalMargin", d.rivalMargin.toDouble()).toFloat(),
                sameTargetIou = o.optDouble("sameTargetIou", d.sameTargetIou.toDouble()).toFloat(),
                agreementBonus = o.optDouble("agreementBonus", d.agreementBonus.toDouble()).toFloat(),
                uncoveredTextMin = o.optDouble("uncoveredTextMin", d.uncoveredTextMin.toDouble()).toFloat(),
                ocrAttachIou = o.optDouble("ocrAttachIou", d.ocrAttachIou.toDouble()).toFloat(),
                visualAttachIou = o.optDouble("visualAttachIou", d.visualAttachIou.toDouble()).toFloat(),
                visualDropIou = o.optDouble("visualDropIou", d.visualDropIou.toDouble()).toFloat(),
                nmsIou = o.optDouble("nmsIou", d.nmsIou.toDouble()).toFloat(),
                ocrMinConfidence = o.optDouble("ocrMinConfidence", d.ocrMinConfidence.toDouble()).toFloat(),
                freshnessMaxAgeMs = o.optLong("freshnessMaxAgeMs", d.freshnessMaxAgeMs),
            )
        }

        fun loadFromAssets(context: Context, assetName: String = ASSET_NAME): PerceptionThresholds =
            runCatching {
                context.assets.open(assetName).bufferedReader(Charsets.UTF_8).use { fromJson(it.readText()) }
            }.getOrDefault(DEFAULT)
    }
}
