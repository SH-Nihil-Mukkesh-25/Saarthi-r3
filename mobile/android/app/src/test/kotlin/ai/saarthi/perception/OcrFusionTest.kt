package ai.saarthi.perception

import ai.saarthi.net.model.TargetSpecDto
import ai.saarthi.perception.PerceptionFixtures.obs
import ai.saarthi.perception.SyntheticFrames.box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4: OCR as text evidence in fusion, uncovered-text and rival abstention, script-aware matching. SYNTHETIC only. */
class OcrFusionTest {
    private val o = obs() // 1080 × 2400

    private fun a11y(id: String, label: String?, l: Int, t: Int, r: Int, b: Int) = PerceptionCandidate(
        id = id,
        label = label,
        sources = setOf(EvidenceSource.ACCESSIBILITY),
        boundsPx = box(l, t, r, b),
        a11yNodeId = id,
        localConfidence = 1f,
        interactivity = Interactivity.A11Y_CLICKABLE,
        observation = o,
        provenance = listOf(Evidence(EvidenceSource.ACCESSIBILITY, 1f, a11yNodeId = id, text = label, boxPx = box(l, t, r, b))),
    )

    private fun ocr(text: String, l: Int, t: Int, r: Int, b: Int, conf: Float = 0.95f) =
        OcrLine(text, box(l, t, r, b), conf, observationId = o)

    private fun region(l: Int, t: Int, r: Int, b: Int, source: EvidenceSource = EvidenceSource.LOCAL_VISION) =
        VisualRegion(box(l, t, r, b), VisualRegion.Kind.BUTTON, 0.4f, source)

    private fun resolve(target: String, f: EvidenceFuser.Fused, th: PerceptionThresholds = PerceptionThresholds.DEFAULT) =
        ConfidenceEvaluator.evaluate(TargetSpecDto(labels = listOf(target)), f, th)

    @Test
    fun agreementResolvesAndKeepsProvenanceAndObservation() {
        val f = EvidenceFuser.fuse(o, listOf(a11y("e0", "Settings", 100, 100, 600, 200)), listOf(ocr("Settings", 150, 120, 450, 180)), emptyList())
        val r = resolve("Settings", f)
        assertEquals(PerceptionResolution.Status.RESOLVED, r.status)
        val t = r.target!!
        assertEquals(setOf(EvidenceSource.ACCESSIBILITY, EvidenceSource.LOCAL_OCR), t.sources)
        assertEquals(listOf(EvidenceSource.ACCESSIBILITY, EvidenceSource.LOCAL_OCR), t.provenance.map { it.source })
        assertEquals(o, t.observation)
    }

    @Test
    fun conflictingTextScoresBelowAgreement() {
        val agree = EvidenceFuser.fuse(o, listOf(a11y("e0", "Bluetooth", 100, 100, 600, 200)), listOf(ocr("Bluetooth", 150, 120, 450, 180)), emptyList())
        val conflict = EvidenceFuser.fuse(o, listOf(a11y("e0", "Wi-Fi", 100, 100, 600, 200)), listOf(ocr("Bluetooth", 150, 120, 450, 180)), emptyList())
        val a = resolve("Bluetooth", agree).target!!.localConfidence
        val c = resolve("Bluetooth", conflict).target?.localConfidence ?: 0f
        assertTrue("agree=$a conflict=$c", a > c)
    }

    @Test
    fun ocrOnlyNeverCreatesHighlightableCandidate() {
        val f = EvidenceFuser.fuse(o, emptyList(), listOf(ocr("Settings", 150, 250, 500, 350)), emptyList())
        assertTrue(f.candidates.none { it.isHighlightable })
        val r = resolve("Settings", f)
        assertEquals(PerceptionResolution.Status.NOT_FOUND, r.status)
        assertNull(r.target)
        assertEquals("abstain:uncovered_text", r.reason)
    }

    @Test
    fun accessibilityOnlyIsLeftToStepResolver() {
        val f = EvidenceFuser.fuse(o, listOf(a11y("e0", "Settings", 100, 100, 600, 200)), emptyList(), emptyList())
        assertEquals("abstain:no_pixel_evidence", resolve("Settings", f).reason)
    }

    @Test
    fun targetTextOnNoCandidateAbstainsEvenWhenAnotherCandidateMatches() {
        val f = EvidenceFuser.fuse(
            o,
            listOf(a11y("e0", "Settings", 100, 100, 600, 200)),
            listOf(ocr("Settings", 150, 120, 450, 180), ocr("Settings", 100, 1500, 400, 1560)),
            emptyList(),
        )
        assertEquals("abstain:uncovered_text", resolve("Settings", f).reason)
    }

    @Test
    fun rivalTieAbstainsAsAmbiguous() {
        val f = EvidenceFuser.fuse(
            o,
            emptyList(),
            listOf(ocr("OK", 120, 420, 280, 480), ocr("OK", 620, 420, 780, 480)),
            listOf(region(100, 400, 300, 500), region(600, 400, 800, 500)),
        )
        val r = resolve("OK", f)
        assertEquals(PerceptionResolution.Status.AMBIGUOUS, r.status)
        assertEquals(2, r.alternatives.size)
    }

