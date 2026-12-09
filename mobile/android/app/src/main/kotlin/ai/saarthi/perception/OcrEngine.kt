package ai.saarthi.perception

import ai.saarthi.overlay.CardPlacement

/**
 * Visual intelligence Phase 2A — on-device OCR abstraction.
 *
 * No production engine exists yet (PP-OCRv5 / ONNX Runtime are deferred by the APK-size decision);
 * the only implementation is the test double `MockOcrEngine` (test source set). A real engine must:
 * - run off the main thread (callers use [LocalVisualPipeline] from a worker);
 * - return boxes in the frame's pixel space (device-owned geometry);
 * - report failures as [OcrResult.Failure], never throw past [recognize].
 */
enum class OcrScript { LATIN, DEVANAGARI, TAMIL, UNKNOWN }

data class OcrLine(
    /** Stays on the device; never logged. */
    val text: String,
    val boxPx: CardPlacement.RectF,
    /** Engine confidence 0..1 (uncalibrated). */
    val confidence: Float,
    val script: OcrScript = ScriptDetector.detect(text),
    val observationId: ObservationId? = null,
)

enum class OcrFailure { MODEL_NOT_AVAILABLE, MODEL_LOAD_FAILED, INFERENCE_FAILED, TIMEOUT, UNSUPPORTED_SCRIPT, INVALID_INPUT }

sealed interface OcrResult {
    data class Success(
        val lines: List<OcrLine>,
        val engineId: String,
        val observationId: ObservationId? = null,
    ) : OcrResult
    data class Failure(val reason: OcrFailure, val engineId: String) : OcrResult
}

interface OcrEngine {
    val id: String

    /**
     * Phase 3: true only for an engine whose text detection has been independently verified good enough
     * to drive screenshot redaction before cloud upload. No engine is verified yet, so uploads stay blocked.
     */
    val verifiedForRedaction: Boolean get() = false

    fun supports(script: OcrScript): Boolean

    /** Blocking; call from a worker thread. [scripts] = scripts expected on this screen. */
    fun recognize(frame: PixelFrame, scripts: Set<OcrScript>): OcrResult
}

/** Script of a text by Unicode block majority. Mixed Tamil-English text reports the Indic script. */
object ScriptDetector {
    fun detect(text: String): OcrScript {
        var tamil = 0
        var deva = 0
        var latin = 0
        for (ch in text) {
            when (ch.code) {
                in 0x0B80..0x0BFF -> tamil++
                in 0x0900..0x097F -> deva++
                in 0x0041..0x005A, in 0x0061..0x007A -> latin++
            }
        }
        return when {
            tamil == 0 && deva == 0 && latin == 0 -> OcrScript.UNKNOWN
            tamil >= deva && tamil > 0 -> OcrScript.TAMIL
            deva > 0 -> OcrScript.DEVANAGARI
            else -> OcrScript.LATIN
        }
    }

    fun scriptsIn(lines: List<String>): Set<OcrScript> = lines.map(::detect).filter { it != OcrScript.UNKNOWN }.toSet()
}
