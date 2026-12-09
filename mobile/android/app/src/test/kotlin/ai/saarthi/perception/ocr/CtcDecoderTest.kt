package ai.saarthi.perception.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CtcDecoderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val fixtureDict = listOf("S", "e", "t", "i", "n", "g", "s", "அ", "ம")

    @Test
    fun decodesRepeatsBlanksAndComputesMeanConfidence() {
        // "Settings" -> indices in fixtureDict (1-based): S=1, e=2, t=3, t=3 (blank=0 separates), i=4, n=5, g=6, s=7
        val pairs = floatArrayOf(
            0f, 0.99f,
            1f, 0.90f,
            1f, 0.80f, // repeated token collapsed
            2f, 0.92f,
            3f, 0.94f,
            0f, 0.99f, // blank separates double 't'
            3f, 0.96f,
            4f, 0.88f,
            5f, 0.90f,
            6f, 0.92f,
            7f, 0.95f,
        )
        val decoded = CtcDecoder.decodePairs(pairs, fixtureDict, minConfidence = 0.5f)
        assertNotNull(decoded)
        assertEquals("Settings", decoded!!.text)
        val expectedMean = (0.90f + 0.92f + 0.94f + 0.96f + 0.88f + 0.90f + 0.92f + 0.95f) / 8f
        assertEquals(expectedMean, decoded.confidence, 1e-4f)
    }

    @Test
    fun dropsLinesBelowMinConfidenceOrOnlyBlanks() {
        val low = floatArrayOf(1f, 0.45f, 2f, 0.48f)
        assertNull(CtcDecoder.decodePairs(low, fixtureDict, minConfidence = 0.5f))
        val blanks = floatArrayOf(0f, 0.99f, 0f, 0.99f)
        assertNull(CtcDecoder.decodePairs(blanks, fixtureDict))
    }

    @Test
    fun loadsDictionaryFileAndDecodesMatrix() {
        val dictFile = tmp.newFile("dict.txt").apply {
            writeText("அ\nம\n", Charsets.UTF_8)
        }
        val dict = CtcDecoder.loadDictionary(dictFile)
        assertEquals(listOf("அ", "ம"), dict)

        // 2 timesteps x 3 classes (blank, அ, ம)
        val probs = floatArrayOf(
            0.05f, 0.90f, 0.05f,
            0.05f, 0.10f, 0.85f,
        )
        val decoded = CtcDecoder.decodeMatrix(probs, timesteps = 2, vocabSize = 3, dictionary = dict)
        assertNotNull(decoded)
        assertEquals("அம", decoded!!.text)
        assertEquals(0.875f, decoded.confidence, 1e-4f)
    }
}
