package ai.saarthi.perception

import ai.saarthi.net.model.TargetSpecDto
import ai.saarthi.perception.PerceptionFixtures.el
import ai.saarthi.perception.PerceptionFixtures.obs
import ai.saarthi.perception.SyntheticFrames.box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** SYNTHETIC fixtures only; thresholds are uncalibrated placeholders. */
class FusionAndConfidenceTest {
    private val o = obs() // 1080 × 2400

    /** a11y element at normalised bounds → candidate in px. */
    private fun a11y(id: String, text: String?, l: Float, t: Float, r: Float, b: Float, clickable: Boolean = true) =
        AccessibilityCandidates.fromElement(el(id, text = text, bounds = listOf(l, t, r, b), clickable = clickable), o)

    private fun ocr(text: String, l: Int, t: Int, r: Int, b: Int, conf: Float = 0.95f) = OcrLine(text, box(l, t, r, b), conf)

    private fun region(l: Int, t: Int, r: Int, b: Int, score: Float = 0.45f, kind: VisualRegion.Kind = VisualRegion.Kind.ICON) =
        VisualRegion(box(l, t, r, b), kind, score)

    // ---- fusion -----------------------------------------------------------------------------

    @Test
    fun ocrInsideAccessibilityNodeIsAttachedWithProvenance() {
        // Unlabelled clickable node (icon-only button whose label exists only as pixels).
        val node = a11y("e0", null, 0.1f, 0.5f, 0.5f, 0.55f) // 108,1200 – 540,1320
        val f = EvidenceFuser.fuse(o, listOf(node), listOf(ocr("Settings", 150, 1220, 400, 1300)), emptyList())
        assertEquals(1, f.candidates.size)
        val c = f.candidates[0]
        assertEquals("Settings", c.label)
        assertEquals(setOf(EvidenceSource.ACCESSIBILITY, EvidenceSource.LOCAL_OCR), c.sources)
        assertEquals(node.boundsPx, c.boundsPx) // geometry stays the accessibility node's
        assertEquals(listOf(EvidenceSource.ACCESSIBILITY, EvidenceSource.LOCAL_OCR), c.provenance.map { it.source })
        assertEquals(1, f.stats.ocrAttachedToA11y)
    }

    @Test
    fun nodeLessTextAndIconBecomeIndependentCandidates() {
        val f = EvidenceFuser.fuse(
            o,
            emptyList(),
            listOf(ocr("தேடல்", 100, 300, 400, 360)),
            listOf(region(900, 2200, 1000, 2300)),
        )
        val text = f.candidates.single { EvidenceSource.LOCAL_OCR in it.sources }
        val icon = f.candidates.single { it.sources == setOf(EvidenceSource.LOCAL_VISION) }
        assertEquals(Interactivity.TEXT_ONLY, text.interactivity)
        assertNull(text.a11yNodeId)
        assertEquals(box(100, 300, 400, 360), text.boundsPx)
        assertEquals(Interactivity.VISUAL_CONTROL, icon.interactivity)
        assertNull(icon.label)
        assertEquals(box(900, 2200, 1000, 2300), icon.boundsPx)
        assertTrue(f.candidates.all { it.observation == o })
    }

    @Test
    fun ocrInsideVisualRegionLabelsIt() {
        val f = EvidenceFuser.fuse(o, emptyList(), listOf(ocr("बुक करें", 220, 1510, 560, 1570)), listOf(region(200, 1500, 600, 1580, kind = VisualRegion.Kind.BUTTON)))
        val c = f.candidates.single()
        assertEquals("बुक करें", c.label)
        assertEquals(setOf(EvidenceSource.LOCAL_VISION, EvidenceSource.LOCAL_OCR), c.sources)
        assertEquals(box(200, 1500, 600, 1580), c.boundsPx)
        assertEquals(1, f.stats.ocrLabelledVisual)
    }

