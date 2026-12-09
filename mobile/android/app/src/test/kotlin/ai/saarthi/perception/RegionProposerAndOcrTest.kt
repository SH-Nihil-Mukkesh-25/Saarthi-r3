package ai.saarthi.perception

import ai.saarthi.perception.PerceptionFixtures.obs
import ai.saarthi.perception.SyntheticFrames.BUTTON
import ai.saarthi.perception.SyntheticFrames.HAMBURGER
import ai.saarthi.perception.SyntheticFrames.ICON
import ai.saarthi.perception.SyntheticFrames.box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** SYNTHETIC fixtures only. */
class RegionProposerAndOcrTest {
    private val o = obs(w = 540, h = 1200)
    private val proposer = HeuristicRegionProposer()

    private fun List<VisualRegion>.near(target: ai.saarthi.overlay.CardPlacement.RectF) =
        filter { BoxMath.iou(it.boxPx, target) >= 0.6f }

    @Test
    fun findsIconHamburgerAndButtonWithoutAccessibility() {
        val regions = proposer.propose(SyntheticFrames.screen().frame(o))
        val icon = regions.near(ICON)
        val menu = regions.near(HAMBURGER)
        val button = regions.near(BUTTON)
        assertEquals(1, icon.size)
        assertEquals(VisualRegion.Kind.ICON, icon[0].kind)
        assertEquals("three separate bars merge into one control", 1, menu.size)
        assertEquals(VisualRegion.Kind.ICON, menu[0].kind)
        assertEquals(1, button.size)
        assertEquals(VisualRegion.Kind.BUTTON, button[0].kind)
    }

    @Test
    fun rejectsLargePanelsAndTinyNoise() {
        val regions = proposer.propose(SyntheticFrames.screen().frame(o))
        assertTrue("panel must not be a control", regions.none { BoxMath.iou(it.boxPx, box(20, 150, 520, 450)) > 0.3f })
        assertTrue("3 px dot must not be a control", regions.none { BoxMath.containment(box(300, 900, 303, 903), it.boxPx) > 0f })
        assertEquals(3, regions.size)
        assertTrue(regions.all { it.score in 0f..0.5f })
    }

    @Test
    fun textRegionsAreLeftToOcr() {
        val regions = proposer.propose(SyntheticFrames.screen().frame(o), textBoxes = listOf(box(110, 690, 430, 770)))
        assertTrue(regions.near(BUTTON).isEmpty())
    }

    @Test
    fun deterministicAndCapped() {
        val f = SyntheticFrames.screen().frame(o)
        assertEquals(proposer.propose(f), proposer.propose(f))
        assertEquals(1, HeuristicRegionProposer(maxProposals = 1).propose(f).size)
    }

    @Test
    fun invalidOrBlankFramesGiveNothing() {
        assertTrue(proposer.propose(PixelFrame(10, 10, IntArray(5), o)).isEmpty())
        assertTrue(proposer.propose(PixelFrame(0, 0, IntArray(0), o)).isEmpty())
        assertTrue(proposer.propose(SyntheticFrames.Canvas(540, 1200).frame(o)).isEmpty())
    }

    @Test
    fun scriptDetectionCoversTamilHindiEnglishAndMixed() {
        assertEquals(OcrScript.TAMIL, ScriptDetector.detect("அமைப்புகள்"))
        assertEquals(OcrScript.DEVANAGARI, ScriptDetector.detect("सेटिंग्स"))
        assertEquals(OcrScript.LATIN, ScriptDetector.detect("Settings"))
        assertEquals(OcrScript.TAMIL, ScriptDetector.detect("WhatsApp அமைப்புகள்"))
        assertEquals(OcrScript.DEVANAGARI, ScriptDetector.detect("Wi-Fi चालू करें"))
        assertEquals(OcrScript.UNKNOWN, ScriptDetector.detect("12:30 ✓"))
        assertEquals(setOf(OcrScript.TAMIL, OcrScript.LATIN), ScriptDetector.scriptsIn(listOf("தேடல்", "Search", "123")))
    }

    @Test
    fun mockEngineFiltersScriptsAndReportsFailures() {
        val f = SyntheticFrames.screen().frame(o)
        val lines = listOf(
            OcrLine("அமைப்புகள்", box(10, 10, 200, 40), 0.9f),
            OcrLine("सेटिंग्स", box(10, 50, 200, 80), 0.9f),
            OcrLine("Settings", box(10, 90, 200, 120), 0.9f),
        )
        val ok = MockOcrEngine(lines).recognize(f, setOf(OcrScript.TAMIL)) as OcrResult.Success
        assertEquals(listOf("அமைப்புகள்"), ok.lines.map { it.text })
        val noTamil = MockOcrEngine(lines, supported = setOf(OcrScript.LATIN, OcrScript.DEVANAGARI))
        assertEquals(2, (noTamil.recognize(f, emptySet()) as OcrResult.Success).lines.size)
        assertEquals(
            OcrResult.Failure(OcrFailure.MODEL_LOAD_FAILED, "mock-ocr"),
            MockOcrEngine(failure = OcrFailure.MODEL_LOAD_FAILED).recognize(f, emptySet()),
        )
        assertEquals(
            OcrResult.Failure(OcrFailure.INVALID_INPUT, "mock-ocr"),
            MockOcrEngine(lines).recognize(PixelFrame(2, 2, IntArray(1), o), emptySet()),
        )
    }
}
