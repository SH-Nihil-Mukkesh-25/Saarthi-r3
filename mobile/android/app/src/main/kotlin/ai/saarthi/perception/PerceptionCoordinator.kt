package ai.saarthi.perception

import ai.saarthi.net.model.TargetSpecDto
import ai.saarthi.resolve.StepResolver
import ai.saarthi.screen.RedactedSnapshot

/**
 * Visual intelligence Phase 1 — local-first routing of a step target through perception levels.
 *
 * Phase 1 runs Level 1 (accessibility, via the existing [StepResolver]) only and returns exactly
 * what StepResolver decides, re-described as [PerceptionResolution]. Levels 2 (on-device OCR /
 * vision) and 3 (consented cloud selection) are extension points ([LocalVisualStage],
 * [CloudSelectionStage]) that later phases plug in; with none installed nothing changes.
 *
 * The coordinator never acts on the phone and never invents geometry: it only describes evidence.
 */
class PerceptionCoordinator(
    private val localVisual: LocalVisualStage? = null,
    private val cloudSelection: CloudSelectionStage? = null,
) {

    /** Level 2 hook: on-device OCR / region proposals. Phase 2. */
    fun interface LocalVisualStage {
        fun resolve(spec: TargetSpecDto, a11y: PerceptionResolution, observation: ObservationId): PerceptionResolution?
    }

    /** Level 3 hook: consented cloud selection among existing candidates. Phase 3. */
    fun interface CloudSelectionStage {
        fun select(spec: TargetSpecDto, local: PerceptionResolution, observation: ObservationId): PerceptionResolution?
    }

    fun resolve(
        spec: TargetSpecDto,
        snapshot: RedactedSnapshot,
        observation: ObservationId,
        oem: String? = null,
    ): PerceptionResolution {
        val a11y = resolveAccessibility(spec, snapshot, observation, oem)
        if (a11y.status == PerceptionResolution.Status.RESOLVED) return a11y

        val local = localVisual?.resolve(spec, a11y, observation) ?: a11y
        if (local.status == PerceptionResolution.Status.RESOLVED) return local

        return cloudSelection?.select(spec, local, observation) ?: local
    }

    companion object {
        /** Level 1 only: StepResolver's decision, unchanged, with its target as a candidate. */
        fun resolveAccessibility(
            spec: TargetSpecDto,
            snapshot: RedactedSnapshot,
            observation: ObservationId,
            oem: String? = null,
        ): PerceptionResolution {
            val r = StepResolver.resolve(spec, snapshot, oem)
            val status = when (r.status) {
                StepResolver.Status.RESOLVED -> PerceptionResolution.Status.RESOLVED
                StepResolver.Status.AMBIGUOUS -> PerceptionResolution.Status.AMBIGUOUS
                StepResolver.Status.NOT_FOUND -> PerceptionResolution.Status.NOT_FOUND
            }
            val target = if (status == PerceptionResolution.Status.RESOLVED) {
                snapshot.elements.firstOrNull { it.id == r.elementId }
                    ?.let { AccessibilityCandidates.fromElement(it, observation, confidence = r.score.coerceIn(0f, 1f)) }
            } else {
                null
            }
            return PerceptionResolution(
                status = if (status == PerceptionResolution.Status.RESOLVED && target == null) {
                    PerceptionResolution.Status.NOT_FOUND
                } else {
                    status
                },
                target = target,
                level = PerceptionResolution.Level.ACCESSIBILITY,
                reason = r.reason,
            )
        }
    }
}
