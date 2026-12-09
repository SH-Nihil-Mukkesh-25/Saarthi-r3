package ai.saarthi.perception.eval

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
}
