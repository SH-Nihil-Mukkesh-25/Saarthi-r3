package ai.saarthi.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/**
 * A07 barge-in on the phone: while Saarthi speaks, and only when the user turned on
 * "Stop when I speak" (OFF by default), the mic is read in [BargeInDetector.FRAME_MS] frames
 * with the echo canceller on. Only the frame energy is used: no audio is kept, saved or sent.
 * When the detector fires, [onBargeIn] runs on the main thread.
 *
 * Does nothing without the microphone permission, or while the user is already being recorded.
 */
class BargeInMonitor(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var thread: Thread? = null
    @Volatile private var running = false

    fun start(onBargeIn: () -> Unit) {
        if (running || ListeningState.active || !micAllowed()) return
        running = true
        thread = Thread({ listen(onBargeIn) }, "saarthi-barge-in").also { it.start() }
    }

    fun stop() {
        running = false
        thread = null
    }

    private fun micAllowed(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun listen(onBargeIn: () -> Unit) {
        val record = openRecord() ?: run { running = false; return }
        val effects = echoCanceller(record.audioSessionId)
        val detector = BargeInDetector()
        val frame = ShortArray(FRAME_SAMPLES)
        try {
            record.startRecording()
            while (running && !ListeningState.active) {
                val n = record.read(frame, 0, FRAME_SAMPLES)
                if (n <= 0) break
                if (detector.feed(BargeInDetector.rms(frame, n))) {
                    running = false
                    main.post(onBargeIn)
                }
            }
        } catch (_: RuntimeException) {
            // Mic taken by another app or stopped under us: barge-in is best effort.
        } finally {
            frame.fill(0)
            runCatching { record.stop() }
            record.release()
            effects.forEach { runCatching { it.release() } }
            running = false
        }
    }

    @SuppressLint("MissingPermission")
    private fun openRecord(): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) return null
        val record = runCatching {
            AudioRecord(
                // The communication source has the platform's echo cancelling path.
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, FRAME_SAMPLES * 2 * 8),
            )
        }.getOrNull() ?: return null
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return null
        }
        return record
    }

    /** Echo canceller only: gain control would lift Saarthi's own leak into "speech". */
    private fun echoCanceller(sessionId: Int): List<AudioEffect> {
        if (!AcousticEchoCanceler.isAvailable()) return emptyList()
        val aec = runCatching { AcousticEchoCanceler.create(sessionId) }.getOrNull() ?: return emptyList()
        runCatching { aec.enabled = true }
        return listOf(aec)
    }

    private companion object {
        const val SAMPLE_RATE = 16_000
        const val FRAME_SAMPLES = SAMPLE_RATE * BargeInDetector.FRAME_MS / 1000
    }
}
