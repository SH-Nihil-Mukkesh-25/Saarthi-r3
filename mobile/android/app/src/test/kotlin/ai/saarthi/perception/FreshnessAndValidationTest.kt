package ai.saarthi.perception

import ai.saarthi.overlay.CardPlacement
import ai.saarthi.overlay.TargetGeometryValidator
import ai.saarthi.perception.PerceptionFixtures.candidate
import ai.saarthi.perception.PerceptionFixtures.el
import ai.saarthi.perception.PerceptionFixtures.obs
import ai.saarthi.perception.SyntheticFrames.box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FreshnessAndValidationTest {

    private fun staleReason(seen: ObservationId, now: ObservationId, nowMs: Long = 1_500L): StaleReason? =
        (FreshnessPolicy.compare(seen, now, nowMs) as? Freshness.Stale)?.reason

    @Test
    fun sameObservationIsFresh() {
        assertEquals(Freshness.Fresh, FreshnessPolicy.compare(obs(), obs(), 1_500L))
    }

    @Test
    fun eachChangeMakesCandidatesStaleWithItsReason() {
        assertEquals(StaleReason.APP_CHANGED, staleReason(obs(), obs(pkg = "com.other")))
        assertEquals(StaleReason.ROTATED, staleReason(obs(), obs(rotation = 90)))
        assertEquals(StaleReason.ROTATED, staleReason(obs(), obs(w = 2400, h = 1080)))
        assertEquals(StaleReason.WINDOW_CHANGED, staleReason(obs(), obs(windowKey = "APPLICATION:x:0|DIALOG:x:1")))
        assertEquals(StaleReason.IME_CHANGED, staleReason(obs(), obs(ime = true)))
        assertEquals(StaleReason.SCREEN_CHANGED, staleReason(obs(), obs(signature = "sig2")))
        assertEquals(StaleReason.SCROLLED, staleReason(obs(), obs(scrollKey = "s2")))
        assertEquals(StaleReason.LAYOUT_CHANGED, staleReason(obs(), obs(layoutKey = "L2")))
        assertEquals(StaleReason.TOO_OLD, staleReason(obs(at = 1_000L), obs(at = 1_000L), nowMs = 1_000L + 10_001L))
    }

    @Test
    fun mostFundamentalChangeIsReported() {
        // App switch also changes the signature and layout; the app change wins.
        assertEquals(StaleReason.APP_CHANGED, staleReason(obs(), obs(pkg = "com.other", signature = "x", layoutKey = "y")))
        // A dialog opening changes windows and the signature; the window change wins.
        assertEquals(StaleReason.WINDOW_CHANGED, staleReason(obs(), obs(windowKey = "w2", signature = "x")))
    }

    @Test
    fun overlayContaminationOnlyAffectsPixelEvidence() {
        val dirty = obs(overlayInFrame = true)
        val ocr = candidate(observation = dirty, sources = setOf(EvidenceSource.LOCAL_OCR))
        val a11y = candidate(observation = dirty, sources = setOf(EvidenceSource.ACCESSIBILITY))
        assertEquals(Freshness.Stale(StaleReason.OVERLAY_CONTAMINATED), FreshnessPolicy.check(ocr, dirty, 1_500L))
        assertEquals(Freshness.Fresh, FreshnessPolicy.check(a11y, dirty, 1_500L))
    }

    @Test
    fun validatorPassesFreshVisibleDeviceGeometry() {
        val r = CandidateValidator.validate(candidate(), obs(), 1_500L)
        assertTrue(r is CandidateValidator.Result.Validated)
        assertEquals(CardPlacement.RectF(100f, 900f, 500f, 1100f), (r as CandidateValidator.Result.Validated).box)
    }

    @Test
    fun validatorRejectsStaleCandidateAfterScroll() {
        val r = CandidateValidator.validate(candidate(observation = obs(scrollKey = "a")), obs(scrollKey = "b"), 1_500L)
        assertEquals(CandidateValidator.Result.Rejected(CandidateValidator.RejectReason.STALE, stale = StaleReason.SCROLLED), r)
    }

    @Test
    fun validatorRejectsCandidateWithoutDeviceGeometry() {
        val r = CandidateValidator.validate(candidate(box = null), obs(), 1_500L)
        assertEquals(CandidateValidator.Result.Rejected(CandidateValidator.RejectReason.NO_DEVICE_GEOMETRY), r)
    }

    @Test
    fun validatorRejectsInvisibleCandidate() {
        val r = CandidateValidator.validate(candidate(visible = false), obs(), 1_500L)
        assertEquals(CandidateValidator.Result.Rejected(CandidateValidator.RejectReason.NOT_VISIBLE), r)
    }

    @Test
    fun validatorDefersToGeometryRules() {
        val tiny = candidate(box = CardPlacement.RectF(10f, 10f, 14f, 14f))
        val r = CandidateValidator.validate(tiny, obs(), 1_500L)
        assertEquals(
            CandidateValidator.Result.Rejected(CandidateValidator.RejectReason.GEOMETRY, geometry = TargetGeometryValidator.Reason.TOO_SMALL),
            r,
        )
        val underKeyboard = candidate(box = CardPlacement.RectF(100f, 2000f, 500f, 2200f))
        val k = CandidateValidator.validate(underKeyboard, obs(), 1_500L, keyboardTopPx = 1500f)
        assertEquals(
            CandidateValidator.Result.Rejected(CandidateValidator.RejectReason.GEOMETRY, geometry = TargetGeometryValidator.Reason.UNDER_KEYBOARD),
            k,
        )
    }

    @Test
    fun geometryValidatorStaleFlagBlocksRing() {
        // The overlay draw seam passes targetIsFresh into snapshotIsCurrent.
        val r = TargetGeometryValidator.validate(
            CardPlacement.RectF(100f, 900f, 500f, 1100f), 1080f, 2400f, CardPlacement.Insets(), snapshotIsCurrent = false,
        )
        assertEquals(TargetGeometryValidator.Result.Invalid(TargetGeometryValidator.Reason.STALE), r)
    }

    @Test
    fun staleOcrEvidenceFailsFreshnessCheckAndNeverUpgradesCandidate() {
        val olderObs = obs(signature = "old_sig", frameSeq = 1L, at = 1_000L)
        val currentObs = obs(signature = "new_sig", frameSeq = 2L, at = 2_000L)
        // Candidate has fresh observation, but carries OCR evidence stamped with an older observation.
        val c = candidate(
            observation = currentObs,
            sources = setOf(EvidenceSource.ACCESSIBILITY, EvidenceSource.LOCAL_OCR),
        ).copy(
            provenance = listOf(
                Evidence(EvidenceSource.ACCESSIBILITY, 1f, a11yNodeId = "e0"),
                Evidence(EvidenceSource.LOCAL_OCR, 0.95f, text = "Old Label", observation = olderObs),
            ),
        )
        assertEquals(Freshness.Stale(StaleReason.SCREEN_CHANGED), FreshnessPolicy.check(c, currentObs, 2_100L))

        // EvidenceFuser drops any OCR line whose observationId belongs to an older frame, so it cannot upgrade an unlabelled node.
        val a11yNode = AccessibilityCandidates.fromElement(el("e0", text = null, bounds = listOf(0.1f, 0.4f, 0.9f, 0.5f)), currentObs)
        val staleOcr = OcrLine("Next", box(150, 1000, 400, 1100), 0.96f, observationId = olderObs)
        val fused = EvidenceFuser.fuse(currentObs, listOf(a11yNode), listOf(staleOcr), emptyList())
        val fusedCand = fused.candidates.single()
        assertNull("stale OCR line must never upgrade candidate label", fusedCand.label)
        assertEquals(setOf(EvidenceSource.ACCESSIBILITY), fusedCand.sources)
    }
}