    @Test
    fun ocrAttachesByIouOrCentreInside() {
        val th = PerceptionThresholds.DEFAULT
        val target = box(100, 100, 300, 200)
        assertTrue("centre inside, small IoU", EvidenceFuser.ocrAttaches(box(180, 140, 220, 160), target, th))
        assertTrue("centre outside, IoU >= 0.3", EvidenceFuser.ocrAttaches(box(160, 100, 400, 200), target, th))
        assertFalse("far away", EvidenceFuser.ocrAttaches(box(500, 500, 600, 600), target, th))
    }

    @Test
    fun learnedDetectorProvenanceIsPreserved() {
        val f = EvidenceFuser.fuse(o, emptyList(), listOf(ocr("Send", 120, 420, 280, 480)), listOf(region(100, 400, 300, 500, EvidenceSource.LOCAL_LEARNED_DETECTOR)))
        val c = f.candidates.single { it.isHighlightable }
        assertEquals(setOf(EvidenceSource.LOCAL_LEARNED_DETECTOR, EvidenceSource.LOCAL_OCR), c.sources)
        assertEquals(EvidenceSource.LOCAL_LEARNED_DETECTOR, c.provenance.first().source)
    }

    @Test(expected = IllegalArgumentException::class)
    fun visualRegionRejectsNonVisualSource() {
        VisualRegion(box(0, 0, 10, 10), VisualRegion.Kind.BUTTON, 0.4f, EvidenceSource.CLOUD_VISION)
    }

    @Test
    fun thresholdsComeFromConfigObject() {
        val f = EvidenceFuser.fuse(o, emptyList(), listOf(ocr("Wi-Fi", 120, 420, 280, 480)), listOf(region(100, 400, 300, 500)))
        assertEquals(PerceptionResolution.Status.RESOLVED, resolve("Wi-Fi", f).status)
        assertEquals("abstain:below_threshold", resolve("Wi-Fi", f, PerceptionThresholds(resolveMin = 0.99f)).reason)
    }

    @Test(expected = IllegalArgumentException::class)
    fun thresholdsRejectOutOfRangeValues() {
        PerceptionThresholds(rivalMargin = 1.5f)
    }

    @Test
    fun defaultThresholdsEqualFormerConstants() {
        val d = PerceptionThresholds.DEFAULT
        assertEquals(ConfidenceEvaluator.RESOLVE_MIN, d.resolveMin)
        assertEquals(0.15f, d.rivalMargin)
        assertEquals(0.3f, d.sameTargetIou)
        assertEquals(0.1f, d.agreementBonus)
        assertEquals(0.5f, d.visualAttachIou)
        assertEquals(0.1f, d.visualDropIou)
        assertEquals(0.5f, d.nmsIou)
        assertEquals(10_000L, d.freshnessMaxAgeMs)
    }

    @Test
    fun tamilNormalisationUnifiesVowelSignsDigitsAndGrantha() {
        // Precomposed vowel sign U+0BCA vs split U+0BC6 + U+0BBE.
        assertEquals(LabelNormalizer.normalize("கொ"), LabelNormalizer.normalize("கொ"))
        // Tamil digits one, two → 12.
        assertEquals("12", LabelNormalizer.normalize("௧௨"))
        // Grantha SHA vs SSA in "sri".
        assertEquals(LabelNormalizer.normalize("ஸ்ரீ"), LabelNormalizer.normalize("ஶ்ரீ"))
        val settingsTa = "அமைப்புகள்"
        assertEquals(1f, ConfidenceEvaluator.textMatch(settingsTa, listOf(LabelNormalizer.normalize(settingsTa))))
    }

    @Test
    fun hindiNormalisationUnifiesNuktaChandrabinduDigitsAndJoiners() {
        // Precomposed nukta letter U+095B vs plain U+091C.
        assertEquals(LabelNormalizer.normalize("ज"), LabelNormalizer.normalize("ज़"))
        // Chandrabindu vs anusvara.
        assertEquals(LabelNormalizer.normalize("हं"), LabelNormalizer.normalize("हँ"))
        // Devanagari digits one, two → 12.
        assertEquals("12", LabelNormalizer.normalize("१२"))
        // Zero-width joiner ignored.
        assertEquals(
            LabelNormalizer.normalize("सेटिंग्स"),
            LabelNormalizer.normalize("सेटिंग्‍स"),
        )
    }

    @Test
    fun latinCaseFoldsAndMixedScriptMatchesWholeWord() {
        assertEquals("wi-fi", LabelNormalizer.normalize("  WI-FI "))
        val wanted = listOf(LabelNormalizer.normalize("Wi-Fi"))
        assertEquals(0.85f, ConfidenceEvaluator.textMatch("வைஃபை Wi-Fi", wanted))
    }

    @Test
    fun drawPolicyRejectsOcrOnlyTargetEvenFromCloudLevel() {
        val ocrOnly = PerceptionCandidate(
            id = "c7-o0",
            label = "Settings",
            sources = setOf(EvidenceSource.LOCAL_OCR),
            boundsPx = box(100, 100, 400, 160),
            localConfidence = 0.9f,
            interactivity = Interactivity.TEXT_ONLY,
            observation = o,
        ).withCloudSelection(0.99f)
        for (level in listOf(PerceptionResolution.Level.LOCAL_VISUAL, PerceptionResolution.Level.CLOUD_VISION)) {
            val res = PerceptionResolution(PerceptionResolution.Status.RESOLVED, ocrOnly, level = level)
            assertEquals(
                GuidanceVisualPolicy.Decision.Reject(GuidanceVisualPolicy.Rejection.OCR_ONLY),
                GuidanceVisualPolicy.accept(res),
            )
        }
    }
}
