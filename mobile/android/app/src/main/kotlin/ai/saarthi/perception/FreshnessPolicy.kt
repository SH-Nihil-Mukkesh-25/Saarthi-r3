package ai.saarthi.perception

/**
 * Visual intelligence Phase 1 — is a candidate still about the screen the user sees now?
 *
 * Checks run in a fixed order so the reported reason is the most fundamental change. Anything
 * stale must be re-perceived; it is never moved or redrawn from old geometry.
 */
sealed interface Freshness {
    object Fresh : Freshness
    data class Stale(val reason: StaleReason) : Freshness
}

enum class StaleReason {
    APP_CHANGED,
    ROTATED,
    WINDOW_CHANGED,
    IME_CHANGED,
    SCREEN_CHANGED,
    SCROLLED,
    LAYOUT_CHANGED,
    TOO_OLD,

    /** Pixel evidence was taken from a frame that showed Saarthi's own overlay. */
    OVERLAY_CONTAMINATED,
}

object FreshnessPolicy {
    /** Default maximum age of an observation before its candidates must be re-perceived. */
    val DEFAULT_MAX_AGE_MS: Long get() = PerceptionThresholds.DEFAULT.freshnessMaxAgeMs

    private val PIXEL_SOURCES = setOf(EvidenceSource.LOCAL_OCR, EvidenceSource.LOCAL_VISION, EvidenceSource.LOCAL_LEARNED_DETECTOR)

    fun check(
        candidate: PerceptionCandidate,
        current: ObservationId,
        nowMs: Long,
        maxAgeMs: Long = DEFAULT_MAX_AGE_MS,
    ): Freshness {
        val seen = candidate.observation
        if (candidate.sources.any { it in PIXEL_SOURCES } && seen.overlayInFrame) {
            return Freshness.Stale(StaleReason.OVERLAY_CONTAMINATED)
        }
        val baseFreshness = compare(seen, current, nowMs, maxAgeMs)
        if (baseFreshness is Freshness.Stale) return baseFreshness
        for (ev in candidate.provenance) {
            if (ev.source == EvidenceSource.LOCAL_OCR && ev.observation != null) {
                if (ev.observation.overlayInFrame) return Freshness.Stale(StaleReason.OVERLAY_CONTAMINATED)
                val ocrFreshness = compare(ev.observation, current, nowMs, maxAgeMs)
                if (ocrFreshness is Freshness.Stale) return ocrFreshness
            }
        }
        return Freshness.Fresh
    }

    /** Compares two observations; exposed so callers can decide whether to re-perceive at all. */
    fun compare(
        seen: ObservationId,
        current: ObservationId,
        nowMs: Long,
        maxAgeMs: Long = DEFAULT_MAX_AGE_MS,
    ): Freshness {
        val reason = when {
            seen.packageName != current.packageName -> StaleReason.APP_CHANGED
            seen.rotation != current.rotation ||
                seen.displayWidthPx != current.displayWidthPx ||
                seen.displayHeightPx != current.displayHeightPx -> StaleReason.ROTATED
            seen.windowKey != current.windowKey -> StaleReason.WINDOW_CHANGED
            seen.imeVisible != current.imeVisible -> StaleReason.IME_CHANGED
            seen.screenSignature != current.screenSignature -> StaleReason.SCREEN_CHANGED
            seen.scrollKey != current.scrollKey -> StaleReason.SCROLLED
            seen.layoutKey != current.layoutKey -> StaleReason.LAYOUT_CHANGED
            // Clock going backwards (or same frame) is treated as fresh; only real age expires.
            nowMs - seen.capturedAtMs > maxAgeMs -> StaleReason.TOO_OLD
            else -> null
        }
        return if (reason == null) Freshness.Fresh else Freshness.Stale(reason)
    }
}