    @Test
    fun visualOverlapWithAccessibilityIsAttachedDroppedOrKept() {
        val node = a11y("e0", "Menu", 0.0f, 0.0f, 0.1f, 0.05f) // 0,0 – 108,120
        val same = region(0, 0, 108, 120)       // IoU 1 → attach
        val partial = region(40, 40, 160, 160)  // IoU ~0.25 → drop
        val separate = region(500, 500, 600, 600)
        val f = EvidenceFuser.fuse(o, listOf(node), emptyList(), listOf(same, partial, separate))
        assertEquals(1, f.stats.visualAttachedToA11y)
        assertEquals(1, f.stats.visualDroppedOverlap)
        assertEquals(1, f.stats.visualOnly)
        assertEquals(2, f.candidates.size)
        assertTrue(EvidenceSource.LOCAL_VISION in f.candidates.single { it.a11yNodeId == "e0" }.sources)
    }

    @Test
    fun duplicateVisualRegionsAndInvalidBoxesAreRemoved() {
        val f = EvidenceFuser.fuse(
            o,
            emptyList(),
            listOf(ocr("x", 10, 10, 10, 50), OcrLine("y", box(Float.NaN, 0, 10, 10), 0.9f), ocr("off", 2000, 2500, 2100, 2600)),
            listOf(region(100, 100, 200, 200, score = 0.45f), region(105, 105, 205, 205, score = 0.35f), region(-50, -50, -10, -10)),
        )
        assertEquals(1, f.stats.visualDroppedDuplicate)
        assertEquals(4, f.stats.invalidBoxes)
        assertEquals(1, f.candidates.size)
        assertEquals(0.45f, f.candidates[0].localConfidence)
    }

    @Test
    fun candidatesFromAnotherObservationAreIgnored() {
        val old = AccessibilityCandidates.fromElement(el("e0", text = "A"), obs(signature = "old"))
        assertTrue(EvidenceFuser.fuse(o, listOf(old), emptyList(), emptyList()).candidates.isEmpty())
    }

    // ---- confidence -------------------------------------------------------------------------

    private fun resolve(label: String, f: EvidenceFuser.Fused) = ConfidenceEvaluator.evaluate(TargetSpecDto(labels = listOf(label)), f)

    @Test
    fun resolvesVisualControlsLabelledByTamilHindiAndEnglishOcr() {
        // P4: OCR text alone never authorises a highlight, so each label sits on a visual region.
        val f = EvidenceFuser.fuse(
            o,
            emptyList(),
            listOf(ocr("அமைப்புகள்", 100, 300, 500, 360), ocr("सेटिंग्स", 100, 600, 500, 660), ocr("Display", 100, 900, 500, 960)),
            listOf(
                region(80, 290, 520, 370, kind = VisualRegion.Kind.BUTTON),
                region(80, 590, 520, 670, kind = VisualRegion.Kind.BUTTON),
                region(80, 890, 520, 970, kind = VisualRegion.Kind.BUTTON),
            ),
        )
        for ((label, top) in listOf("அமைப்புகள்" to 300f, "सेटिंग्स" to 600f, "display" to 900f)) {
            val r = resolve(label, f)
            assertEquals(label, PerceptionResolution.Status.RESOLVED, r.status)
            assertEquals(top - 10f, r.target!!.boundsPx!!.top)
            assertEquals(PerceptionResolution.Level.LOCAL_VISUAL, r.level)
            assertTrue(r.target!!.localConfidence >= ConfidenceEvaluator.RESOLVE_MIN)
        }
    }

    @Test
    fun mixedLanguageLabelMatchesWholeWord() {
        // Mixed Tamil-English label on a button-like region; a separate "Recall" text line.
        val f = EvidenceFuser.fuse(
            o,
            emptyList(),
            listOf(ocr("WhatsApp அமைப்புகள்", 100, 300, 700, 360), ocr("Recall", 100, 500, 400, 560)),
            listOf(region(80, 280, 720, 380, kind = VisualRegion.Kind.BUTTON)),
        )
        assertEquals(PerceptionResolution.Status.RESOLVED, resolve("அமைப்புகள்", f).status)
        assertEquals(PerceptionResolution.Status.NOT_FOUND, resolve("call", f).status) // never "Recall"
    }

