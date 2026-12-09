package ai.saarthi.perception

import ai.saarthi.screen.RedactedSnapshot
import ai.saarthi.screen.ScreenSnapshot
import kotlin.math.roundToInt

/**
 * Visual intelligence Phase 1 — identity of one look at the screen.
 *
 * Every [PerceptionCandidate] carries the observation it came from. Before a ring is drawn the
 * candidate's observation is compared with the current one ([FreshnessPolicy]); any relevant
 * difference (app, rotation, window, keyboard, screen, scroll, layout, age) makes it stale.
 * Pure data: no Android types, safe to unit test.
 */
data class ObservationId(
    val packageName: String,
    /** [RedactedSnapshot.signature] (stable screen identity) or "" when only a raw snapshot exists. */
    val screenSignature: String,
    /** Visible windows: kind, package and layer, in z-order. */
    val windowKey: String,
    /** 0, 90, 180 or 270. */
    val rotation: Int,
    val displayWidthPx: Int,
    val displayHeightPx: Int,
    /** Scroll position key supplied by the caller (e.g. P-6 scroll/content hash); "" if unknown. */
    val scrollKey: String,
    /** Rounded bounds of interactive accessibility nodes; changes on reflow and on most scrolls. */
    val layoutKey: String,
    val imeVisible: Boolean,
    /** Monotonic per-process sequence (the snapshot id). */
    val frameSeq: Long,
    val capturedAtMs: Long,
    /** True if Saarthi's own overlay was visible in a pixel frame used for this observation. */
    val overlayInFrame: Boolean = false,
) {
    companion object {
        /** Bounds rounding step for [layoutKey]: 1% of the screen ignores sub-pixel jitter. */
        private const val LAYOUT_GRID = 100f

        fun from(
            snapshot: ScreenSnapshot,
            redacted: RedactedSnapshot?,
            rotation: Int,
            displayWidthPx: Int,
            displayHeightPx: Int,
            scrollKey: String = "",
            overlayInFrame: Boolean = false,
        ): ObservationId = ObservationId(
            packageName = snapshot.packageName,
            screenSignature = redacted?.signature.orEmpty(),
            windowKey = windowKey(snapshot),
            rotation = rotation,
            displayWidthPx = displayWidthPx,
            displayHeightPx = displayHeightPx,
            scrollKey = scrollKey,
            layoutKey = layoutKey(snapshot),
            imeVisible = snapshot.imeVisible,
            frameSeq = snapshot.snapshotId,
            capturedAtMs = snapshot.capturedAtMs,
            overlayInFrame = overlayInFrame,
        )

        /** Observation from a redacted snapshot only (e.g. the backend-bound path). */
        fun fromRedacted(
            redacted: RedactedSnapshot,
            rotation: Int,
            displayWidthPx: Int,
            displayHeightPx: Int,
            frameSeq: Long,
            capturedAtMs: Long,
            scrollKey: String = "",
        ): ObservationId = ObservationId(
            packageName = redacted.packageName,
            screenSignature = redacted.signature,
            windowKey = redacted.windowClass.orEmpty(),
            rotation = rotation,
            displayWidthPx = displayWidthPx,
            displayHeightPx = displayHeightPx,
            scrollKey = scrollKey,
            layoutKey = redacted.elements
                .filter { it.visible && (it.clickable || it.scrollable || it.clickableAncestorId != null) }
                .joinToString(";") { "${it.role}@${grid(it.boundsNorm)}" },
            imeVisible = redacted.imeVisible,
            frameSeq = frameSeq,
            capturedAtMs = capturedAtMs,
        )

        fun windowKey(snapshot: ScreenSnapshot): String = snapshot.windows
            .sortedBy { it.layer }
            .joinToString("|") { "${it.kind}:${it.packageName}:${it.layer}" }

        fun layoutKey(snapshot: ScreenSnapshot): String = snapshot.nodes
            .asSequence()
            .filter { it.visible && it.isInteractive }
            .joinToString(";") { "${it.structuralToken}@${grid(it.boundsNorm)}" }

        private fun grid(b: List<Float>): String =
            b.joinToString(",") { (it * LAYOUT_GRID).roundToInt().toString() }
    }
}
