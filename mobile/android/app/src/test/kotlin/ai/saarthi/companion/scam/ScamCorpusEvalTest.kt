package ai.saarthi.companion.scam

import ai.saarthi.screen.Redactor
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * S4 harness: runs tier 1 over eval/scam/corpus_v1.jsonl and writes precision, recall and
 * false-positive counts per language and split to build/scam_eval/tier1_<split>.txt.
 * Split A is for tuning weights; split B is the reported number. Asserts structure only,
 * never a score bar (the owner sets the bar). JVM timings here are NOT phone latency.
 */
class ScamCorpusEvalTest {

    private data class Row(val id: String, val lang: String, val scam: Boolean, val split: String, val text: String)

    private val corpus: File = listOf(
        File("../../../eval/scam/corpus_v1.jsonl"),
        File("../../eval/scam/corpus_v1.jsonl"),
        File("eval/scam/corpus_v1.jsonl"),
    ).first { it.exists() }

    private fun load(): List<Row> = corpus.readLines(Charsets.UTF_8).filter { it.isNotBlank() }.map { line ->
        val o = JSONObject(line)
        Row(o.getString("id"), o.getString("lang"), o.getString("label") == "scam", o.getString("split"), o.getString("text"))
    }

    @Test
    fun corpusMeetsTheMinimumShape() {
        val rows = load()
        assertTrue("need >= 50 scam", rows.count { it.scam } >= 50)
        assertTrue("need >= 50 benign", rows.count { !it.scam } >= 50)
        listOf("en", "ta", "hi").forEach { lang ->
            assertTrue("$lang scam rows", rows.any { it.lang == lang && it.scam })
            assertTrue("$lang benign rows", rows.any { it.lang == lang && !it.scam })
        }
        assertTrue(rows.all { it.split == "A" || it.split == "B" })
        assertTrue("ids unique", rows.map { it.id }.toSet().size == rows.size)
    }

    @Test
    fun reportTier1MetricsPerLanguageAndSplit() {
        val rows = load()
        val outDir = File("build/scam_eval").apply { mkdirs() }
        for (split in listOf("A", "B")) {
            val sb = StringBuilder("tier-1 ScamRuleEngine on corpus_v1 split $split (JVM; not phone latency)\n")
            sb.append("lang | n_scam | n_benign | precision(SCAM) | recall(SCAM) | FP(SCAM) | recall(SCAM+UNSURE) | FP(SCAM+UNSURE)\n")
            for (lang in listOf("en", "ta", "hi", "all")) {
                val sub = rows.filter { it.split == split && (lang == "all" || it.lang == lang) }
                val verdicts = sub.map { it to ScamRuleEngine.assess(Redactor.redactForCompanion(it.text)).verdict }
                fun stats(flagged: (Tier1Verdict) -> Boolean): Triple<Int, Int, Int> {
                    val tp = verdicts.count { (r, v) -> r.scam && flagged(v) }
                    val fp = verdicts.count { (r, v) -> !r.scam && flagged(v) }
                    val fn = verdicts.count { (r, v) -> r.scam && !flagged(v) }
                    return Triple(tp, fp, fn)
                }
                val (tp, fp, fn) = stats { it == Tier1Verdict.SCAM }
                val (tp2, fp2, fn2) = stats { it != Tier1Verdict.PASS }
                val precision = if (tp + fp == 0) "n/a" else "%.2f".format(tp.toDouble() / (tp + fp))
                val recall = if (tp + fn == 0) "n/a" else "%.2f".format(tp.toDouble() / (tp + fn))
                val recall2 = if (tp2 + fn2 == 0) "n/a" else "%.2f".format(tp2.toDouble() / (tp2 + fn2))
                sb.append("$lang | ${sub.count { it.scam }} | ${sub.count { !it.scam }} | $precision | $recall | $fp | $recall2 | $fp2\n")
            }
            val missed = rows.filter { it.split == split && it.scam }
                .filter { ScamRuleEngine.assess(Redactor.redactForCompanion(it.text)).verdict == Tier1Verdict.PASS }
                .map { it.id }
            val falsePos = rows.filter { it.split == split && !it.scam }
                .filter { ScamRuleEngine.assess(Redactor.redactForCompanion(it.text)).verdict != Tier1Verdict.PASS }
                .map { it.id }
            sb.append("missed scams (PASS): $missed\nbenign flagged (SCAM or UNSURE): $falsePos\n")

            val texts = rows.map { Redactor.redactForCompanion(it.text) }
            repeat(3) { texts.forEach { t -> ScamRuleEngine.assess(t) } } // JIT warm-up
            val nanos = texts.map { t -> System.nanoTime().let { s -> ScamRuleEngine.assess(t); System.nanoTime() - s } }.sorted()
            sb.append("JVM per-message assess: p50=%.3f ms p95=%.3f ms (dev machine, NOT the Redmi)\n".format(
                nanos[nanos.size / 2] / 1e6, nanos[(nanos.size * 95) / 100] / 1e6,
            ))
            File(outDir, "tier1_$split.txt").writeText(sb.toString())
            println(sb)
        }
    }
}
