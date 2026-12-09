package ai.saarthi.perception.eval

import ai.saarthi.overlay.CardPlacement
import ai.saarthi.perception.HeuristicRegionProposer
import ai.saarthi.perception.PerceptionFixtures
import ai.saarthi.perception.PixelFrame
import ai.saarthi.perception.RegionProposer
import ai.saarthi.perception.SyntheticFrames
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Visual intelligence Phase 5b — evaluation harness over a manifest (format: `eval/perception/README.md`).
 *
 * Runs the production [RegionProposer] on the JVM. OCR is not run (no verified engine exists), matching
 * today's phone behaviour. Grounding needs accessibility snapshots, which the manifest does not carry yet,
 * so it is reported as NOT MEASURED. JVM timings are not phone latency.
 */
class PerceptionEval(
    private val proposer: RegionProposer = HeuristicRegionProposer(),
    private val iouThreshold: Float = PerceptionMetrics.DEFAULT_IOU,
) {

    data class Control(val id: String, val box: CardPlacement.RectF, val kind: String, val a11yNode: Boolean)

    data class Item(
        val id: String,
        val source: String,
        val image: String?,
        val generator: String?,
        val width: Int,
        val height: Int,
        val controls: List<Control>,
    )

    data class Manifest(val datasetId: String, val items: List<Item>)

    data class ItemResult(
        val id: String,
        val source: String,
        val proposals: Int,
        val counts: PerceptionMetrics.Counts,
        val detectorMs: Double?,
        val error: String?,
        val controls: List<Control>,
        val matched: Set<Int>,
    )

    data class Report(val datasetId: String, val results: List<ItemResult>) {
        val errors: List<ItemResult> get() = results.filter { it.error != null }
        val total: PerceptionMetrics.Counts get() = results.fold(PerceptionMetrics.Counts.ZERO) { acc, r -> acc + r.counts }
    }

    data class ProposerComparison(
        val datasetId: String,
        val baselineOverall: PerceptionMetrics.Counts,
        val learnedOverall: PerceptionMetrics.Counts,
        val perClassLearned: Map<String, PerceptionMetrics.Counts>,
        val baselineFalsePositives: Int,
        val learnedFalsePositives: Int,
        val baselineMeanMs: Double?,
        val learnedMeanMs: Double?,
        val gatePassed: Boolean,
        val gateReason: String,
    )

    fun compareProposers(
        manifestFile: File,
        learned: RegionProposer,
        baseline: RegionProposer = proposer,
    ): ProposerComparison {
        val baseDir = manifestFile.absoluteFile.parentFile
        val manifest = parse(JSONObject(manifestFile.readText(Charsets.UTF_8)))
        var baseTotal = PerceptionMetrics.Counts.ZERO
        var learnedTotal = PerceptionMetrics.Counts.ZERO
        val perClass = HashMap<String, PerceptionMetrics.Counts>()
        val baseTimes = ArrayList<Double>()
        val learnedTimes = ArrayList<Double>()

        for (item in manifest.items) {
            val frame = runCatching { loadFrame(item, baseDir) }.getOrNull() ?: continue
            if (frame.width != item.width || frame.height != item.height) continue

            val t0 = System.nanoTime()
            val baseRegs = baseline.propose(frame, emptyList())
            baseTimes += (System.nanoTime() - t0) / 1e6

            val t1 = System.nanoTime()
            val learnedRegs = learned.propose(frame, emptyList())
            learnedTimes += (System.nanoTime() - t1) / 1e6

            val truthBoxes = item.controls.map { it.box }
            baseTotal += PerceptionMetrics.matchBoxes(baseRegs.map { it.boxPx }, truthBoxes, iouThreshold).counts
            learnedTotal += PerceptionMetrics.matchBoxes(learnedRegs.map { it.boxPx }, truthBoxes, iouThreshold).counts

            val kinds = (item.controls.map { it.kind } + learnedRegs.map { it.kind.name }).distinct()
            for (k in kinds) {
                val predK = learnedRegs.filter { it.kind.name == k }.map { it.boxPx }
                val truthK = item.controls.filter { it.kind == k }.map { it.box }
                perClass[k] = (perClass[k] ?: PerceptionMetrics.Counts.ZERO) +
                    PerceptionMetrics.matchBoxes(predK, truthK, iouThreshold).counts
            }
        }

        val baseRecall = baseTotal.recall ?: 0.0
        val learnedRecall = learnedTotal.recall ?: 0.0
        val recallImproved = learnedRecall > baseRecall
        val fpDidNotIncrease = learnedTotal.fp <= baseTotal.fp
        val gatePassed = recallImproved && fpDidNotIncrease
        val gateReason = when {
            manifest.items.isEmpty() -> "not enabled: no evidence"
            gatePassed -> "recall improved without FP increase"
            !recallImproved -> "not enabled: recall did not improve ($learnedRecall <= $baseRecall)"
            else -> "not enabled: false positives increased (${learnedTotal.fp} > ${baseTotal.fp})"
        }
        return ProposerComparison(
            datasetId = manifest.datasetId,
            baselineOverall = baseTotal,
            learnedOverall = learnedTotal,
            perClassLearned = perClass.toSortedMap(),
            baselineFalsePositives = baseTotal.fp,
            learnedFalsePositives = learnedTotal.fp,
            baselineMeanMs = baseTimes.takeIf { it.isNotEmpty() }?.average(),
            learnedMeanMs = learnedTimes.takeIf { it.isNotEmpty() }?.average(),
            gatePassed = gatePassed,
            gateReason = gateReason,
        )
    }

    fun run(manifestFile: File): Report {
        val manifest = parse(JSONObject(manifestFile.readText(Charsets.UTF_8)))
        return Report(manifest.datasetId, manifest.items.map { runItem(it, manifestFile.absoluteFile.parentFile) })
    }

    private fun runItem(item: Item, baseDir: File?): ItemResult {
        val frame = try {
            loadFrame(item, baseDir)
        } catch (e: Exception) {
            return failed(item, "frame not loaded: ${e.javaClass.simpleName}")
        }
        if (frame.width != item.width || frame.height != item.height) {
            return failed(item, "image is ${frame.width}x${frame.height}, manifest says ${item.width}x${item.height}")
        }
        val t0 = System.nanoTime()
        val regions = proposer.propose(frame, emptyList())
        val ms = (System.nanoTime() - t0) / 1e6
        val match = PerceptionMetrics.matchBoxes(regions.map { it.boxPx }, item.controls.map { it.box }, iouThreshold)
        return ItemResult(item.id, item.source, regions.size, match.counts, ms, null, item.controls, match.truthMatched)
    }

    private fun failed(item: Item, why: String) =
        ItemResult(item.id, item.source, 0, PerceptionMetrics.Counts.ZERO, null, why, item.controls, emptySet())

    private fun loadFrame(item: Item, baseDir: File?): PixelFrame {
        val obs = PerceptionFixtures.obs(w = item.width, h = item.height)
        if (item.source == "SYNTHETIC") {
            val canvas = when (item.generator) {
                "SyntheticFrames.screen" -> SyntheticFrames.screen()
                "SyntheticFrames.blank" -> SyntheticFrames.Canvas(item.width, item.height)
                else -> throw IllegalArgumentException("unknown generator")
            }
            return canvas.frame(obs)
        }
        val raw = File(requireNotNull(item.image) { "no image" })
        val path = if (raw.isAbsolute) raw else File(baseDir, raw.path)
        val img = PngImages.read(path)
        return PixelFrame(img.width, img.height, img.pixels, obs.copy(displayWidthPx = img.width, displayHeightPx = img.height))
    }

    fun toJson(report: Report): JSONObject {
        val ok = report.results.filter { it.error == null }
        val times = ok.mapNotNull { it.detectorMs }
        return JSONObject()
            .put("dataset_id", report.datasetId)
            .put("origin", "JVM unit test; detector=${proposer.id}; ocr=none; no device")
            .put("iou_threshold", iouThreshold.toDouble())
            .put("items", report.results.size)
            .put("items_failed", report.errors.size)
            .put("items_by_source", JSONObject(report.results.groupingBy { it.source }.eachCount()))
            .put(
                "region",
                JSONObject()
                    .put("overall", countsJson(report.total))
                    .put("recall_by_kind", recallBy(ok) { it.kind })
                    .put("recall_by_a11y_node", recallBy(ok) { if (it.a11yNode) "with_node" else "without_node" }),
            )
            .put(
                "detector_ms_jvm",
                JSONObject()
                    .put("n", times.size)
                    .put("p50", PerceptionMetrics.percentile(times, 50.0) ?: JSONObject.NULL)
                    .put("p95", PerceptionMetrics.percentile(times, 95.0) ?: JSONObject.NULL),
            )
            .put("ocr_cer_wer", "NOT MEASURED (no OCR engine)")
            .put("grounding", "NOT MEASURED (manifest carries no accessibility snapshot)")
            .put("per_item", JSONArray(report.results.map(::itemJson)))
    }

    private fun countsJson(c: PerceptionMetrics.Counts) = JSONObject()
        .put("tp", c.tp).put("fp", c.fp).put("fn", c.fn)
        .put("precision", c.precision ?: JSONObject.NULL)
        .put("recall", c.recall ?: JSONObject.NULL)

    private fun recallBy(results: List<ItemResult>, key: (Control) -> String): JSONObject {
        val truth = HashMap<String, Int>()
        val hit = HashMap<String, Int>()
        for (r in results) {
            for ((i, c) in r.controls.withIndex()) {
                val k = key(c)
                truth[k] = (truth[k] ?: 0) + 1
                if (i in r.matched) hit[k] = (hit[k] ?: 0) + 1
            }
        }
        val out = JSONObject()
        for ((k, n) in truth.toSortedMap()) {
            val m = hit[k] ?: 0
            out.put(k, JSONObject().put("truth", n).put("matched", m).put("recall", m.toDouble() / n))
        }
        return out
    }

    private fun itemJson(r: ItemResult) = JSONObject()
        .put("id", r.id)
        .put("source", r.source)
        .put("proposals", r.proposals)
        .put("counts", countsJson(r.counts))
        .put("detector_ms_jvm", r.detectorMs ?: JSONObject.NULL)
        .put("error", r.error ?: JSONObject.NULL)

    companion object {
        const val ENV_DATASET_DIR = "SAARTHI_PERCEPTION_EVAL_DIR"
        const val MANIFEST = "manifest.json"
        const val METRICS = "metrics.json"

        fun parse(root: JSONObject): Manifest {
            val items = root.getJSONArray("items")
            return Manifest(root.getString("dataset_id"), (0 until items.length()).map { parseItem(items.getJSONObject(it)) })
        }

        private fun parseItem(o: JSONObject): Item {
            val cs = o.optJSONArray("controls") ?: JSONArray()
            return Item(
                id = o.getString("id"),
                source = o.getString("source"),
                image = if (o.isNull("image")) null else o.getString("image"),
                generator = if (o.isNull("generator")) null else o.getString("generator"),
                width = o.getInt("width"),
                height = o.getInt("height"),
                controls = (0 until cs.length()).map { i -> parseControl(cs.getJSONObject(i)) },
            )
        }

        private fun parseControl(c: JSONObject): Control {
            val b = c.getJSONArray("box")
            return Control(
                id = c.getString("id"),
                box = CardPlacement.RectF(
                    b.getDouble(0).toFloat(), b.getDouble(1).toFloat(),
                    b.getDouble(2).toFloat(), b.getDouble(3).toFloat(),
                ),
                kind = c.getString("kind"),
                a11yNode = c.getBoolean("a11y_node"),
            )
        }

        /** The checkout root: nearest ancestor of [start] holding `.git`. */
        fun repoRoot(start: File = File(".").canonicalFile): File? =
            generateSequence(start) { it.parentFile }.firstOrNull { File(it, ".git").exists() }

        fun isInside(path: File, root: File): Boolean =
            path.canonicalFile.toPath().startsWith(root.canonicalFile.toPath())
    }
}
