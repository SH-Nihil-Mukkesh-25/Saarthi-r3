package ai.saarthi.perception

import ai.saarthi.overlay.CardPlacement
import ai.saarthi.screen.RedactedElement
import ai.saarthi.screen.RedactedSnapshot

/** SYNTHETIC fixtures for Phase 1 perception unit tests. Not real screens; no accuracy claims. */
object PerceptionFixtures {
    const val W = 1080
    const val H = 2400

    fun obs(
        pkg: String = "com.example.app",
        signature: String = "sig",
        windowKey: String = "APPLICATION:com.example.app:0",
        rotation: Int = 0,
        w: Int = W,
        h: Int = H,
        scrollKey: String = "",
        layoutKey: String = "L",
        ime: Boolean = false,
        frameSeq: Long = 1L,
        at: Long = 1_000L,
        overlayInFrame: Boolean = false,
    ) = ObservationId(pkg, signature, windowKey, rotation, w, h, scrollKey, layoutKey, ime, frameSeq, at, overlayInFrame)

    fun el(
        id: String,
        text: String? = null,
        desc: String? = null,
        bounds: List<Float> = listOf(0.1f, 0.4f, 0.9f, 0.5f),
        clickable: Boolean = true,
        visible: Boolean = true,
        role: String = "button",
        ancestor: String? = null,
        scrollable: Boolean = false,
    ) = RedactedElement(
        id = id,
        text = text,
        contentDesc = desc,
        viewId = null,
        role = role,
        boundsNorm = bounds,
        region = "middle_center",
        clickable = clickable,
        visible = visible,
        scrollable = scrollable,
        clickableAncestorId = ancestor,
    )

    fun snap(vararg elements: RedactedElement, pkg: String = "com.example.app") = RedactedSnapshot(
        snapshotId = "s1",
        packageName = pkg,
        windowClass = null,
        elements = elements.toList(),
        truncated = false,
        imeVisible = false,
        uiLocaleGuess = "en",
        signature = "sig",
    )

    fun candidate(
        observation: ObservationId = obs(),
        sources: Set<EvidenceSource> = setOf(EvidenceSource.ACCESSIBILITY),
        box: CardPlacement.RectF? = CardPlacement.RectF(100f, 900f, 500f, 1100f),
        visible: Boolean = true,
    ) = PerceptionCandidate(
        id = "c1",
        label = "OK",
        sources = sources,
        boundsPx = box,
        localConfidence = 0.8f,
        visible = visible,
        observation = observation,
    )
}
