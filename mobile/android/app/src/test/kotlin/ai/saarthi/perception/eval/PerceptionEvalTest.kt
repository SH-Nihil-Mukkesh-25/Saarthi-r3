package ai.saarthi.perception.eval

import ai.saarthi.perception.MockOcrEngine
import ai.saarthi.perception.OcrLine
import ai.saarthi.perception.OcrScript
import ai.saarthi.perception.SyntheticFrames
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Visual intelligence Phase 5b — perception evaluation harness.
 *
 * [genuineDatasetFromEnvironment] runs only when SAARTHI_PERCEPTION_EVAL_DIR names a private folder outside
 * the repository; it writes metrics.json there. The other tests use SYNTHETIC frames: they prove the harness
 * wiring, they are not accuracy evidence.
 */
class PerceptionEvalTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val repo: File = requireNotNull(PerceptionEval.repoRoot()) { "tests must run inside the checkout" }
    private val syntheticManifest = File(repo, "eval/perception/synthetic/manifest.json")

    @Test
    fun genuineDatasetFromEnvironment() {
        val dirName = System.getenv(PerceptionEval.ENV_DATASET_DIR)
        assumeTrue("${PerceptionEval.ENV_DATASET_DIR} not set: genuine evaluation skipped", !dirName.isNullOrBlank())
        val dir = File(dirName!!)
        assertFalse("dataset folder must be outside the repository", PerceptionEval.isInside(dir, repo))
        val eval = PerceptionEval()
        val report = eval.run(File(dir, PerceptionEval.MANIFEST))
        File(dir, PerceptionEval.METRICS).writeText(eval.toJson(report).toString(2), Charsets.UTF_8)
        assertTrue("items failed to load: ${report.errors.map { it.id to it.error }}", report.errors.isEmpty())
    }

    @Test
    fun syntheticManifestRunsEndToEnd() {
        val report = PerceptionEval().run(syntheticManifest)
        assertEquals(2, report.results.size)
        assertTrue(report.errors.isEmpty())
        val screen = report.results.single { it.id == "syn-screen-1" }
        assertEquals("harness wiring: the 3 drawn controls are matched", PerceptionMetrics.Counts(3, 0, 0), screen.counts)
        val blank = report.results.single { it.id == "syn-blank-1" }
        assertEquals(PerceptionMetrics.Counts.ZERO, blank.counts)
    }

    @Test
    fun metricsJsonIsCompleteAndHonest() {
        val eval = PerceptionEval()
        val json = JSONObject(eval.toJson(eval.run(syntheticManifest)).toString())
        assertEquals("synthetic-harness-v1", json.getString("dataset_id"))
        assertEquals(2, json.getJSONObject("items_by_source").getInt("SYNTHETIC"))
        val region = json.getJSONObject("region")
        assertEquals(1.0, region.getJSONObject("overall").getDouble("recall"), 0.0)
        assertEquals(3, region.getJSONObject("recall_by_a11y_node").getJSONObject("without_node").getInt("truth"))
        assertTrue(json.getString("ocr_cer_wer").startsWith("NOT MEASURED"))
        assertTrue(json.getString("grounding").startsWith("NOT MEASURED"))
        assertTrue(json.getString("origin").contains("no device"))
        assertEquals(2, json.getJSONObject("detector_ms_jvm").getInt("n"))
    }

    @Test
    fun genuinePngIsLoadedAndSizeMismatchIsReported() {
        val dir = tmp.newFolder("private")
        val px = IntArray(540 * 1200) { 0xFFFFFFFF.toInt() }
        for (y in 700 until 760) for (x in 120 until 420) px[y * 540 + x] = 0xFF202020.toInt()
        PngImages.write(File(dir, "a.png"), 540, 1200, px)
        File(dir, "manifest.json").writeText(
            """
            {"schema_version":1,"dataset_id":"tmp","items":[
             {"id":"g1","source":"GENUINE","image":"a.png","width":540,"height":1200,"languages":["en"],
              "controls":[{"id":"b","box":[120,700,420,760],"kind":"BUTTON","a11y_node":true,"label":null}]},
             {"id":"g2","source":"GENUINE","image":"a.png","width":1080,"height":2400,"languages":["en"],"controls":[]},
             {"id":"g3","source":"GENUINE","image":"missing.png","width":540,"height":1200,"languages":["en"],"controls":[]}
            ]}
            """.trimIndent(),
        )
        val report = PerceptionEval().run(File(dir, "manifest.json"))
        assertEquals(PerceptionMetrics.Counts(1, 0, 0), report.results.single { it.id == "g1" }.counts)
        assertNotNull(report.results.single { it.id == "g2" }.error)
        assertNotNull(report.results.single { it.id == "g3" }.error)
        assertEquals(2, report.errors.size)
    }

    @Test
    fun repositoryFoldersAreRecognisedAsInside() {
        assertTrue(PerceptionEval.isInside(File(repo, "eval/perception"), repo))
        assertFalse(PerceptionEval.isInside(tmp.root, repo))
    }

    @Test
    fun ocrCerWerTimingsAndCoordinatorGroundingFrom5cSnapshot() {
        val dir = tmp.newFolder("eval_p7")
        val px = IntArray(540 * 1200) { 0xFFFFFFFF.toInt() }
        for (y in 700 until 760) for (x in 120 until 420) px[y * 540 + x] = 0xFF202020.toInt()
        PngImages.write(File(dir, "screen.png"), 540, 1200, px)

        // Stored redacted 5c .snapshot.json carrying an unlabelled clickable node over the button,
        // so Level 1 Accessibility abstains and Level 2 OCR+Visual Coordinator resolves it.
        File(dir, "screen.snapshot.json").writeText(
            JSONObject()
                .put("format", "saarthi.perception_capture.v1")
                .put(
                    "snapshot",
                    JSONObject()
                        .put("snapshot_id", 1L)
                        .put("package", "com.example.settings")
                        .put("ime", false)
                        .put("windows", JSONArray())
                        .put(
                            "nodes",
                            JSONArray().put(
                                JSONObject()
                                    .put("id", "n1")
                                    .put("role", "button")
                                    .put("bounds", JSONArray(listOf(120.0 / 540.0, 700.0 / 1200.0, 420.0 / 540.0, 760.0 / 1200.0)))
                                    .put("clickable", true)
                                    .put("enabled", true)
                                    .put("scrollable", false)
                                    .put("window", "APPLICATION"),
                            ),
                        ),
                )
                .toString(2),
            Charsets.UTF_8,
        )

        File(dir, "manifest.json").writeText(
            """
            {"schema_version":1,"dataset_id":"p7-syn","items":[
              {"id":"s1","source":"GENUINE","image":"screen.png","snapshot":"screen.snapshot.json",
               "width":540,"height":1200,"languages":["en"],
               "text_lines":[
                 {"text":"Wi-Fi","box":[140,705,400,755],"script":"latin"},
                 {"text":"அமைப்புகள்","box":[140,100,400,150],"script":"tamil"}
               ],
               "controls":[
                 {"id":"wifi_btn","box":[120,700,420,760],"kind":"BUTTON","a11y_node":true,"label":null}
               ],
               "target":{"label":"Wi-Fi","control_id":"wifi_btn"}}
            ]}
            """.trimIndent(),
            Charsets.UTF_8,
        )

        val ocr = MockOcrEngine(
            lines = listOf(
                OcrLine("Wi-Fi", SyntheticFrames.box(140, 705, 400, 755), 0.96f, OcrScript.LATIN),
                OcrLine("அமைப்புகள்", SyntheticFrames.box(140, 100, 400, 150), 0.94f, OcrScript.TAMIL),
            ),
        )
        val eval = PerceptionEval(ocr = ocr)
        val report = eval.run(File(dir, "manifest.json"))
        val json = eval.toJson(report)

        val ocrMetrics = json.getJSONObject("ocr_cer_wer")
        assertEquals(0.0, ocrMetrics.getJSONObject("latin").getDouble("cer"), 1e-6)
        assertEquals(0.0, ocrMetrics.getJSONObject("tamil").getDouble("cer"), 1e-6)
        assertEquals(1, json.getJSONObject("ocr_ms_jvm").getInt("n"))

        val grounding = json.getJSONObject("grounding")
        assertEquals(1, grounding.getInt("n"))
        assertEquals(1.0, grounding.getDouble("accuracy"), 1e-6)
        assertEquals(0.0, grounding.getDouble("false_highlight_rate"), 1e-6)
    }
}
