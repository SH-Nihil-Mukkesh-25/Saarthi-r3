package ai.saarthi.perception

import ai.saarthi.net.model.TargetSpecDto
import ai.saarthi.net.model.WindowKind
import ai.saarthi.overlay.CardPlacement
import ai.saarthi.perception.PerceptionFixtures.candidate
import ai.saarthi.perception.PerceptionFixtures.el
import ai.saarthi.perception.PerceptionFixtures.obs
import ai.saarthi.perception.PerceptionFixtures.snap
import ai.saarthi.resolve.StepResolver
import ai.saarthi.screen.ScreenSnapshot
import ai.saarthi.screen.SnapNode
import ai.saarthi.screen.SnapWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PerceptionContractTest {

    // ---- grounding rule ---------------------------------------------------------------------

    @Test
    fun cloudVisionCannotCreateACandidate() {
        try {
            candidate(sources = setOf(EvidenceSource.CLOUD_VISION))
            fail("cloud-only candidate must be rejected")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun cloudVisionCannotSupplyGeometry() {
        try {
            PerceptionCandidate(
                id = "c1", label = null, sources = setOf(EvidenceSource.LOCAL_VISION),
                boundsPx = CardPlacement.RectF(0f, 0f, 50f, 50f), localConfidence = 0.3f, observation = obs(),
                provenance = listOf(Evidence(EvidenceSource.CLOUD_VISION, 0.9f, boxPx = CardPlacement.RectF(1f, 1f, 2f, 2f))),
            )
            fail("cloud geometry must be rejected")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun cloudSelectionKeepsDeviceGeometry() {
        val c = candidate(sources = setOf(EvidenceSource.LOCAL_VISION))
        val picked = c.withCloudSelection(1.7f)
        assertEquals(c.boundsPx, picked.boundsPx)
        assertEquals(1f, picked.modelSelectionConfidence)
        assertTrue(EvidenceSource.CLOUD_VISION in picked.sources)
        assertEquals(c.localConfidence, picked.localConfidence)
    }

    // ---- accessibility candidates -------------------------------------------------------------

    @Test
    fun accessibilityElementMapsToDeviceGeometryAndInteractivity() {
        val o = obs(frameSeq = 7L)
        val c = AccessibilityCandidates.fromElement(el("e3", text = " Settings ", bounds = listOf(0.1f, 0.5f, 0.5f, 0.6f)), o)
        assertEquals("c7-e3", c.id)
        assertEquals("Settings", c.label)
        assertEquals(CardPlacement.RectF(108f, 1200f, 540f, 1440f), c.boundsPx)
        assertEquals(Interactivity.A11Y_CLICKABLE, c.interactivity)
        assertEquals(setOf(EvidenceSource.ACCESSIBILITY), c.sources)
        assertEquals("e3", c.a11yNodeId)

        assertEquals(Interactivity.A11Y_ANCESTOR, AccessibilityCandidates.interactivityOf(el("e1", text = "x", clickable = false, ancestor = "e0")))
        assertEquals(Interactivity.A11Y_SCROLLABLE, AccessibilityCandidates.interactivityOf(el("e1", clickable = false, scrollable = true)))
        assertEquals(Interactivity.TEXT_ONLY, AccessibilityCandidates.interactivityOf(el("e1", text = "x", clickable = false)))
        assertEquals(Interactivity.UNKNOWN, AccessibilityCandidates.interactivityOf(el("e1", clickable = false)))
        assertEquals("Back", AccessibilityCandidates.fromElement(el("e2", text = " ", desc = "Back"), o).label)
    }

    @Test
    fun malformedBoundsGiveNoGeometry() {
        assertNull(AccessibilityCandidates.toPx(listOf(0.1f, 0.2f), obs()))
        assertNull(AccessibilityCandidates.toPx(listOf(0f, 0f, 1f, 1f), obs(w = 0)))
    }

    @Test
    fun invisibleElementsAreNotCandidates() {
        val s = snap(el("e0", text = "A"), el("e1", text = "B", visible = false))
        assertEquals(listOf("e0"), AccessibilityCandidates.fromSnapshot(s, obs()).map { it.a11yNodeId })
    }

    // ---- coordinator parity with StepResolver -------------------------------------------------

    private val parityCases: List<Pair<TargetSpecDto, ai.saarthi.screen.RedactedSnapshot>> = listOf(
        TargetSpecDto(labels = listOf("call"), roles = listOf("button")) to
            snap(el("e0", text = "Recall Settings"), el("e1", text = "Video Call", bounds = listOf(0.1f, 0.6f, 0.9f, 0.7f))),
        TargetSpecDto(labels = listOf("call")) to snap(el("e0", text = "Recall Settings")),
        TargetSpecDto(labels = listOf("Display")) to
            snap(el("e0", text = "Display", bounds = listOf(0f, 0.1f, 1f, 0.2f)), el("e1", text = "Display", bounds = listOf(0f, 0.5f, 1f, 0.6f))),
        TargetSpecDto(labels = listOf("Wi-Fi")) to snap(el("e0", text = "WiFi")),
        TargetSpecDto(labels = listOf("Search"), packageName = "com.other") to snap(el("e0", text = "Search")),
        TargetSpecDto(labels = listOf("Search")) to snap(),
    )

    @Test
    fun level1MatchesStepResolverExactly() {
        for ((spec, s) in parityCases) {
            val expected = StepResolver.resolve(spec, s)
            val got = PerceptionCoordinator().resolve(spec, s, obs())
            assertEquals("status for ${spec.labels}", expected.status.name, got.status.name)
            assertEquals("element for ${spec.labels}", expected.elementId, got.target?.a11yNodeId)
            assertEquals(expected.reason, got.reason)
            assertEquals(PerceptionResolution.Level.ACCESSIBILITY, got.level)
        }
    }

    @Test
    fun laterLevelsRunOnlyWhenAccessibilityDoesNotResolve() {
        var localCalls = 0
        var cloudCalls = 0
        val coordinator = PerceptionCoordinator(
            localVisual = { _, a11y, _ -> localCalls++; a11y },
            cloudSelection = { _, local, _ -> cloudCalls++; local },
        )
        val (resolvedSpec, resolvedSnap) = parityCases[0]
        assertEquals(PerceptionResolution.Status.RESOLVED, coordinator.resolve(resolvedSpec, resolvedSnap, obs()).status)
        assertEquals(0, localCalls)
        assertEquals(0, cloudCalls)

        val (missSpec, missSnap) = parityCases[1]
        assertEquals(PerceptionResolution.Status.NOT_FOUND, coordinator.resolve(missSpec, missSnap, obs()).status)
        assertEquals(1, localCalls)
        assertEquals(1, cloudCalls)
    }

    @Test
    fun localResolutionSkipsCloud() {
        var cloudCalls = 0
        val visual = candidate(sources = setOf(EvidenceSource.LOCAL_VISION))
        val coordinator = PerceptionCoordinator(
            localVisual = { _, _, _ ->
                PerceptionResolution(PerceptionResolution.Status.RESOLVED, visual, level = PerceptionResolution.Level.LOCAL_VISUAL)
            },
            cloudSelection = { _, local, _ -> cloudCalls++; local },
        )
        val (spec, s) = parityCases[1]
        val r = coordinator.resolve(spec, s, obs())
        assertEquals(PerceptionResolution.Level.LOCAL_VISUAL, r.level)
        assertEquals(0, cloudCalls)
    }

    // ---- observation identity from the existing snapshot model --------------------------------

    private fun screen(top: Float, ime: Boolean = false, dialog: Boolean = false) = ScreenSnapshot(
        snapshotId = 42L,
        packageName = "com.example.app",
        windows = buildList {
            add(SnapWindow(WindowKind.APPLICATION, "com.example.app", 0, listOf(0f, 0f, 1f, 1f)))
            if (dialog) add(SnapWindow(WindowKind.DIALOG, "com.example.app", 1, listOf(0.1f, 0.3f, 0.9f, 0.7f)))
        },
        activityClass = null,
        nodes = listOf(
            SnapNode("n0", "id/list", "RecyclerView", "list", null, null, listOf(0f, 0f, 1f, 1f), scrollable = true),
            SnapNode("n1", "id/row", "LinearLayout", "button", "Row", null, listOf(0f, top, 1f, top + 0.1f), clickable = true),
        ),
        imeVisible = ime,
        capturedAtMs = 5_000L,
    )

    @Test
    fun observationFromSnapshotTracksLayoutWindowsAndKeyboard() {
        val a = ObservationId.from(screen(0.2f), null, 0, 1080, 2400)
        assertEquals(42L, a.frameSeq)
        assertEquals(5_000L, a.capturedAtMs)
        assertEquals(Freshness.Fresh, FreshnessPolicy.compare(a, ObservationId.from(screen(0.2f), null, 0, 1080, 2400), 5_000L))

        val scrolled = ObservationId.from(screen(0.3f), null, 0, 1080, 2400)
        assertNotEquals(a.layoutKey, scrolled.layoutKey)
        assertEquals(Freshness.Stale(StaleReason.LAYOUT_CHANGED), FreshnessPolicy.compare(a, scrolled, 5_000L))

        val dialog = ObservationId.from(screen(0.2f, dialog = true), null, 0, 1080, 2400)
        assertEquals(Freshness.Stale(StaleReason.WINDOW_CHANGED), FreshnessPolicy.compare(a, dialog, 5_000L))

        val keyboard = ObservationId.from(screen(0.2f, ime = true), null, 0, 1080, 2400)
        assertEquals(Freshness.Stale(StaleReason.IME_CHANGED), FreshnessPolicy.compare(a, keyboard, 5_000L))

        // Sub-1% jitter does not count as a layout change.
        val jitter = ObservationId.from(screen(0.2001f), null, 0, 1080, 2400)
        assertEquals(a.layoutKey, jitter.layoutKey)
    }

    @Test
    fun observationFromRedactedUsesSignature() {
        val s = snap(el("e0", text = "A"))
        val o = ObservationId.fromRedacted(s, 0, 1080, 2400, frameSeq = 3L, capturedAtMs = 9L)
        assertEquals("sig", o.screenSignature)
        assertFalse(o.layoutKey.isEmpty())
    }
}
