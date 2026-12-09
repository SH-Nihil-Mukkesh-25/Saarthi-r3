package ai.saarthi.perception

import ai.saarthi.overlay.CardPlacement
import ai.saarthi.screen.RedactedElement
import ai.saarthi.screen.RedactedSnapshot

/**
 * Visual intelligence Phase 1 — Level 1 evidence: accessibility elements as [PerceptionCandidate]s.
 *
 * Geometry is the element's own normalised bounds scaled to the observation's display size,
 * i.e. device-owned. No behaviour change: this only re-describes what [RedactedSnapshot] already holds.
 */
object AccessibilityCandidates {

    /** Accessibility existence evidence; matching a step target is scored separately by StepResolver. */
    const val A11Y_PRESENCE_CONFIDENCE = 1f

    fun candidateId(observation: ObservationId, elementId: String): String = "c${observation.frameSeq}-$elementId"

    fun fromElement(
        element: RedactedElement,
        observation: ObservationId,
        confidence: Float = A11Y_PRESENCE_CONFIDENCE,
        ambiguityMargin: Float? = null,
    ): PerceptionCandidate {
        val box = toPx(element.boundsNorm, observation)
        val label = element.text?.trim()?.takeIf { it.isNotEmpty() }
            ?: element.contentDesc?.trim()?.takeIf { it.isNotEmpty() }
        return PerceptionCandidate(
            id = candidateId(observation, element.id),
            label = label,
            sources = setOf(EvidenceSource.ACCESSIBILITY),
            boundsPx = box,
            a11yNodeId = element.id,
            localConfidence = confidence.coerceIn(0f, 1f),
            visible = element.visible,
            interactivity = interactivityOf(element),
            observation = observation,
            ambiguityMargin = ambiguityMargin,
            provenance = listOf(
                Evidence(EvidenceSource.ACCESSIBILITY, confidence.coerceIn(0f, 1f), a11yNodeId = element.id, text = label, boxPx = box),
            ),
        )
    }

    fun fromSnapshot(snapshot: RedactedSnapshot, observation: ObservationId): List<PerceptionCandidate> =
        snapshot.elements.filter { it.visible }.map { fromElement(it, observation) }

    fun interactivityOf(element: RedactedElement): Interactivity = when {
        element.clickable -> Interactivity.A11Y_CLICKABLE
        element.clickableAncestorId != null -> Interactivity.A11Y_ANCESTOR
        element.scrollable -> Interactivity.A11Y_SCROLLABLE
        !element.text.isNullOrBlank() || !element.contentDesc.isNullOrBlank() -> Interactivity.TEXT_ONLY
        else -> Interactivity.UNKNOWN
    }

    /** Normalised [l, t, r, b] → screen px; null for malformed bounds. */
    fun toPx(boundsNorm: List<Float>, observation: ObservationId): CardPlacement.RectF? {
        if (boundsNorm.size != 4) return null
        val w = observation.displayWidthPx.toFloat()
        val h = observation.displayHeightPx.toFloat()
        if (w <= 0f || h <= 0f) return null
        return CardPlacement.RectF(boundsNorm[0] * w, boundsNorm[1] * h, boundsNorm[2] * w, boundsNorm[3] * h)
    }
}
