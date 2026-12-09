package ai.saarthi.perception

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lifecycle of Android 11–13 overlay-free capture: hide → frame commit → vsync → capture → verify → restore. */
class OverlayFreeCaptureTest {

    private class FakeRoot(override val key: Any, initialAlpha: Float = 1f) : OverlayFreeCapture.HideableRoot {
        var attached = true
        var throwOnAlpha = false
        val commitWaiters = ArrayList<() -> Unit>()
        private var a = initialAlpha
        override var alpha: Float
            get() = a
            set(v) {
                if (throwOnAlpha) throw IllegalStateException("detached")
                a = v
            }
        override fun isAttached() = attached
        override fun onNextFrameCommitted(onCommitted: () -> Unit) {
            commitWaiters += onCommitted
        }
        fun commit() = commitWaiters.toList().also { commitWaiters.clear() }.forEach { it() }
    }

    /** Manual clock: delayed tasks run on [advance]; frame callbacks run on [frame]. */
    private class FakeScheduler : OverlayFreeCapture.CaptureScheduler {
        var t = 0L
        val delayed = ArrayList<Pair<Long, () -> Unit>>()
        val frames = ArrayList<() -> Unit>()
        override fun postDelayed(delayMs: Long, r: () -> Unit): () -> Unit {
            val e = (t + delayMs) to r
            delayed += e
            return { delayed.remove(e) }
        }
        override fun afterNextFrame(r: () -> Unit) {
            frames += r
        }
        fun advance(ms: Long) {
            t += ms
            delayed.filter { it.first <= t }.forEach { delayed.remove(it); it.second() }
        }
        fun frame() = frames.toList().also { frames.clear() }.forEach { it() }
    }

    private class Shot(val id: Int)

    private class Harness(var roots: MutableList<FakeRoot>) {
        val scheduler = FakeScheduler()
        val discarded = ArrayList<Shot>()
        var requests = 0
        var alphasAtRequest: List<Float> = emptyList()
        var onOk: ((Shot) -> Unit)? = null
        var onFail: ((Int) -> Unit)? = null
        var throwOnRequest = false
        val outcomes = ArrayList<OverlayFreeCapture.Outcome<Shot>>()
        val capture = OverlayFreeCapture<Shot>(
            roots = { roots },
            scheduler = scheduler,
            requestScreenshot = { ok, fail ->
                requests++
                alphasAtRequest = roots.map { it.alpha }
                if (throwOnRequest) throw RuntimeException("binder")
                onOk = ok
                onFail = fail
            },
            discard = { discarded += it },
        )
        fun start() = capture.start { outcomes += it }
    }

    @Test
    fun cleanCaptureHidesUntilFramesCommitThenRestores() {
        val a = FakeRoot("card", 0.9f)
        val b = FakeRoot("ring")
        val h = Harness(mutableListOf(a, b))
        h.start()
        assertEquals(listOf(0f, 0f), listOf(a.alpha, b.alpha))
        assertEquals(0, h.requests)
        a.commit()
        assertEquals("waits for every root", 0, h.requests)
        b.commit()
        assertEquals("waits one more vsync", 0, h.requests)
        h.scheduler.frame()
        assertEquals(1, h.requests)
        assertEquals("overlay fully transparent when the screenshot is taken", listOf(0f, 0f), h.alphasAtRequest)
        h.onOk!!(Shot(1))
        assertEquals(1, h.outcomes.size)
        assertTrue(h.outcomes.single() is OverlayFreeCapture.Outcome.Clean)
        assertEquals(listOf(0.9f, 1f), listOf(a.alpha, b.alpha))
        assertFalse(h.capture.isActive)
        assertTrue("timers cancelled", h.scheduler.delayed.isEmpty())
    }

    @Test
    fun noOverlayAttachedCapturesDirectly() {
        val detached = FakeRoot("bubble").apply { attached = false }
        val h = Harness(mutableListOf(detached))
        h.start()
        assertEquals(1, h.requests)
        assertEquals(1f, detached.alpha)
        h.onOk!!(Shot(1))
        assertTrue(h.outcomes.single() is OverlayFreeCapture.Outcome.Clean)
    }

    @Test
    fun screenshotFailureRestoresAndReportsCode() {
        val a = FakeRoot("card")
        val h = Harness(mutableListOf(a))
        h.start(); a.commit(); h.scheduler.frame()
        h.onFail!!(3) // e.g. secure window
        assertEquals(OverlayFreeCapture.Outcome.Failed(OverlayFreeCapture.FailReason.SCREENSHOT_FAILED, 3), h.outcomes.single())
        assertEquals(1f, a.alpha)
    }

