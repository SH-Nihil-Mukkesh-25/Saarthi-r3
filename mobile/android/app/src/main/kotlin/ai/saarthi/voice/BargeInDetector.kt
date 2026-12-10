package ai.saarthi.voice

import kotlin.math.max
import kotlin.math.sqrt

/**
 * A07 barge-in: decides, from microphone energy alone, that the user started speaking while
 * Saarthi talks. Pure (no Android), fed one [FRAME_MS] frame level at a time.
 *
 * - The first [WARM_UP_MS] learn how loud Saarthi's own voice leaks into the mic (echo, even after
 *   the echo canceller). Nothing fires then.
 * - After that, a frame is speech when it is above both [MIN_LEVEL] and [LEAK_FACTOR] times the leak.
 * - Only [HOLD_MS] of speech in a row fires, so a cough or a door does not stop the voice.
 * - Fires once per line; [reset] starts the next line.
 *
 * Levels are RMS on a 0..1 scale ([rms]). The numbers are first guesses for a device run to tune;
 * the setting that uses this ships OFF.
 */
class BargeInDetector(
    private val minLevel: Double = MIN_LEVEL,
    private val leakFactor: Double = LEAK_FACTOR,
    holdMs: Int = HOLD_MS,
    warmUpMs: Int = WARM_UP_MS,
) {
    private val holdFrames = max(1, holdMs / FRAME_MS)
    private val warmUpFrames = max(1, warmUpMs / FRAME_MS)
    private var seen = 0
    private var leak = 0.0
    private var run = 0
    private var fired = false

    /** True exactly once: on the frame that completes [HOLD_MS] of speech. */
    fun feed(level: Double): Boolean {
        seen++
        if (seen <= warmUpFrames) {
            leak = max(leak, level)
            return false
        }
        val speech = level > max(minLevel, leak * leakFactor)
        if (!speech) {
            run = 0
            leak = leak * (1 - LEAK_SMOOTHING) + level * LEAK_SMOOTHING
            return false
        }
        run++
        if (fired || run < holdFrames) return false
        fired = true
        return true
    }

    fun reset() {
        seen = 0
        leak = 0.0
        run = 0
        fired = false
    }

    companion object {
        const val FRAME_MS = 20
        const val HOLD_MS = 300
        const val WARM_UP_MS = 200
        const val MIN_LEVEL = 0.03
        const val LEAK_FACTOR = 2.5
        private const val LEAK_SMOOTHING = 0.05

        /** RMS of the first [length] samples, 0..1. */
        fun rms(pcm: ShortArray, length: Int): Double {
            if (length <= 0) return 0.0
            var sum = 0.0
            for (i in 0 until length) {
                val s = pcm[i].toDouble()
                sum += s * s
            }
            return sqrt(sum / length) / Short.MAX_VALUE
        }
    }
}