    @Test
    fun targetTextAlsoVisibleAsPlainTextAbstains() {
        val f = EvidenceFuser.fuse(
            o,
            emptyList(),
            listOf(ocr("Book", 220, 1510, 400, 1570), ocr("Book", 100, 300, 300, 360)),
            listOf(region(200, 1500, 600, 1580, kind = VisualRegion.Kind.BUTTON)),
        )
        // P4: the same target text also sits on no candidate → unclear which is meant → abstain.
        val r = resolve("Book", f)
        assertEquals(PerceptionResolution.Status.NOT_FOUND, r.status)
        assertEquals("abstain:uncovered_text", r.reason)
    }

    @Test
    fun twoEqualMatchesAreAmbiguousNotGuessed() {
        val f = EvidenceFuser.fuse(
            o,
            emptyList(),
            listOf(ocr("Share", 100, 300, 400, 360), ocr("Share", 100, 1300, 400, 1360)),
            listOf(region(80, 290, 420, 370, kind = VisualRegion.Kind.BUTTON), region(80, 1290, 420, 1370, kind = VisualRegion.Kind.BUTTON)),
        )
        val r = resolve("Share", f)
        assertEquals(PerceptionResolution.Status.AMBIGUOUS, r.status)
        assertNull(r.target)
        assertEquals(2, r.alternatives.size)
    }

    @Test
    fun unlabelledIconAloneNeverResolves() {
        val f = EvidenceFuser.fuse(o, emptyList(), emptyList(), listOf(region(900, 2200, 1000, 2300)))
        val r = resolve("Settings", f)
        assertEquals(PerceptionResolution.Status.NOT_FOUND, r.status)
        assertEquals("abstain:no_text_match", r.reason)
    }

    @Test
    fun lowOcrConfidenceAbstains() {
        val f = EvidenceFuser.fuse(
            o,
            emptyList(),
            listOf(ocr("Settings", 100, 300, 400, 360, conf = 0.4f)),
            listOf(region(80, 290, 420, 370, kind = VisualRegion.Kind.BUTTON)),
        )
        assertEquals("abstain:below_threshold", resolve("Settings", f).reason)
    }

    @Test
    fun accessibilityOnlyMatchIsLeftToStepResolver() {
        val f = EvidenceFuser.fuse(o, listOf(a11y("e0", "Settings", 0.1f, 0.1f, 0.5f, 0.15f)), emptyList(), emptyList())
        assertEquals("abstain:no_pixel_evidence", resolve("Settings", f).reason)
    }

    @Test
    fun accessibilityAndOcrAgreementRaisesConfidence() {
        val agree = EvidenceFuser.fuse(o, listOf(a11y("e0", "Settings", 0.1f, 0.1f, 0.5f, 0.15f)), listOf(ocr("Settings", 150, 250, 500, 350)), emptyList())
        val visualOnly = EvidenceFuser.fuse(o, emptyList(), listOf(ocr("Settings", 150, 250, 500, 350)), listOf(region(120, 230, 520, 370, kind = VisualRegion.Kind.BUTTON)))
        val a = resolve("Settings", agree).target!!.localConfidence
        val b = resolve("Settings", visualOnly).target!!.localConfidence
        assertTrue("agree=$a visualOnly=$b", a > b)
    }

    @Test
    fun noTargetTextOrWrongPackageAbstains() {
        val f = EvidenceFuser.fuse(o, emptyList(), listOf(ocr("Settings", 100, 300, 400, 360)), emptyList())
        assertEquals("abstain:no_target_text", ConfidenceEvaluator.evaluate(TargetSpecDto(), f).reason)
        assertEquals(
            "abstain:no_text_match",
            ConfidenceEvaluator.evaluate(TargetSpecDto(labels = listOf("Settings"), packageName = "com.other"), f).reason,
        )
    }
}
