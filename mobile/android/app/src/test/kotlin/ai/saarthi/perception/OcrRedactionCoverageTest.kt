package ai.saarthi.perception

import ai.saarthi.net.model.TargetSpecDto
import ai.saarthi.perception.PerceptionFixtures.obs
import ai.saarthi.perception.SyntheticFrames.box
import ai.saarthi.perception.ocr.OcrModelStore
import ai.saarthi.perception.ocr.PpOcrV5Engine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OcrRedactionCoverageTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun solidFillMasksAllNonCandidateOcrBoxesWithoutBlur() {
        val o = obs(w = 540, h = 1200)
        // Candidate button spans (120, 700, 420, 760); separate text sits at (100, 300, 300, 340).
        val canvas = SyntheticFrames.Canvas(540, 1200)
            .rect(120, 700, 420, 760, SyntheticFrames.GREY)
            .rect(100, 300, 300, 340, SyntheticFrames.WHITE)
        val frame = canvas.frame(o)

        val cand = PerceptionCandidate(
            id = "c1",
            label = null,
            sources = setOf(EvidenceSource.LOCAL_VISION),
            boundsPx = box(120, 700, 420, 760),
            localConfidence = 0.45f,
            visible = true,
            interactivity = Interactivity.VISUAL_CONTROL,
            observation = o,
        )
        val candText = OcrLine("Next", box(140, 710, 260, 750), 0.92f, observationId = o)
        val nonCandText = OcrLine("Secret balance", box(100, 300, 300, 340), 0.90f, observationId = o)
        val ocr = OcrResult.Success(listOf(candText, nonCandText), "verified-ocr", o)
        val engine = MockOcrEngine(listOf(candText, nonCandText), verified = true)

        val (coverage, masked) = OcrRedactionCoverage.verifyAndMaskFullFrame(frame, engine, ocr, listOf(cand))
        coverage as OcrRedactionCoverage.CoverageResult.Verified
        assertEquals(1, coverage.nonCandidateBoxes.size)
        assertEquals(1, coverage.candidateBoxes.size)
        assertEquals(nonCandText.boxPx, coverage.nonCandidateBoxes.single())

        val pixels = requireNotNull(masked)
        // Every pixel inside the non-candidate OCR box must be solid opaque fill (never original white/blur).
        for (y in 300 until 340) {
            for (x in 100 until 300) {
                assertEquals(
                    "pixel ($x,$y) must have solid fill mask",
                    OcrRedactionCoverage.SOLID_MASK_ARGB,
                    pixels[y * frame.width + x],
                )
            }
        }
        // Pixels inside the candidate button outside any OCR box keep their canvas color (not needlessly blanked).
        assertEquals(SyntheticFrames.GREY, pixels[705 * frame.width + 380])
    }

    @Test
    fun ocrTimeoutFailureOrStaleObservationFailsClosedAndBlocksUpload() {
        val o1 = obs(w = 540, h = 1200, frameSeq = 1L)
        val o2 = obs(w = 540, h = 1200, frameSeq = 2L)
        val frame = SyntheticFrames.Canvas(540, 1200).frame(o2)
        val cand = PerceptionFixtures.candidate(observation = o2, sources = setOf(EvidenceSource.LOCAL_VISION))
        val engine = MockOcrEngine(verified = true)

        val timeoutCov = OcrRedactionCoverage.verifyAndMaskFullFrame(
            frame,
            engine,
            OcrResult.Failure(OcrFailure.TIMEOUT, engine.id),
            listOf(cand),
        )
        assertTrue(timeoutCov.first is OcrRedactionCoverage.CoverageResult.FailedClosed)
        assertNull(timeoutCov.second)

        val staleCov = OcrRedactionCoverage.verifyAndMaskFullFrame(
            frame,
            engine,
            OcrResult.Success(listOf(OcrLine("OK", box(100, 100, 200, 140), 0.9f, observationId = o1)), engine.id, o1),
            listOf(cand),
        )
        assertEquals(
            "ocr_observation_mismatch",
            (staleCov.first as OcrRedactionCoverage.CoverageResult.FailedClosed).reason,
        )

        val lowConfCov = OcrRedactionCoverage.verifyAndMaskFullFrame(
            frame,
            engine,
            OcrResult.Success(listOf(OcrLine("blurry", box(100, 100, 200, 140), 0.25f, observationId = o2)), engine.id, o2),
            listOf(cand),
        )
        assertEquals(
            "ocr_confidence_below_threshold",
            (lowConfCov.first as OcrRedactionCoverage.CoverageResult.FailedClosed).reason,
        )
    }

    @Test
    fun productionEngineIsMarkedUnverifiedForRedactionAndConsentOffNeverTransmits() {
        val o = obs(w = 540, h = 1200)
        val store = OcrModelStore(tmp.root, "", smartSightEnabled = { false })
        val prodEngine = PpOcrV5Engine(store)
        assertFalse(prodEngine.verifiedForRedaction)

        var uploads = 0
        val fused = EvidenceFuser.fuse(
            o,
            emptyList(),
            emptyList(),
            listOf(VisualRegion(box(120, 700, 420, 760), VisualRegion.Kind.BUTTON, 0.4f)),
        )
        val frame = SyntheticFrames.Canvas(540, 1200).frame(o)
        val selector = CloudVisionSelector(
            fused = fused,
            frame = frame,
            ocrEngine = prodEngine,
            ocrResult = OcrResult.Failure(OcrFailure.MODEL_NOT_AVAILABLE, prodEngine.id),
            protectedBoxesPx = emptyList(),
            gateInputs = {
                CloudVisionGate.Inputs(
                    consentGranted = false,
                    consentDisclosureVersion = null,
                    serverCloudEnabled = false,
                    sdkInt = 34,
                    sensitiveScreen = false,
                    secureWindow = false,
                    networkAvailable = true,
                    taskEscalations = 0,
                )
            },
            consentStillGranted = { false },
            transport = VisionSelectTransport { _ ->
                uploads++
                error("must not upload")
            },
            taskKey = "task-1",
            language = "en",
        )
        val local = PerceptionResolution(PerceptionResolution.Status.NOT_FOUND, null, level = PerceptionResolution.Level.LOCAL_VISUAL, reason = "test")
        val out = selector.select(TargetSpecDto(labels = listOf("Next")), local, o)
        assertNull(out)
        assertEquals(0, uploads)
    }
}
