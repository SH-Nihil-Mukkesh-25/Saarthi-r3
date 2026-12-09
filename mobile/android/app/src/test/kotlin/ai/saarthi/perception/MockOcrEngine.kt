package ai.saarthi.perception

/**
 * Deterministic OCR stand-in for tests (SYNTHETIC). Returns [lines] for any frame, filtered to the
 * requested scripts it supports, or fails with [failure]. Counts calls so caching can be tested.
 */
class MockOcrEngine(
    private val lines: List<OcrLine> = emptyList(),
    private val supported: Set<OcrScript> = setOf(OcrScript.LATIN, OcrScript.DEVANAGARI, OcrScript.TAMIL),
    private val failure: OcrFailure? = null,
    private val throwOnRecognize: Boolean = false,
    /** Test-only: lets redaction tests exercise the success path. No production engine is verified. */
    private val verified: Boolean = false,
) : OcrEngine {
    override val id: String = "mock-ocr"

    override val verifiedForRedaction: Boolean get() = verified

    var calls: Int = 0
        private set

    override fun supports(script: OcrScript): Boolean = script in supported

    override fun recognize(frame: PixelFrame, scripts: Set<OcrScript>): OcrResult {
        calls++
        if (throwOnRecognize) throw IllegalStateException("mock engine crash")
        failure?.let { return OcrResult.Failure(it, id) }
        if (!frame.isValid) return OcrResult.Failure(OcrFailure.INVALID_INPUT, id)
        val wanted = scripts.ifEmpty { supported }
        val linesOut = lines
            .filter { it.script in wanted && it.script in supported }
            .map { it.copy(observationId = frame.observation) }
        return OcrResult.Success(linesOut, id, frame.observation)
    }
}
