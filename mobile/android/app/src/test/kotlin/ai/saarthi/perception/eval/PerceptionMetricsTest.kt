package ai.saarthi.perception.eval

import ai.saarthi.perception.SyntheticFrames.box
import ai.saarthi.perception.eval.PerceptionMetrics.Counts
import ai.saarthi.perception.eval.PerceptionMetrics.Grounding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Visual intelligence Phase 5b — metric arithmetic on hand-made boxes and strings. */
class PerceptionMetricsTest {

    @Test
    fun matchingIsOneToOneAndThresholded() {
        val truth = listOf(box(0, 0, 100, 100), box(200, 200, 300, 300))
        val predicted = listOf(
            box(0, 0, 100, 100), // exact
            box(5, 5, 105, 105), // duplicate of the first truth box: false positive
            box(200, 200, 260, 300), // IoU 0.6 with the second truth box
            box(500, 500, 600, 600), // nothing there
        )
        val m = PerceptionMetrics.matchBoxes(predicted, truth)
        assertEquals(Counts(tp = 2, fp = 2, fn = 0), m.counts)
        assertEquals(setOf(0, 1), m.truthMatched)
        assertEquals(0.5, m.counts.precision!!, 1e-9)
        assertEquals(1.0, m.counts.recall!!, 1e-9)
    }

    @Test
    fun belowThresholdAndInvalidBoxesNeverMatch() {
        val truth = listOf(box(0, 0, 100, 100), box(10, 10, 10, 20))
        val predicted = listOf(box(0, 0, 40, 100), box(10, 10, 10, 20))
        assertEquals(Counts(0, 2, 2), PerceptionMetrics.matchBoxes(predicted, truth).counts)
        assertEquals(Counts(1, 1, 1), PerceptionMetrics.matchBoxes(predicted, truth, iouThreshold = 0.4f).counts)
    }

    @Test
    fun ratesAreNullWhenUndefined() {
        assertNull(Counts.ZERO.precision)
        assertNull(Counts.ZERO.recall)
        val onlyPredictions = listOf(box(0, 0, 1, 1), box(0, 0, 2, 2), box(0, 0, 3, 3))
        assertEquals(Counts(0, 3, 0), PerceptionMetrics.matchBoxes(onlyPredictions, emptyList()).counts)
    }

    @Test
    fun cerAndWer() {
        assertEquals(0.0, PerceptionMetrics.cer("Settings", "Settings")!!, 0.0)
        assertEquals(1.0 / 8, PerceptionMetrics.cer("Settings", "Setings")!!, 1e-9)
        assertEquals(0.5, PerceptionMetrics.wer("Wi-Fi settings", "Wi-Fi setting")!!, 1e-9)
        assertNull(PerceptionMetrics.cer("", "x"))
        assertNull(PerceptionMetrics.wer("  ", "x"))
        // Tamil: a dropped vowel sign is one code-point error, not a whole-letter error.
        val ref = "அமைப்புகள்"
        val hyp = "அமப்புகள்"
        assertEquals(1.0 / ref.codePointCount(0, ref.length), PerceptionMetrics.cer(ref, hyp)!!, 1e-9)
        // Hindi: extra whitespace is not a word error.
        assertEquals(0.0, PerceptionMetrics.wer("सेटिंग्स खोलें", "सेटिंग्स  खोलें")!!, 0.0)
    }

    @Test
    fun groundingOutcomes() {
        val t = box(0, 0, 100, 100)
        assertEquals(Grounding.CORRECT, PerceptionMetrics.classify(t, box(0, 0, 90, 100)))
        assertEquals(Grounding.WRONG_HIGHLIGHT, PerceptionMetrics.classify(t, box(300, 300, 400, 400)))
        assertEquals(Grounding.MISSED, PerceptionMetrics.classify(t, null))
        assertEquals(Grounding.ABSTAINED_CORRECTLY, PerceptionMetrics.classify(null, null))
        assertEquals(Grounding.FALSE_HIGHLIGHT, PerceptionMetrics.classify(null, t))
    }

    @Test
    fun groundingSummary() {
        val s = PerceptionMetrics.summarize(
            listOf(Grounding.CORRECT, Grounding.CORRECT, Grounding.WRONG_HIGHLIGHT, Grounding.MISSED, Grounding.ABSTAINED_CORRECTLY),
        )
        assertEquals(5, s.n)
        assertEquals(0.6, s.accuracy!!, 1e-9)
        assertEquals(0.2, s.falseHighlightRate!!, 1e-9)
        assertEquals(0.4, s.abstentionRate!!, 1e-9)
        assertNull(PerceptionMetrics.summarize(emptyList()).accuracy)
    }

    @Test
    fun percentiles() {
        val v = listOf(5.0, 1.0, 3.0, 2.0, 4.0)
        assertEquals(3.0, PerceptionMetrics.percentile(v, 50.0)!!, 0.0)
        assertEquals(5.0, PerceptionMetrics.percentile(v, 95.0)!!, 0.0)
        assertEquals(1.0, PerceptionMetrics.percentile(v, 0.0)!!, 0.0)
        assertNull(PerceptionMetrics.percentile(emptyList(), 50.0))
    }
}
