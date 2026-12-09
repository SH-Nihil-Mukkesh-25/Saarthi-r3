package ai.saarthi.perception

/**
 * Visual intelligence Phase 5c — per-stage timings of one local-perception run (numbers only, no content).
 *
 * The accessibility service builds these for VISION-rung runs only when the app is debuggable and
 * [PerceptionDiagnostics.timingSink] is set, which only the debug source set does. Release builds
 * therefore record and store no timings.
 */
data class PerceptionStageTimings(
    /** "window" (API 34+ app-window capture) or "overlay_free" (API 30–33 display capture). */
    val captureRoute: String,
    /** Capture request to screenshot callback. */
    val captureMs: Double,
    /** How long Saarthi's overlay was transparent; null on the window route or when nothing was hidden. */
    val transparentMs: Double?,
    /** Hardware buffer to ARGB int array. */
    val pixelCopyMs: Double,
    val ocrMs: Double,
    val detectorMs: Double,
    val fusionMs: Double,
    /** Confidence evaluation and coordinator (Level 1–3). */
    val resolveMs: Double,
    /** Capture request to resolution ready. */
    val totalMs: Double,
    /** True when the pipeline reused the previous frame's OCR and regions. */
    val reusedFrame: Boolean,
) {
    companion object {
        private const val NANOS_PER_MS = 1_000_000.0

        fun ms(nanos: Long): Double = nanos / NANOS_PER_MS
    }
}

/** Process-wide diagnostic hooks. Null in release: nothing outside the debug source set installs them. */
object PerceptionDiagnostics {
    @Volatile
    var timingSink: ((PerceptionStageTimings) -> Unit)? = null
}
