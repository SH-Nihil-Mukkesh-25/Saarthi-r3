package ai.saarthi.perception

import ai.saarthi.net.model.TargetSpecDto
import ai.saarthi.perception.PerceptionFixtures.el
import ai.saarthi.perception.PerceptionFixtures.obs
import ai.saarthi.perception.PerceptionFixtures.snap
import ai.saarthi.perception.SyntheticFrames.ICON
import ai.saarthi.perception.SyntheticFrames.box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** SYNTHETIC fixtures only. No real OCR engine; MockOcrEngine stands in. */
class LocalVisualPipelineTest {
    private val o = obs(w = 540, h = 1200, frameSeq = 1L, at = 1_000L)
    private val now = 1_500L
    private val tamilLabel = OcrLine("அமைப்புகள்", box(425, 1120, 475, 1140), 0.95f) // inside the bottom icon

    private fun pipeline(engine: OcrEngine? = MockOcrEngine(listOf(tamilLabel)), sdk: Int = 34) =
        LocalVisualPipeline(engine, HeuristicRegionProposer(), sdk)

    private fun frame(observation: ObservationId = o) = SyntheticFrames.screen().frame(observation)

    @Test
    fun api26To29StaysAccessibilityOnly() {
        for (sdk in 26..29) {
            val a = pipeline(sdk = sdk).analyze(frame(), emptyList(), o, now, setOf(OcrScript.TAMIL))
            assertEquals(LocalVisualPipeline.Availability.API_TOO_OLD, a.availability)
            assertNull(a.fused)
        }
        assertEquals(LocalVisualPipeline.Availability.AVAILABLE, pipeline(sdk = 30).analyze(frame(), emptyList(), o, now, emptySet()).availability)
    }

    @Test
    fun missingInvalidOrStaleFramesAreNotProcessed() {
        val p = pipeline()
        assertEquals(LocalVisualPipeline.Availability.NO_FRAME, p.analyze(null, emptyList(), o, now, emptySet()).availability)
        assertEquals(LocalVisualPipeline.Availability.INVALID_FRAME, p.analyze(PixelFrame(10, 10, IntArray(3), o), emptyList(), o, now, emptySet()).availability)
        val scrolled = o.copy(scrollKey = "after")
        assertEquals(LocalVisualPipeline.Availability.FRAME_STALE, p.analyze(frame(), emptyList(), scrolled, now, emptySet()).availability)
        assertEquals(0, p.framesProcessed)
    }

    @Test
    fun ocrFailuresDegradeToVisualAndAccessibility() {
        val cases = listOf(
            null to OcrFailure.MODEL_NOT_AVAILABLE,
            MockOcrEngine(failure = OcrFailure.MODEL_LOAD_FAILED) to OcrFailure.MODEL_LOAD_FAILED,
            MockOcrEngine(throwOnRecognize = true) to OcrFailure.INFERENCE_FAILED,
            MockOcrEngine(listOf(tamilLabel), supported = setOf(OcrScript.LATIN)) to OcrFailure.UNSUPPORTED_SCRIPT,
        )
        for ((engine, expected) in cases) {
            val a = pipeline(engine).analyze(frame(), emptyList(), o, now, setOf(OcrScript.TAMIL))
            assertEquals(expected, a.ocrFailure)
            assertEquals(LocalVisualPipeline.Availability.AVAILABLE, a.availability)
            assertEquals("visual candidates survive OCR failure ($expected)", 3, a.fused!!.candidates.size)
            assertTrue(a.fused!!.candidates.all { it.sources == setOf(EvidenceSource.LOCAL_VISION) })
        }
    }

