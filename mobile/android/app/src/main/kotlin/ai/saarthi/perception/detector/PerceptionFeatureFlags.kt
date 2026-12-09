package ai.saarthi.perception.detector

/**
 * Runtime feature flags for optional perception stages.
 *
 * [learnedDetectorEnabled] defaults to `false` (P5 gate): it may only be enabled after
 * held-out evaluation proves higher recall without increasing false highlights.
 */
data class PerceptionFeatureFlags(
    val learnedDetectorEnabled: Boolean = false,
) {
    companion object {
        val DEFAULT = PerceptionFeatureFlags()
    }
}
