package ai.saarthi.perception.detector

import ai.saarthi.overlay.CardPlacement
import ai.saarthi.perception.PixelFrame
import ai.saarthi.perception.RegionProposer
import ai.saarthi.perception.VisualRegion

/**
 * Combines the model-free [heuristic] proposer with the optional [learned] detector.
 * When [PerceptionFeatureFlags.learnedDetectorEnabled] is false, only [heuristic] executes.
 */
class CompositeRegionProposer(
    private val heuristic: RegionProposer,
    private val learned: RegionProposer,
    private val flags: () -> PerceptionFeatureFlags = { PerceptionFeatureFlags.DEFAULT },
) : RegionProposer {

    override val id: String
        get() = if (flags().learnedDetectorEnabled) "${heuristic.id}+${learned.id}" else heuristic.id

    override fun propose(frame: PixelFrame, textBoxes: List<CardPlacement.RectF>): List<VisualRegion> {
        val base = heuristic.propose(frame, textBoxes)
        if (!flags().learnedDetectorEnabled) return base
        val extra = runCatching { learned.propose(frame, textBoxes) }.getOrDefault(emptyList())
        return if (extra.isEmpty()) base else base + extra
    }
}
