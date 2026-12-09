package ai.saarthi.perception

/**
 * Overlay-free screenshot capture for Android 11–13, where `takeScreenshot` captures the whole display
 * including Saarthi's own overlay windows (API 34+ uses `takeScreenshotOfWindow` instead and does not
 * come through here).
 *
 * Sequence (all on the main thread, never blocking it):
 * 1. Every attached Saarthi overlay root is made fully transparent (alpha 0; windows stay attached, so no
 *    relayout and no lost window state).
 * 2. Wait until each hidden root has committed a frame with alpha 0, then one more vsync so the compositor
 *    has latched those frames.
 * 3. Request the screenshot.
 * 4. On the result, verify the same roots are attached and still at alpha 0. Otherwise the result is
 *    discarded as CONTAMINATED.
 * 5. Restore every root's alpha exactly once, on success, failure, timeout or exception.
 *
 * Only [Outcome.Clean] carries a screenshot. Every uncertainty fails closed: the caller gets no pixels.
 * A screenshot that arrives after the session finished (e.g. after the watchdog) is handed to [discard].
 * Pure Kotlin with injected platform hooks, so the lifecycle is unit-tested on the JVM.
 */
class OverlayFreeCapture<T>(
    private val roots: () -> List<HideableRoot>,
    private val scheduler: CaptureScheduler,
    private val requestScreenshot: (onSuccess: (T) -> Unit, onFailure: (Int) -> Unit) -> Unit,
    private val discard: (T) -> Unit,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val commitTimeoutMs: Long = DEFAULT_COMMIT_TIMEOUT_MS,
    private val clockNs: () -> Long = System::nanoTime,
) {
    /** One overlay window root. [key] identifies it across calls (identity of the view). */
    interface HideableRoot {
        val key: Any
        var alpha: Float
        fun isAttached(): Boolean

        /** Calls [onCommitted] once the next frame of this root has been committed (forces a redraw). */
        fun onNextFrameCommitted(onCommitted: () -> Unit)
    }

    interface CaptureScheduler {
        /** Runs [r] after [delayMs]; returns a cancel function. */
        fun postDelayed(delayMs: Long, r: () -> Unit): () -> Unit

        /** Runs [r] after the next display frame (vsync). */
        fun afterNextFrame(r: () -> Unit)
    }

    enum class FailReason { BUSY, COMMIT_TIMEOUT, TIMEOUT, SCREENSHOT_FAILED, CONTAMINATED, EXCEPTION }

    sealed interface Outcome<out T> {
        data class Clean<T>(val result: T) : Outcome<T>
        data class Failed(val reason: FailReason, val errorCode: Int? = null) : Outcome<Nothing>
    }

    private var active = false
    private var finished = true
    private var hidden: List<Pair<HideableRoot, Float>> = emptyList()
    private var cancelWatchdog: (() -> Unit)? = null
    private var cancelCommitTimer: (() -> Unit)? = null
    private var onDone: ((Outcome<T>) -> Unit)? = null

    val isActive: Boolean get() = active

    /**
     * Phase 5c: how long the last finished session kept at least one overlay root transparent, in ns
     * (hide to restore). Null while a session runs, or when the last session hid nothing.
     */
    var lastTransparentNs: Long? = null
        private set
    private var hiddenAtNs = 0L

    fun start(onDone: (Outcome<T>) -> Unit) {
        if (active) {
            onDone(Outcome.Failed(FailReason.BUSY))
            return
        }
        active = true
        finished = false
        lastTransparentNs = null
        this.onDone = onDone
        cancelWatchdog = scheduler.postDelayed(timeoutMs) { finish(Outcome.Failed(FailReason.TIMEOUT)) }

        val toHide = try {
            roots().filter { it.isAttached() }
        } catch (e: Exception) {
            finish(Outcome.Failed(FailReason.EXCEPTION))
            return
        }
        val saved = ArrayList<Pair<HideableRoot, Float>>(toHide.size)
        hiddenAtNs = clockNs()
        try {
            for (r in toHide) {
                saved += r to r.alpha
                r.alpha = 0f
            }
        } catch (e: Exception) {
            hidden = saved
            finish(Outcome.Failed(FailReason.EXCEPTION))
            return
        }
        hidden = saved
        if (toHide.isEmpty()) {
            capture()
            return
        }
        var pending = toHide.size
        cancelCommitTimer = scheduler.postDelayed(commitTimeoutMs) { finish(Outcome.Failed(FailReason.COMMIT_TIMEOUT)) }
        try {
            for (r in toHide) {
                r.onNextFrameCommitted {
                    if (finished) return@onNextFrameCommitted
                    pending--
                    if (pending == 0) {
                        cancelCommitTimer?.invoke()
                        cancelCommitTimer = null
                        // One more vsync so the compositor has latched the transparent frames.
                        scheduler.afterNextFrame { capture() }
                    }
                }
            }
        } catch (e: Exception) {
            finish(Outcome.Failed(FailReason.EXCEPTION))
        }
    }

    private fun capture() {
        if (finished) return
        try {
            requestScreenshot(
                { result ->
                    if (finished) {
                        discard(result) // late: the session already restored the overlay
                    } else if (stillHidden()) {
                        finish(Outcome.Clean(result))
                    } else {
                        discard(result)
                        finish(Outcome.Failed(FailReason.CONTAMINATED))
                    }
                },
                { code -> if (!finished) finish(Outcome.Failed(FailReason.SCREENSHOT_FAILED, code)) },
            )
        } catch (e: Exception) {
            finish(Outcome.Failed(FailReason.EXCEPTION))
        }
    }

    /** Same roots attached as when hidden, and every one still fully transparent. */
    private fun stillHidden(): Boolean = try {
        val now = roots().filter { it.isAttached() }.map { it.key }.toSet()
        now == hidden.map { it.first.key }.toSet() && hidden.all { it.first.alpha == 0f }
    } catch (e: Exception) {
        false
    }

    private fun finish(outcome: Outcome<T>) {
        if (finished) return
        finished = true
        cancelWatchdog?.invoke()
        cancelCommitTimer?.invoke()
        cancelWatchdog = null
        cancelCommitTimer = null
        for ((root, alpha) in hidden) {
            runCatching { root.alpha = alpha }
        }
        if (hidden.isNotEmpty()) lastTransparentNs = clockNs() - hiddenAtNs
        hidden = emptyList()
        active = false
        val cb = onDone
        onDone = null
        cb?.invoke(outcome)
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 700L
        const val DEFAULT_COMMIT_TIMEOUT_MS = 250L
    }
}
