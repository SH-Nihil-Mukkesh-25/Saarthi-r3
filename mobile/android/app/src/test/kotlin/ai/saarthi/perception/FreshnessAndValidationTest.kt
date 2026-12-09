package ai.saarthi.perception

import ai.saarthi.overlay.CardPlacement
import ai.saarthi.overlay.TargetGeometryValidator
import ai.saarthi.perception.PerceptionFixtures.candidate
import ai.saarthi.perception.PerceptionFixtures.obs
import org.junit.Assert.assertEquals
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
}
