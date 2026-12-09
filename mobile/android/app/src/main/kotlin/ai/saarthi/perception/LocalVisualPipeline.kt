package ai.saarthi.perception

import ai.saarthi.overlay.CardPlacement

/**
 * Visual intelligence Phase 2A — Level 2 of perception: on-device OCR + visual regions, fused with
 * the accessibility candidates of the same observation.
 *
 * - Blocking and CPU-bound: call [analyze] from a worker thread, never the main thread.
 * - API 26–29 (no `takeScreenshot`): returns [Availability.API_TOO_OLD]; guidance stays accessibility-only.
 * - A frame whose observation is stale against the current screen is not processed.
 * - OCR failure (no engine, model load/inference error, unsupported script) is recorded; visual
 *   regions and accessibility still fuse, so the result degrades instead of failing.
 * - An unchanged frame (same screen identity and pixel hash) reuses the previous OCR/regions and is
 *   only re-fused against the current observation.
 * Called by the accessibility service at the VISION rung (Phase 4).
 * Phase 5c: [Analysis] carries per-stage durations (numbers only) for the debug timing tool.
 */
class LocalVisualPipeline(
    private val ocr: OcrEngine?,
    private val proposer: RegionProposer,
    private val sdkInt: Int,
    private val clockNs: () -> Long = System::nanoTime,
    private val thresholds: PerceptionThresholds = PerceptionThresholds.DEFAULT,
) {
    enum class Availability { AVAILABLE, API_TOO_OLD, NO_FRAME, INVALID_FRAME, FRAME_STALE }

    data class Analysis(
        val availability: Availability,
        val fused: EvidenceFuser.Fused?,
        /** Null when OCR ran successfully (or was not attempted because the frame was unavailable). */
        val ocrFailure: OcrFailure? = null,
        val reusedPreviousFrame: Boolean = false,
        /** Stage durations in nanoseconds; 0 when the stage did not run (e.g. a reused frame). */
        val ocrNs: Long = 0L,
        val detectorNs: Long = 0L,
        val fusionNs: Long = 0L,
    )

    private data class CacheKey(
        val hash: Int,
        val pkg: String,
        val signature: String,
        val windows: String,
        val layout: String,
        val scroll: String,
        val rotation: Int,
        val ime: Boolean,
        val w: Int,
        val h: Int,
    )

    private class Cached(val key: CacheKey, val lines: List<OcrLine>, val regions: List<VisualRegion>, val failure: OcrFailure?)

    private var cache: Cached? = null

    /** Number of frames that actually ran OCR + region proposal (for tests and telemetry; no content). */
    var framesProcessed: Int = 0
        private set

    fun analyze(
        frame: PixelFrame?,
        a11y: List<PerceptionCandidate>,
        current: ObservationId,
        nowMs: Long,
        scripts: Set<OcrScript>,
    ): Analysis {
        if (!PixelFrame.screenshotsSupported(sdkInt)) return Analysis(Availability.API_TOO_OLD, null)
        if (frame == null) return Analysis(Availability.NO_FRAME, null)
        if (!frame.isValid) return Analysis(Availability.INVALID_FRAME, null)
        if (FreshnessPolicy.compare(frame.observation, current, nowMs, thresholds.freshnessMaxAgeMs) is Freshness.Stale) {
            return Analysis(Availability.FRAME_STALE, null)
        }

        val key = keyOf(frame)
        val hit = cache?.takeIf { it.key == key }
        val lines: List<OcrLine>
        val regions: List<VisualRegion>
        val failure: OcrFailure?
        var ocrNs = 0L
        var detectorNs = 0L
        if (hit != null) {
            lines = hit.lines
            regions = hit.regions
            failure = hit.failure
        } else {
            val t0 = clockNs()
            val (ocrLines, ocrFailure) = runOcr(frame, scripts)
            val t1 = clockNs()
            val proposals = runCatching { proposer.propose(frame, ocrLines.map { it.boxPx }) }.getOrDefault(emptyList())
            ocrNs = t1 - t0
            detectorNs = clockNs() - t1
            lines = ocrLines.map { it.copy(boxPx = scale(it.boxPx, frame, current)) }
            regions = proposals.map { it.copy(boxPx = scale(it.boxPx, frame, current)) }
            failure = ocrFailure
            cache = Cached(key, lines, regions, failure)
            framesProcessed++
        }
        // Pixel evidence inherits the frame's observation (incl. overlay contamination) so freshness can reject it.
        val obs = current.copy(overlayInFrame = frame.observation.overlayInFrame)
        val linesForObs = lines.map { it.copy(observationId = obs) }
        val tf = clockNs()
        val fused = EvidenceFuser.fuse(obs, a11y.map { it.copy(observation = obs) }, linesForObs, regions, thresholds)
        val fusionNs = clockNs() - tf
        return Analysis(
            Availability.AVAILABLE,
            fused,
            failure,
            reusedPreviousFrame = hit != null,
            ocrNs = ocrNs,
            detectorNs = detectorNs,
            fusionNs = fusionNs,
        )
    }

    /** Adapter for [PerceptionCoordinator]: resolves only when local evidence is sufficient, otherwise defers. */
    fun stageFor(analysis: Analysis): PerceptionCoordinator.LocalVisualStage = PerceptionCoordinator.LocalVisualStage { spec, _, _ ->
        val fused = analysis.fused ?: return@LocalVisualStage null
        ConfidenceEvaluator.evaluate(spec, fused, thresholds).takeIf { it.status != PerceptionResolution.Status.NOT_FOUND }
    }

    private fun runOcr(frame: PixelFrame, scripts: Set<OcrScript>): Pair<List<OcrLine>, OcrFailure?> {
        val engine = ocr ?: return emptyList<OcrLine>() to OcrFailure.MODEL_NOT_AVAILABLE
        val wanted = scripts.filter { engine.supports(it) }.toSet()
        if (scripts.isNotEmpty() && wanted.isEmpty()) return emptyList<OcrLine>() to OcrFailure.UNSUPPORTED_SCRIPT
        return try {
            when (val r = engine.recognize(frame, wanted)) {
                is OcrResult.Success -> {
                    if (r.observationId != null && r.observationId != frame.observation) {
                        emptyList<OcrLine>() to OcrFailure.TIMEOUT
                    } else {
                        val validLines = r.lines.filter {
                            BoxMath.isValid(it.boxPx) && (it.observationId == null || it.observationId == frame.observation)
                        }
                        validLines to null
                    }
                }
                is OcrResult.Failure -> emptyList<OcrLine>() to r.reason
            }
        } catch (e: Exception) {
            emptyList<OcrLine>() to OcrFailure.INFERENCE_FAILED
        }
    }

    private fun keyOf(f: PixelFrame): CacheKey {
        val o = f.observation
        return CacheKey(f.contentHash(), o.packageName, o.screenSignature, o.windowKey, o.layoutKey, o.scrollKey, o.rotation, o.imeVisible, f.width, f.height)
    }

    /** Frame pixels → display pixels (screenshots may be captured at a different size). */
    private fun scale(r: CardPlacement.RectF, f: PixelFrame, o: ObservationId): CardPlacement.RectF {
        if (f.width == o.displayWidthPx && f.height == o.displayHeightPx) return r
        val sx = o.displayWidthPx.toFloat() / f.width
        val sy = o.displayHeightPx.toFloat() / f.height
        return CardPlacement.RectF(r.left * sx, r.top * sy, r.right * sx, r.bottom * sy)
    }
}
