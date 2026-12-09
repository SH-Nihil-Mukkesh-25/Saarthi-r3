package ai.saarthi.perception

import ai.saarthi.perception.PerceptionFixtures.obs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Visual intelligence Phase 5c — stage timing plumbing (numbers only; fake clocks). */
class PerceptionTimingTest {

    private class Clock(var ns: Long = 0L, private val step: Long = 0L) {
        fun read(): Long = ns.also { ns += step }
    }

    private class Root(override val key: Any) : OverlayFreeCapture.HideableRoot {
        override var alpha: Float = 1f
        val waiters = ArrayList<() -> Unit>()
        override fun isAttached() = true
        override fun onNextFrameCommitted(onCommitted: () -> Unit) {
            waiters += onCommitted
        }
    }

    private class Scheduler : OverlayFreeCapture.CaptureScheduler {
        val frames = ArrayList<() -> Unit>()
        override fun postDelayed(delayMs: Long, r: () -> Unit): () -> Unit = {}
        override fun afterNextFrame(r: () -> Unit) {
            frames += r
        }
    }

    @Test
    fun transparentDurationIsHideToRestore() {
        val clock = Clock()
        val root = Root("card")
        val scheduler = Scheduler()
        var ok: ((Int) -> Unit)? = null
        val capture = OverlayFreeCapture<Int>(
            roots = { listOf(root) },
            scheduler = scheduler,
            requestScreenshot = { s, _ -> ok = s },
            discard = {},
            clockNs = clock::read,
        )
        clock.ns = 1_000_000L
        capture.start {}
        assertNull("unknown while the session runs", capture.lastTransparentNs)
        root.waiters.single()()
        scheduler.frames.single()()
        clock.ns = 43_000_000L
        ok!!(7)
        assertEquals(42_000_000L, capture.lastTransparentNs)
        assertEquals(42.0, PerceptionStageTimings.ms(capture.lastTransparentNs!!), 1e-9)
        assertEquals(1f, root.alpha)
    }

    @Test
    fun nothingHiddenMeansNoTransparentDuration() {
        val capture = OverlayFreeCapture<Int>(
            roots = { emptyList() },
            scheduler = Scheduler(),
            requestScreenshot = { s, _ -> s(1) },
            discard = {},
            clockNs = Clock(step = 5L)::read,
        )
        capture.start {}
        assertNull(capture.lastTransparentNs)
    }

    @Test
    fun pipelineReportsStageDurationsAndSkipsThemOnReuse() {
        val o = obs(w = 540, h = 1200)
        val p = LocalVisualPipeline(ocr = null, proposer = HeuristicRegionProposer(), sdkInt = 34, clockNs = Clock(step = 1_000L)::read)
        val first = p.analyze(SyntheticFrames.screen().frame(o), emptyList(), o, 1_000L, emptySet())
        assertTrue(first.ocrNs > 0 && first.detectorNs > 0 && first.fusionNs > 0)
        val o2 = o.copy(frameSeq = 2L, capturedAtMs = 1_100L)
        val second = p.analyze(SyntheticFrames.screen().frame(o2), emptyList(), o2, 1_100L, emptySet())
        assertTrue(second.reusedPreviousFrame)
        assertEquals(0L, second.ocrNs)
        assertEquals(0L, second.detectorNs)
        assertTrue("fusion always runs", second.fusionNs > 0)
    }

    @Test
    fun noSinkIsInstalledByDefault() {
        assertNull(PerceptionDiagnostics.timingSink)
    }
}
