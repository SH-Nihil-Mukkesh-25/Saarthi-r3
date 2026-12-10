package ai.saarthi.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A07: speaking over Saarthi stops its voice; its own voice leaking into the mic does not. */
class BargeInDetectorTest {
    private val frame = BargeInDetector.FRAME_MS

    private fun frames(ms: Int) = ms / frame

    /** Feeds [level] for [ms] and returns how many times the detector fired. */
    private fun BargeInDetector.feedFor(level: Double, ms: Int): Int =
        (0 until frames(ms)).count { feed(level) }

    @Test
    fun speechOverQuietPlaybackFiresOnceAfterHold() {
        val d = BargeInDetector()
        assertEquals(0, d.feedFor(0.005, 200)) // warm-up: quiet leak
        assertEquals(0, d.feedFor(0.08, BargeInDetector.HOLD_MS - frame))
        assertEquals(1, d.feedFor(0.08, frame + 400)) // fires once, not every frame after
    }

    @Test
    fun playbackEchoAloneNeverFires() {
        val d = BargeInDetector()
        assertEquals(0, d.feedFor(0.05, 200)) // loud leak learned as the baseline
        assertEquals(0, d.feedFor(0.06, 3_000)) // same leak, a little louder: still echo
    }

    @Test
    fun speechClearlyAboveLoudEchoStillFires() {
        val d = BargeInDetector()
        d.feedFor(0.05, 200)
        assertEquals(1, d.feedFor(0.2, 400))
    }

    @Test
    fun silenceNeverFires() {
        val d = BargeInDetector()
        assertEquals(0, d.feedFor(0.0, 5_000))
    }

    @Test
    fun shortNoiseBelowHoldDoesNotFire() {
        val d = BargeInDetector()
        d.feedFor(0.005, 200)
        repeat(5) {
            assertEquals(0, d.feedFor(0.3, 100)) // a cough or a door
            assertEquals(0, d.feedFor(0.005, 200))
        }
    }

    @Test
    fun nothingFiresDuringWarmUp() {
        val d = BargeInDetector()
        assertEquals(0, d.feedFor(0.5, 200))
    }

    @Test
    fun rmsOfPcm() {
        assertEquals(0.0, BargeInDetector.rms(ShortArray(320), 320), 1e-9)
        val full = ShortArray(320) { Short.MAX_VALUE }
        assertTrue(BargeInDetector.rms(full, 320) > 0.99)
        assertFalse(BargeInDetector.rms(full, 0) > 0.0)
    }
}
