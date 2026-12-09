package ai.saarthi.perception

import ai.saarthi.overlay.CardPlacement

/**
 * Visual intelligence Phase 1 — one place where a possible on-screen target is described,
 * whatever produced the evidence for it.
 *
 * Grounding rule: [boundsPx] is device-owned geometry only (accessibility bounds, on-device OCR boxes,
 * on-device detector boxes). Cloud vision may raise [modelSelectionConfidence] on a candidate it was
 * shown, but it can never create a candidate or supply its geometry. The constructor enforces this.
 */
/**
 * Provenance of a piece of evidence. LOCAL_VISION = heuristic visual proposer;
 * LOCAL_LEARNED_DETECTOR = on-device learned UI detector (feature-flagged off by default).
 */
enum class EvidenceSource { ACCESSIBILITY, LOCAL_OCR, LOCAL_VISION, LOCAL_LEARNED_DETECTOR, CLOUD_VISION }

/** Why we think the user can interact with this region. */
enum class Interactivity {
    /** The accessibility node itself is clickable. */
    A11Y_CLICKABLE,

    /** The node sits inside a clickable ancestor (e.g. a label in a row). */
    A11Y_ANCESTOR,

    /** A scrollable container. */
    A11Y_SCROLLABLE,

    /** On-device vision saw something that looks like a control; no accessibility node backs it. */
    VISUAL_CONTROL,

    /** Text only; no interaction evidence. */
    TEXT_ONLY,

    UNKNOWN,
}

/** One piece of evidence about a candidate, kept for provenance and debugging. Never logged with text. */
data class Evidence(
    val source: EvidenceSource,
    /** Source-specific score in 0..1; not comparable across sources until calibrated. */
    val score: Float,
    val a11yNodeId: String? = null,
    /** On-device text (accessibility label or OCR). Stays on the phone. */
    val text: String? = null,
    val boxPx: CardPlacement.RectF? = null,
    /** Exact frame observation when this evidence came from pixel/OCR analysis. */
    val observation: ObservationId? = null,
)

data class PerceptionCandidate(
    /** Unique within one observation, e.g. "c12-e3". */
    val id: String,
    /** Device-side human-readable label; never taken from a cloud model. */
    val label: String?,
    val sources: Set<EvidenceSource>,
    val boundsPx: CardPlacement.RectF?,
    val a11yNodeId: String? = null,
    val ocrText: String? = null,
    /** Local, evidence-derived confidence in 0..1. */
    val localConfidence: Float,
    /** Advisory only: how sure a cloud model was when it picked this id. Never authorises anything. */
    val modelSelectionConfidence: Float? = null,
    val visible: Boolean = true,
    val interactivity: Interactivity = Interactivity.UNKNOWN,
    val observation: ObservationId,
    /** Score gap to the runner-up when this candidate was ranked; null when not ranked. */
    val ambiguityMargin: Float? = null,
    val provenance: List<Evidence> = emptyList(),
) {
    init {
        require(sources.isNotEmpty()) { "candidate $id has no evidence source" }
        require(sources != setOf(EvidenceSource.CLOUD_VISION)) {
            "candidate $id: cloud vision cannot create a candidate on its own"
        }
        require(provenance.none { it.source == EvidenceSource.CLOUD_VISION && it.boxPx != null }) {
            "candidate $id: cloud vision cannot supply geometry"
        }
        require(localConfidence in 0f..1f) { "candidate $id: localConfidence out of range" }
        require(modelSelectionConfidence == null || modelSelectionConfidence in 0f..1f) {
            "candidate $id: modelSelectionConfidence out of range"
        }
    }

    /**
     * OCR alone never authorises a highlight: a candidate is highlightable only when an accessibility
     * node or an on-device visual proposer backs its geometry.
     */
    val isHighlightable: Boolean
        get() = sources.any {
            it == EvidenceSource.ACCESSIBILITY || it == EvidenceSource.LOCAL_VISION || it == EvidenceSource.LOCAL_LEARNED_DETECTOR
        }

    /** True when the geometry comes from a device-side source (always the case when [boundsPx] is set). */
    val hasDeviceGeometry: Boolean get() = boundsPx != null

    /** Returns a copy recording that a cloud model selected this candidate; geometry is unchanged. */
    fun withCloudSelection(confidence: Float): PerceptionCandidate = copy(
        sources = sources + EvidenceSource.CLOUD_VISION,
        modelSelectionConfidence = confidence.coerceIn(0f, 1f),
        provenance = provenance + Evidence(EvidenceSource.CLOUD_VISION, confidence.coerceIn(0f, 1f)),
    )
}

/** Outcome of resolving one guidance step's target against the current screen. */
data class PerceptionResolution(
    val status: Status,
    /** Set only when [status] is [Status.RESOLVED]. */
    val target: PerceptionCandidate?,
    /** Close rivals (AMBIGUOUS) or nothing. */
    val alternatives: List<PerceptionCandidate> = emptyList(),
    /** Which perception level produced this answer. */
    val level: Level,
    val reason: String = "",
) {
    enum class Status { RESOLVED, AMBIGUOUS, NOT_FOUND }

    /** Level 1 = accessibility, 2 = local OCR / vision, 3 = cloud vision selection. */
    enum class Level { ACCESSIBILITY, LOCAL_VISUAL, CLOUD_VISION }
}
