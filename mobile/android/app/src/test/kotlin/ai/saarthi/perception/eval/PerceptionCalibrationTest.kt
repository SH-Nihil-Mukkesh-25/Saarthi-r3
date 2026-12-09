package ai.saarthi.perception.eval

import ai.saarthi.net.model.TargetSpecDto
import ai.saarthi.perception.EvidenceFuser
import ai.saarthi.perception.OcrLine
import ai.saarthi.perception.PerceptionFixtures.obs
import ai.saarthi.perception.PerceptionThresholds
import ai.saarthi.perception.SyntheticFrames.box
import ai.saarthi.perception.VisualRegion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PerceptionCalibrationTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun bundledAssetThresholdsMatchDefaults() {
        val repo = requireNotNull(PerceptionEval.repoRoot())
        val asset = File(repo, "mobile/android/app/src/main/assets/${PerceptionThresholds.ASSET_NAME}")
        assertTrue("bundled perception_thresholds.json missing", asset.isFile)
        val parsed = PerceptionThresholds.fromJson(asset.readText(Charsets.UTF_8))
        assertEquals(PerceptionThresholds.DEFAULT, parsed)
        assertEquals(parsed, PerceptionThresholds.fromJson(parsed.toJson()))
    }

    @Test(expected = org.json.JSONException::class)
    fun malformedJsonThrowsInFromJsonWhileLoadFallsBackToDefault() {
        PerceptionThresholds.fromJson("not-json")
    }

    @Test
    fun reliabilityCurveAndEceAreAccurate() {
        val samples = listOf(
            PerceptionCalibration.CalibrationSample(0.85f, true, true, false, false, "en", "BUTTON"),
            PerceptionCalibration.CalibrationSample(0.85f, false, true, false, true, "ta", "BUTTON"),
            PerceptionCalibration.CalibrationSample(0.25f, false, true, false, true, "hi", "TEXT_FIELD"),
            PerceptionCalibration.CalibrationSample(0.0f, true, false, true, false, "en", "ICON"),
        )
        val curve = PerceptionCalibration.reliabilityCurve(samples, bins = 10)
        assertEquals(10, curve.size)
        val bin8 = curve[8] // [0.8, 0.9)
        assertEquals(2, bin8.count)
        assertEquals(0.85, bin8.meanConfidence, 1e-3)
        assertEquals(0.5, bin8.empiricalAccuracy, 1e-3)

        val ece = PerceptionCalibration.expectedCalibrationError(samples, bins = 10)
        // 3 resolved samples: bin8 has |0.5 - 0.85|*2/3, bin2 has |0 - 0.25|*1/3 -> 0.95 / 3 = 0.3167
        assertEquals((2.0 * 0.35 + 1.0 * 0.25) / 3.0, ece, 1e-3)
    }

    @Test
    fun sweepFindsThresholdEliminatingLowConfidenceFalseHighlightAndReportsSplits() {
        val o = obs()
        val goodTarget = box(100, 300, 400, 380)
        val goodFused = EvidenceFuser.fuse(
            o,
            emptyList(),
            listOf(OcrLine("Settings", box(120, 310, 380, 370), 0.96f)),
            listOf(VisualRegion(goodTarget, VisualRegion.Kind.BUTTON, 0.45f)),
        )
        val wrongBox = box(100, 800, 400, 880)
        val noisyFused = EvidenceFuser.fuse(
            o,
            emptyList(),
            listOf(OcrLine("Settings", box(120, 810, 380, 870), 0.78f)),
            listOf(VisualRegion(wrongBox, VisualRegion.Kind.BUTTON, 0.45f)),
        )

        val cases = listOf(
            PerceptionCalibration.SweepCase(
                spec = TargetSpecDto(labels = listOf("Settings")),
                fused = goodFused,
                expectedBoxPx = goodTarget,
                language = "en",
                controlType = "BUTTON",
            ),
            PerceptionCalibration.SweepCase(
                spec = TargetSpecDto(labels = listOf("Settings")),
                fused = noisyFused,
                expectedBoxPx = null,
                language = "ta",
                controlType = "ICON_BUTTON",
            ),
        )

        val report = PerceptionCalibration.sweepThresholds(cases, recallFloor = 1.0)
        assertTrue(report.proposedThresholds.resolveMin >= 0.65f)
        assertEquals(0.0, report.overall.falseHighlightRate, 1e-6)
        assertEquals(1.0, report.overall.groundingAccuracy, 1e-6)
        assertTrue("en" in report.byLanguage && "ta" in report.byLanguage)
        assertTrue("BUTTON" in report.byControlType && "ICON_BUTTON" in report.byControlType)
        assertTrue(report.toJson().has("ece"))
    }

    @Test
    fun writeProposedThresholdsRefusesInsideRepoAndWritesOutsideRepo() {
        val repo = requireNotNull(PerceptionEval.repoRoot())
        val illegalTarget = File(repo, "mobile/android/app/src/main/assets/${PerceptionThresholds.ASSET_NAME}")
        var threw = false
        try {
            PerceptionCalibration.writeProposedThresholds(illegalTarget, PerceptionThresholds.DEFAULT, repo)
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue("must refuse writing calibration output inside repo", threw)

        val privateOut = File(tmp.newFolder("private_cal"), PerceptionThresholds.ASSET_NAME)
        PerceptionCalibration.writeProposedThresholds(privateOut, PerceptionThresholds.DEFAULT.copy(resolveMin = 0.62f), repo)
        assertTrue(privateOut.isFile)
        assertFalse(PerceptionEval.isInside(privateOut, repo))
        assertEquals(0.62f, PerceptionThresholds.fromJson(privateOut.readText()).resolveMin, 1e-4f)
    }
}
