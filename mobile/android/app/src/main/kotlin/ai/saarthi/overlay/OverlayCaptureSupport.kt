package ai.saarthi.overlay

import ai.saarthi.perception.OverlayFreeCapture
import android.os.Build
import android.os.Handler
import android.view.Choreographer
import android.view.View

/**
 * Android hooks for [OverlayFreeCapture] (Android 11–13 overlay-free screenshots).
 *
 * Alpha 0 (not visibility) keeps the window attached and still drawn, so a transparent frame is actually
 * produced and committed; `ViewTreeObserver.registerFrameCommitCallback` (API 29+) reports it.
 */
class ViewCaptureRoot(private val view: View) : OverlayFreeCapture.HideableRoot {
    override val key: Any get() = view

    override var alpha: Float
        get() = view.alpha
        set(value) {
            view.alpha = value
        }

    override fun isAttached(): Boolean = view.isAttachedToWindow && view.windowToken != null

    override fun onNextFrameCommitted(onCommitted: () -> Unit) {
        // Below API 29 there is no commit signal: never report one, so the capture times out (fail-closed).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            view.viewTreeObserver.registerFrameCommitCallback { view.post { onCommitted() } }
        }
        view.invalidate()
    }
}

/** Main-thread scheduler: [Handler] delays and [Choreographer] vsync callbacks. */
class AndroidCaptureScheduler(private val handler: Handler) : OverlayFreeCapture.CaptureScheduler {
    override fun postDelayed(delayMs: Long, r: () -> Unit): () -> Unit {
        val runnable = Runnable { r() }
        handler.postDelayed(runnable, delayMs)
        return { handler.removeCallbacks(runnable) }
    }

    override fun afterNextFrame(r: () -> Unit) {
        Choreographer.getInstance().postFrameCallback { handler.post { r() } }
    }
}
