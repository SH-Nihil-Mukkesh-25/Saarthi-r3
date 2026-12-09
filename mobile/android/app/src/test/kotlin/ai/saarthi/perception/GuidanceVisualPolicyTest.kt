package ai.saarthi.perception

import ai.saarthi.net.model.TargetSpecDto
import ai.saarthi.perception.PerceptionFixtures.el
import ai.saarthi.perception.PerceptionFixtures.obs
import ai.saarthi.perception.PerceptionFixtures.snap
import ai.saarthi.perception.SyntheticFrames.box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** SYNTHETIC fixtures. Phase 4: only accepted, freshly revalidated local/cloud targets may be highlighted. */
class GuidanceVisualPolicyTest {
    private val o = obs(w = 540, h = 1200)
    private val now = 1_500L

    private fun res(
        status: PerceptionResolution.Status = PerceptionResolution.Status.RESOLVED,
        level: PerceptionResolution.Level = PerceptionResolution.Level.LOCAL_VISUAL,
        target: PerceptionCandidate? = cand(),
        alternatives: List<PerceptionCandidate> = emptyList(),
    ) = PerceptionResolution(status, target, alternatives, level)

    private fun cand(
        conf: Float = 0.7f,
        sources: Set<EvidenceSource> = setOf(EvidenceSource.ACCESSIBILITY, EvidenceSource.LOCAL_VISION),
        bounds: ai.saarthi.overlay.CardPlacement.RectF? = box(100, 600, 400, 680),
        observation: ObservationId = o,
    ) = PerceptionCandidate("c1-e0", "Settings", sources, bounds, localConfidence = conf, observation = observation)

    private fun reject(r: PerceptionResolution) = (GuidanceVisualPolicy.accept(r) as GuidanceVisualPolicy.Decision.Reject).reason

    @Test
    fun acceptsOnlyResolvedNonAccessibilityTargetsWithEnoughConfidence() {
        assertTrue(GuidanceVisualPolicy.accept(res()) is GuidanceVisualPolicy.Decision.Accept)
        assertEquals(GuidanceVisualPolicy.Rejection.NOT_RESOLVED, reject(res(status = PerceptionResolution.Status.NOT_FOUND)))
        assertEquals(GuidanceVisualPolicy.Rejection.NOT_RESOLVED, reject(res(status = PerceptionResolution.Status.AMBIGUOUS, target = null)))
        assertEquals(GuidanceVisualPolicy.Rejection.ACCESSIBILITY_LEVEL, reject(res(level = PerceptionResolution.Level.ACCESSIBILITY)))
        assertEquals(GuidanceVisualPolicy.Rejection.NO_TARGET, reject(res(target = null)))
        assertEquals(GuidanceVisualPolicy.Rejection.NO_DEVICE_GEOMETRY, reject(res(target = cand(bounds = null))))
        assertEquals(GuidanceVisualPolicy.Rejection.NO_DEVICE_GEOMETRY, reject(res(target = cand(bounds = box(10, 10, 10, 50)))))
        assertEquals(GuidanceVisualPolicy.Rejection.LOW_CONFIDENCE, reject(res(target = cand(conf = 0.4f))))
        assertEquals(GuidanceVisualPolicy.Rejection.AMBIGUOUS, reject(res(alternatives = listOf(cand()))))
    }

    @Test
    fun cloudSelectionNeedsLocalEvidenceAndConfidence() {
        val local = cand(sources = setOf(EvidenceSource.LOCAL_VISION))
        assertTrue(GuidanceVisualPolicy.accept(res(level = PerceptionResolution.Level.CLOUD_VISION, target = local.withCloudSelection(0.8f))) is GuidanceVisualPolicy.Decision.Accept)
        assertEquals(
            GuidanceVisualPolicy.Rejection.LOW_CLOUD_CONFIDENCE,
            reject(res(level = PerceptionResolution.Level.CLOUD_VISION, target = local.withCloudSelection(0.3f))),
        )
        assertEquals(
            GuidanceVisualPolicy.Rejection.LOW_CLOUD_CONFIDENCE,
            reject(res(level = PerceptionResolution.Level.CLOUD_VISION, target = local)), // no model confidence at all
        )
    }