    @Test
    fun unchangedFrameIsNotReprocessed() {
        val engine = MockOcrEngine(listOf(tamilLabel))
        val p = pipeline(engine)
        val first = p.analyze(frame(), emptyList(), o, now, setOf(OcrScript.TAMIL))
        val o2 = o.copy(frameSeq = 2L, capturedAtMs = 1_200L) // same screen, later event
        val second = p.analyze(frame(o2), emptyList(), o2, now, setOf(OcrScript.TAMIL))
        assertFalse(first.reusedPreviousFrame)
        assertTrue(second.reusedPreviousFrame)
        assertEquals(1, engine.calls)
        assertEquals(1, p.framesProcessed)
        assertTrue("re-fused candidates belong to the new observation", second.fused!!.candidates.all { it.observation.frameSeq == 2L })

        val changed = SyntheticFrames.screen().rect(100, 900, 200, 1000).frame(o2)
        assertFalse(p.analyze(changed, emptyList(), o2, now, setOf(OcrScript.TAMIL)).reusedPreviousFrame)
        assertEquals(2, engine.calls)
    }

    @Test
    fun nodeLessTamilIconResolvesThroughCoordinatorAndValidates() {
        val s = snap(el("e0", text = "Chats", bounds = listOf(0.05f, 0.1f, 0.4f, 0.15f)))
        val a11y = AccessibilityCandidates.fromSnapshot(s, o)
        val p = pipeline()
        val analysis = p.analyze(frame(), a11y, o, now, setOf(OcrScript.TAMIL, OcrScript.LATIN))
        val spec = TargetSpecDto(labels = listOf("அமைப்புகள்"))

        assertEquals(PerceptionResolution.Status.NOT_FOUND, PerceptionCoordinator.resolveAccessibility(spec, s, o).status)
        val r = PerceptionCoordinator(localVisual = p.stageFor(analysis)).resolve(spec, s, o)
        assertEquals(PerceptionResolution.Status.RESOLVED, r.status)
        assertEquals(PerceptionResolution.Level.LOCAL_VISUAL, r.level)
        val t = r.target!!
        assertNull(t.a11yNodeId)
        assertEquals(setOf(EvidenceSource.LOCAL_VISION, EvidenceSource.LOCAL_OCR), t.sources)
        assertTrue(BoxMath.iou(t.boundsPx!!, ICON) >= 0.6f)

        assertTrue(CandidateValidator.validate(t, o, now) is CandidateValidator.Result.Validated)
        assertEquals(
            CandidateValidator.Result.Rejected(CandidateValidator.RejectReason.STALE, stale = StaleReason.SCROLLED),
            CandidateValidator.validate(t, o.copy(scrollKey = "moved"), now),
        )
    }

    @Test
    fun localAbstentionKeepsAccessibilityResult() {
        val s = snap(
            el("e0", text = "Display", bounds = listOf(0f, 0.1f, 1f, 0.2f)),
            el("e1", text = "Display", bounds = listOf(0f, 0.5f, 1f, 0.6f)),
        )
        val p = pipeline(MockOcrEngine())
        val analysis = p.analyze(frame(), AccessibilityCandidates.fromSnapshot(s, o), o, now, emptySet())
        val r = PerceptionCoordinator(localVisual = p.stageFor(analysis)).resolve(TargetSpecDto(labels = listOf("Display")), s, o)
        assertEquals(PerceptionResolution.Status.AMBIGUOUS, r.status)
        assertEquals(PerceptionResolution.Level.ACCESSIBILITY, r.level)
    }

    @Test
    fun overlayContaminatedFrameCannotBeHighlighted() {
        val dirty = o.copy(overlayInFrame = true)
        val p = pipeline()
        val analysis = p.analyze(frame(dirty), emptyList(), o, now, setOf(OcrScript.TAMIL))
        val t = ConfidenceEvaluator.evaluate(TargetSpecDto(labels = listOf("அமைப்புகள்")), analysis.fused!!).target!!
        assertEquals(
            CandidateValidator.Result.Rejected(CandidateValidator.RejectReason.STALE, stale = StaleReason.OVERLAY_CONTAMINATED),
            CandidateValidator.validate(t, o, now),
        )
    }

    @Test
    fun frameBoxesAreScaledToDisplayPixels() {
        val half = SyntheticFrames.Canvas(270, 600).rect(210, 550, 240, 580) // icon at half resolution
        val a = pipeline(MockOcrEngine()).analyze(half.frame(o), emptyList(), o, now, emptySet())
        val icon = a.fused!!.candidates.single()
        assertTrue("got ${icon.boundsPx}", BoxMath.iou(icon.boundsPx!!, ICON) >= 0.6f)
    }
}
