package ai.saarthi.perception.detector

import ai.saarthi.perception.EvidenceSource
import ai.saarthi.perception.HeuristicRegionProposer
import ai.saarthi.perception.PerceptionFixtures
import ai.saarthi.perception.SyntheticFrames
import ai.saarthi.perception.VisualRegion
import ai.saarthi.perception.eval.PerceptionEval
import ai.saarthi.perception.ocr.OcrModelStore
import ai.saarthi.perception.ocr.OcrNativeBackend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LearnedRegionDetectorTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeDetectorBackend(
        var rows: FloatArray = FloatArray(0),
        var rowCount: Int = 0,
    ) : OcrNativeBackend {
        var createCalls = 0
        var detectRegionCalls = 0
        var releaseCalls = 0

        override val isAvailable: Boolean = true

        override fun createNet(paramPath: String, binPath: String, useFp16: Boolean, numThreads: Int): Long {
            createCalls++
            return 77L
        }

        override fun releaseNet(handle: Long) {
            releaseCalls++
        }

        override fun detect(
            handle: Long,
            argb: IntArray,
            imgW: Int,
            imgH: Int,
            targetW: Int,
            targetH: Int,
            padW: Int,
            padH: Int,
            outDims: IntArray,
        ): FloatArray? = null

        override fun recognize(handle: Long, cropArgb: IntArray, cropW: Int, cropH: Int): FloatArray? = null

        override fun detectRegions(
            handle: Long,
            argb: IntArray,
            imgW: Int,
            imgH: Int,
            targetW: Int,
            targetH: Int,
            outDims: IntArray,
        ): FloatArray? {
            detectRegionCalls++
            outDims[0] = 6
            outDims[1] = rowCount
            return rows
        }
    }

    private fun storeWithDetectorFiles(): OcrModelStore {
        val root = tmp.newFolder("ocr_store")
        val vdir = File(root, "v5").apply { mkdirs() }
        File(vdir, "ui_picodet.param").writeText("param")
        File(vdir, "ui_picodet.bin").writeBytes(byteArrayOf(1, 2, 3))
        return OcrModelStore(root, "https://example.org", smartSightEnabled = { true })
    }

    @Test
    fun featureFlagOffReturnsEmptyWithoutLoadingNativeNet() {
        val backend = FakeDetectorBackend()
        val detector = LearnedRegionDetector(
            modelStore = storeWithDetectorFiles(),
            backend = backend,
            flags = { PerceptionFeatureFlags.DEFAULT },
        )
        assertFalse(PerceptionFeatureFlags.DEFAULT.learnedDetectorEnabled)
        val frame = SyntheticFrames.screen().frame(PerceptionFixtures.obs())
        assertTrue(detector.propose(frame).isEmpty())
        assertEquals(0, backend.createCalls)
        assertEquals(0, backend.detectRegionCalls)
    }

    @Test
    fun flagOnDecodesAllSevenUiClassesWithLearnedProvenanceAndNms() {
        // 7 classes (indices 0..6) in 320x320 input coordinates + 1 duplicate overlapped box.
        val raw = floatArrayOf(
            0f, 0.90f, 10f, 10f, 110f, 50f,   // BUTTON
            1f, 0.85f, 120f, 10f, 160f, 50f,  // ICON_BUTTON
            2f, 0.80f, 10f, 60f, 200f, 100f,  // TEXT_FIELD
            3f, 0.75f, 10f, 110f, 40f, 140f,  // CHECKBOX
            4f, 0.70f, 10f, 150f, 90f, 180f,  // TAB
            5f, 0.65f, 100f, 150f, 180f, 180f, // MENU
            6f, 0.60f, 10f, 190f, 100f, 220f, // OTHER
            0f, 0.40f, 11f, 11f, 109f, 49f,   // suppressed by NMS against row 0
        )
        val backend = FakeDetectorBackend(raw, rowCount = 8)
        val detector = LearnedRegionDetector(
            modelStore = storeWithDetectorFiles(),
            backend = backend,
            flags = { PerceptionFeatureFlags(learnedDetectorEnabled = true) },
        )
        val frame = SyntheticFrames.screen().frame(PerceptionFixtures.obs())
        val regions = detector.propose(frame)

        assertEquals(7, regions.size)
        assertEquals(
            setOf(
                VisualRegion.Kind.BUTTON,
                VisualRegion.Kind.ICON_BUTTON,
                VisualRegion.Kind.TEXT_FIELD,
                VisualRegion.Kind.CHECKBOX,
                VisualRegion.Kind.TAB,
                VisualRegion.Kind.MENU,
                VisualRegion.Kind.OTHER,
            ),
            regions.map { it.kind }.toSet(),
        )
        assertTrue(regions.all { it.source == EvidenceSource.LOCAL_LEARNED_DETECTOR })

        detector.releaseModels()
        assertEquals(1, backend.releaseCalls)
    }

    @Test
    fun missingModelsDegradesToEmptyWithoutThrowing() {
        val emptyRoot = tmp.newFolder("empty_store")
        val backend = FakeDetectorBackend()
        val detector = LearnedRegionDetector(
            modelStore = OcrModelStore(emptyRoot, "", smartSightEnabled = { true }),
            backend = backend,
            flags = { PerceptionFeatureFlags(learnedDetectorEnabled = true) },
        )
        val frame = SyntheticFrames.screen().frame(PerceptionFixtures.obs())
        assertTrue(detector.propose(frame).isEmpty())
        assertEquals(0, backend.detectRegionCalls)
    }

    @Test
    fun compositeProposerRunsHeuristicOnlyWhenFlagOffAndCombinesWhenOn() {
        val backend = FakeDetectorBackend(
            floatArrayOf(2f, 0.88f, 20f, 20f, 180f, 60f),
            rowCount = 1,
        )
        var enabled = false
        val composite = CompositeRegionProposer(
            heuristic = HeuristicRegionProposer(),
            learned = LearnedRegionDetector(
                modelStore = storeWithDetectorFiles(),
                backend = backend,
                flags = { PerceptionFeatureFlags(enabled) },
            ),
            flags = { PerceptionFeatureFlags(enabled) },
        )
        val frame = SyntheticFrames.screen().frame(PerceptionFixtures.obs())
        val off = composite.propose(frame)
        assertTrue(off.isNotEmpty())
        assertTrue(off.none { it.source == EvidenceSource.LOCAL_LEARNED_DETECTOR })

        enabled = true
        val on = composite.propose(frame)
        assertTrue(on.any { it.source == EvidenceSource.LOCAL_LEARNED_DETECTOR })
        assertEquals(off.size + 1, on.size)
    }

    @Test
    fun evalCompareProposersComputesPerClassAndGate() {
        val repo = requireNotNull(PerceptionEval.repoRoot())
        val manifest = File(repo, "eval/perception/synthetic/manifest.json")
        val backend = FakeDetectorBackend(
            // Single overlapping fake prediction won't improve recall over Heuristic (already 1.0 on synthetic)
            floatArrayOf(0f, 0.9f, 0f, 0f, 300f, 300f),
            rowCount = 1,
        )
        val learned = LearnedRegionDetector(
            modelStore = storeWithDetectorFiles(),
            backend = backend,
            flags = { PerceptionFeatureFlags(learnedDetectorEnabled = true) },
        )
        val cmp = PerceptionEval().compareProposers(manifest, learned)
        assertFalse(cmp.gatePassed)
        assertTrue(cmp.gateReason.startsWith("not enabled:"))
    }
}