    @Test
    fun revalidationRejectsStepChangeStaleAndBadGeometry() {
        val t = GuidanceVisualPolicy.VisualTarget(cand(), stepIndex = 2)
        assertTrue(GuidanceVisualPolicy.revalidate(t, 2, o, now) is CandidateValidator.Result.Validated)
        assertEquals(StaleReason.SCREEN_CHANGED, (GuidanceVisualPolicy.revalidate(t, 3, o, now) as CandidateValidator.Result.Rejected).stale)
        assertEquals(StaleReason.SCROLLED, (GuidanceVisualPolicy.revalidate(t, 2, o.copy(scrollKey = "s"), now) as CandidateValidator.Result.Rejected).stale)
        assertEquals(StaleReason.LAYOUT_CHANGED, (GuidanceVisualPolicy.revalidate(t, 2, o.copy(layoutKey = "x"), now) as CandidateValidator.Result.Rejected).stale)
        assertEquals(StaleReason.ROTATED, (GuidanceVisualPolicy.revalidate(t, 2, o.copy(rotation = 90), now) as CandidateValidator.Result.Rejected).stale)
        assertEquals(StaleReason.TOO_OLD, (GuidanceVisualPolicy.revalidate(t, 2, o, o.capturedAtMs + 20_000) as CandidateValidator.Result.Rejected).stale)
        val dirty = GuidanceVisualPolicy.VisualTarget(cand(observation = o.copy(overlayInFrame = true)), 2)
        assertEquals(StaleReason.OVERLAY_CONTAMINATED, (GuidanceVisualPolicy.revalidate(dirty, 2, o, now) as CandidateValidator.Result.Rejected).stale)
        val offScreen = GuidanceVisualPolicy.VisualTarget(cand(bounds = box(600, 1300, 700, 1400)), 2)
        assertEquals(CandidateValidator.RejectReason.GEOMETRY, (GuidanceVisualPolicy.revalidate(offScreen, 2, o, now) as CandidateValidator.Result.Rejected).reason)
    }

    @Test
    fun endToEndWithoutOcrOnlyVisuallyConfirmedAccessibilityLabelsCanBeAccepted() {
        // The production configuration: no OCR engine. A non-clickable "Settings" label sits inside a
        // drawn button that the detector finds. StepResolver alone rejects it (no clickable bonus).
        val s = snap(el("e0", text = "Settings", bounds = listOf(0.25f, 0.6f, 0.75f, 0.65f), clickable = false, role = "text"))
        val frame = SyntheticFrames.Canvas(540, 1200).rect(135, 720, 405, 780).frame(o)
        val pipeline = LocalVisualPipeline(null, HeuristicRegionProposer(), 34)
        val analysis = pipeline.analyze(frame, AccessibilityCandidates.fromSnapshot(s, o), o, now, emptySet())
        assertEquals(OcrFailure.MODEL_NOT_AVAILABLE, analysis.ocrFailure)
        val spec = TargetSpecDto(labels = listOf("Settings"))
        assertEquals(PerceptionResolution.Status.NOT_FOUND, PerceptionCoordinator.resolveAccessibility(spec, s, o).status)
        val r = PerceptionCoordinator(pipeline.stageFor(analysis)).resolve(spec, s, o)
        val d = GuidanceVisualPolicy.accept(r)
        assertTrue("got $r", d is GuidanceVisualPolicy.Decision.Accept)
        val t = GuidanceVisualPolicy.VisualTarget((d as GuidanceVisualPolicy.Decision.Accept).candidate, 0)
        assertTrue(GuidanceVisualPolicy.revalidate(t, 0, o, now) is CandidateValidator.Result.Validated)

        // An unlabelled icon alone is never accepted without OCR or a (fail-closed) cloud selection.
        val icon = SyntheticFrames.Canvas(540, 1200).rect(420, 1100, 480, 1160).frame(o)
        val a2 = LocalVisualPipeline(null, HeuristicRegionProposer(), 34).analyze(icon, emptyList(), o, now, emptySet())
        val r2 = PerceptionCoordinator(pipeline.stageFor(a2)).resolve(spec, snap(), o)
        assertTrue(GuidanceVisualPolicy.accept(r2) is GuidanceVisualPolicy.Decision.Reject)
    }

    @Test
    fun cloudStageWithoutVerifiedOcrNeverTransmits() {
        // Mirrors the service wiring: ocrEngine = null.
        var calls = 0
        val fused = EvidenceFuser.fuse(o, emptyList(), emptyList(), listOf(VisualRegion(box(420, 1100, 480, 1160), VisualRegion.Kind.ICON, 0.45f)))
        val gate = CloudVisionGate.Inputs(true, "2026-12-09", true, 34, false, false, true, 0)
        val sel = CloudVisionSelector(
            fused, SyntheticFrames.Canvas(540, 1200).frame(o), null, null, emptyList(), { gate }, { true },
            { calls++; null }, "t", "en",
        )
        val r = PerceptionCoordinator(cloudSelection = sel).resolve(TargetSpecDto(labels = listOf("Settings")), snap(), o)
        assertEquals(0, calls)
        assertTrue(GuidanceVisualPolicy.accept(r) is GuidanceVisualPolicy.Decision.Reject)
    }
}
