package ai.saarthi.perception.eval

import ai.saarthi.overlay.CardPlacement
import ai.saarthi.perception.BoxMath

/**
 * Visual intelligence Phase 5b — pure evaluation metrics. Test source only; never shipped.
 *
 * Figures computed here are only as good as the labelled data fed in. Results from SYNTHETIC
 * frames prove the harness, not accuracy.
 */
object PerceptionMetrics {

    const val DEFAULT_IOU = 0.5f

    /** Counts for one detection comparison. Rates are null when undefined (no predictions / no truth). */
    data class Counts(val tp: Int, val fp: Int, val fn: Int) {
        val precision: Double? get() = if (tp + fp == 0) null else tp.toDouble() / (tp + fp)
        val recall: Double? get() = if (tp + fn == 0) null else tp.toDouble() / (tp + fn)

        operator fun plus(o: Counts) = Counts(tp + o.tp, fp + o.fp, fn + o.fn)

        companion object {
            val ZERO = Counts(0, 0, 0)
        }
    }

    /** Result of one-to-one matching; [truthMatched] holds the indices of truth boxes that found a prediction. */
    data class Match(val counts: Counts, val truthMatched: Set<Int>)

    /**
     * Greedy one-to-one matching by descending IoU. A pair counts only at IoU ≥ [iouThreshold].
     * Invalid boxes never match: an invalid prediction is a false positive, an invalid truth box a miss.
     */
    fun matchBoxes(
        predicted: List<CardPlacement.RectF>,
        truth: List<CardPlacement.RectF>,
        iouThreshold: Float = DEFAULT_IOU,
    ): Match {
        val pairs = ArrayList<Triple<Float, Int, Int>>()
        for ((pi, p) in predicted.withIndex()) {
            if (!BoxMath.isValid(p)) continue
            for ((ti, t) in truth.withIndex()) {
                if (!BoxMath.isValid(t)) continue
                val iou = BoxMath.iou(p, t)
                if (iou >= iouThreshold) pairs += Triple(iou, pi, ti)
            }
        }
        pairs.sortWith(compareByDescending<Triple<Float, Int, Int>> { it.first }.thenBy { it.second }.thenBy { it.third })
        val usedP = HashSet<Int>()
        val usedT = HashSet<Int>()
        for ((_, pi, ti) in pairs) {
            if (pi in usedP || ti in usedT) continue
            usedP += pi
            usedT += ti
        }
        return Match(Counts(tp = usedT.size, fp = predicted.size - usedP.size, fn = truth.size - usedT.size), usedT)
    }

    // ---- OCR (ready for when an engine exists; NOT MEASURED until then) ----

    /** Levenshtein distance. */
    fun <T> editDistance(a: List<T>, b: List<T>): Int {
        if (a.isEmpty()) return b.size
        if (b.isEmpty()) return a.size
        var prev = IntArray(b.size + 1) { it }
        var cur = IntArray(b.size + 1)
        for (i in 1..a.size) {
            cur[0] = i
            for (j in 1..b.size) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val t = prev
            prev = cur
            cur = t
        }
        return prev[b.size]
    }

    /** Code points, so Tamil/Devanagari vowel signs and viramas count as their own units. */
    private fun codePoints(s: String): List<Int> = s.codePoints().toArray().toList()

    private fun words(s: String): List<String> = s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

    /** Character error rate over code points; null when the reference is empty. */
    fun cer(reference: String, hypothesis: String): Double? {
        val ref = codePoints(reference)
        return if (ref.isEmpty()) null else editDistance(ref, codePoints(hypothesis)).toDouble() / ref.size
    }

    /** Word error rate on whitespace tokens; null when the reference is empty. */
    fun wer(reference: String, hypothesis: String): Double? {
        val ref = words(reference)
        return if (ref.isEmpty()) null else editDistance(ref, words(hypothesis)).toDouble() / ref.size
    }

    // ---- Grounding (needs a target per item and the pipeline's chosen box) ----

    enum class Grounding {
        /** Target existed and the highlighted box matches it. */
        CORRECT,

        /** Target existed and a different place was highlighted. Worst case for users. */
        WRONG_HIGHLIGHT,

        /** Target existed but the pipeline abstained. Safe, but unhelpful. */
        MISSED,

        /** No target on screen and the pipeline abstained. */
        ABSTAINED_CORRECTLY,

        /** No target on screen but something was highlighted. */
        FALSE_HIGHLIGHT,
    }

    fun classify(
        expected: CardPlacement.RectF?,
        highlighted: CardPlacement.RectF?,
        iouThreshold: Float = DEFAULT_IOU,
    ): Grounding = when {
        expected == null && highlighted == null -> Grounding.ABSTAINED_CORRECTLY
        expected == null -> Grounding.FALSE_HIGHLIGHT
        highlighted == null -> Grounding.MISSED
        BoxMath.isValid(highlighted) && BoxMath.iou(expected, highlighted) >= iouThreshold -> Grounding.CORRECT
        else -> Grounding.WRONG_HIGHLIGHT
    }

    /** Rates over all items; every rate is null when there are no outcomes. */
    data class GroundingSummary(
        val n: Int,
        val accuracy: Double?,
        val falseHighlightRate: Double?,
        val abstentionRate: Double?,
        val counts: Map<Grounding, Int>,
    )

    fun summarize(outcomes: List<Grounding>): GroundingSummary {
        val counts = Grounding.values().associateWith { g -> outcomes.count { it == g } }
        val n = outcomes.size
        fun rate(k: Int): Double? = if (n == 0) null else k.toDouble() / n
        return GroundingSummary(
            n = n,
            accuracy = rate(counts.getValue(Grounding.CORRECT) + counts.getValue(Grounding.ABSTAINED_CORRECTLY)),
            falseHighlightRate = rate(counts.getValue(Grounding.WRONG_HIGHLIGHT) + counts.getValue(Grounding.FALSE_HIGHLIGHT)),
            abstentionRate = rate(counts.getValue(Grounding.MISSED) + counts.getValue(Grounding.ABSTAINED_CORRECTLY)),
            counts = counts,
        )
    }

    /** Nearest-rank percentile; null for an empty list. */
    fun percentile(values: List<Double>, p: Double): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val rank = kotlin.math.ceil(p / 100.0 * sorted.size).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }
}