    @Test
    fun exceptionWhileRequestingRestores() {
        val a = FakeRoot("card")
        val h = Harness(mutableListOf(a)).apply { throwOnRequest = true }
        h.start(); a.commit(); h.scheduler.frame()
        assertEquals(OverlayFreeCapture.Outcome.Failed(OverlayFreeCapture.FailReason.EXCEPTION), h.outcomes.single())
        assertEquals(1f, a.alpha)
    }

    @Test
    fun exceptionWhileHidingRestoresTheRootsAlreadyHidden() {
        val a = FakeRoot("card", 0.7f)
        val bad = FakeRoot("ring").apply { throwOnAlpha = true }
        val h = Harness(mutableListOf(a, bad))
        h.start()
        assertEquals(OverlayFreeCapture.Outcome.Failed(OverlayFreeCapture.FailReason.EXCEPTION), h.outcomes.single())
        assertEquals(0.7f, a.alpha)
        assertEquals(0, h.requests)
    }

    @Test
    fun watchdogRestoresAndLateScreenshotIsDiscarded() {
        val a = FakeRoot("card")
        val h = Harness(mutableListOf(a))
        h.start(); a.commit(); h.scheduler.frame()
        h.scheduler.advance(OverlayFreeCapture.DEFAULT_TIMEOUT_MS)
        assertEquals(OverlayFreeCapture.Outcome.Failed(OverlayFreeCapture.FailReason.TIMEOUT), h.outcomes.single())
        assertEquals(1f, a.alpha)
        val late = Shot(7)
        h.onOk!!(late)
        assertEquals(listOf(late), h.discarded)
        assertEquals("callback fires exactly once", 1, h.outcomes.size)
    }

    @Test
    fun frameThatNeverCommitsAbortsWithoutCapturing() {
        val a = FakeRoot("card")
        val h = Harness(mutableListOf(a))
        h.start()
        h.scheduler.advance(OverlayFreeCapture.DEFAULT_COMMIT_TIMEOUT_MS)
        assertEquals(OverlayFreeCapture.Outcome.Failed(OverlayFreeCapture.FailReason.COMMIT_TIMEOUT), h.outcomes.single())
        assertEquals(0, h.requests)
        assertEquals(1f, a.alpha)
        a.commit(); h.scheduler.frame() // a late commit must not start a capture
        assertEquals(0, h.requests)
    }

    @Test
    fun overlayShownDuringCaptureIsContaminatedAndDiscarded() {
        val a = FakeRoot("card")
        val h = Harness(mutableListOf(a))
        h.start(); a.commit(); h.scheduler.frame()
        h.roots.add(FakeRoot("new-ring")) // guidance drew a new window meanwhile
        val shot = Shot(2)
        h.onOk!!(shot)
        assertEquals(OverlayFreeCapture.Outcome.Failed(OverlayFreeCapture.FailReason.CONTAMINATED), h.outcomes.single())
        assertEquals(listOf(shot), h.discarded)
        assertEquals(1f, a.alpha)
    }

    @Test
    fun alphaResetByOtherCodeDuringCaptureIsContaminated() {
        val a = FakeRoot("card")
        val h = Harness(mutableListOf(a))
        h.start(); a.commit(); h.scheduler.frame()
        a.alpha = 1f // e.g. an animation
        h.onOk!!(Shot(3))
        assertEquals(OverlayFreeCapture.Outcome.Failed(OverlayFreeCapture.FailReason.CONTAMINATED), h.outcomes.single())
    }

    @Test
    fun secondStartWhileActiveIsBusyAndDoesNotDisturbTheFirst() {
        val a = FakeRoot("card")
        val h = Harness(mutableListOf(a))
        h.start()
        val second = ArrayList<OverlayFreeCapture.Outcome<Shot>>()
        h.capture.start { second += it }
        assertEquals(listOf(OverlayFreeCapture.Outcome.Failed(OverlayFreeCapture.FailReason.BUSY)), second)
        assertEquals(0f, a.alpha)
        a.commit(); h.scheduler.frame(); h.onOk!!(Shot(1))
        assertTrue(h.outcomes.single() is OverlayFreeCapture.Outcome.Clean)
        assertEquals(1f, a.alpha)
        // Reusable after finishing.
        h.start(); a.commit(); h.scheduler.frame(); h.onOk!!(Shot(2))
        assertEquals(2, h.outcomes.size)
    }

    @Test
    fun detachedRootIsStillRestoredWithoutError() {
        val a = FakeRoot("card", 0.5f)
        val h = Harness(mutableListOf(a))
        h.start(); a.commit(); h.scheduler.frame()
        h.onFail!!(1)
        assertEquals(0.5f, a.alpha)
    }
}
