package ai.saarthi.companion.med

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RedFlagDetectorTest {

    private fun file(rel: String): File =
        listOf("src/$rel", "app/src/$rel").map(::File).first { it.exists() }

    private val detector = RedFlagDetector(RedFlagRules.parse(file("main/assets/companion/redflag_rules.json").readText(Charsets.UTF_8)))

    private fun lines(name: String): List<String> =
        file("test/resources/redflag/$name").readLines(Charsets.UTF_8).map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }

    @Test
    fun normalisesCaseApostrophesPunctuationAndHindiVariants() {
        assertEquals("i cant breathe", RedFlagRules.normalize("I CAN’T breathe!!"))
        assertEquals("i cant breathe", RedFlagRules.normalize("I cannot   breathe"))
        assertEquals(RedFlagRules.normalize("ज़हर साँस"), RedFlagRules.normalize("जहर सांस"))
    }

    @Test
    fun unlessPhrasesWin() {
        assertNull(detector.detect("no chest pain today"))
        assertNull(detector.detect("what a stroke of luck"))
        assertEquals("chest_pain", detector.detect("chest pain since an hour")?.ruleId)
    }

    @Test
    fun emptyOrBrokenRulesNeverCrash() {
        assertNull(RedFlagDetector(RedFlagRules.parse("{broken")).detect("I can't breathe"))
        assertNull(detector.detect(""))
    }

    /**
     * Regression eval over the labelled sets. False negatives (a positive missed) and false
     * positives (a benign line flagged) are counted and reported separately. Misses are not
     * allowed; known false positives are listed in the report and capped.
     */
    @Test
    fun positiveAndBenignSets() {
        val positives = lines("positive.txt").map { it.substringBefore('|') to it.substringAfter('|') }
        val benign = lines("benign.txt")
        assertTrue("need at least 30 positives, have ${positives.size}", positives.size >= 30)
        assertTrue("need at least 60 benign, have ${benign.size}", benign.size >= 60)

        val falseNegatives = positives.filter { (_, text) -> detector.detect(text) == null }
        val wrongRule = positives.filter { (id, text) -> detector.detect(text)?.let { it.ruleId != id } == true }
        val falsePositives = benign.mapNotNull { text -> detector.detect(text)?.let { text to it.ruleId } }

        val report = buildString {
            appendLine("red-flag eval: positives=${positives.size} benign=${benign.size}")
            appendLine("false negatives=${falseNegatives.size}")
            falseNegatives.forEach { appendLine("  FN [${it.first}] ${it.second}") }
            appendLine("false positives=${falsePositives.size}")
            falsePositives.forEach { appendLine("  FP [${it.second}] ${it.first}") }
            appendLine("caught by another rule=${wrongRule.size}")
            wrongRule.forEach { appendLine("  ~ [${it.first}] ${it.second}") }
        }
        File("build/redflag_eval").apply { mkdirs() }.resolve("report.txt").writeText(report, Charsets.UTF_8)
        println(report)

        assertEquals(report, 0, falseNegatives.size)
        assertTrue(report, falsePositives.size <= MAX_KNOWN_FALSE_POSITIVES)
    }

    private companion object {
        /** Past events and awareness talk ("I fainted once ten years ago") are accepted misfires: the dialog asks first. */
        const val MAX_KNOWN_FALSE_POSITIVES = 2
    }
}
