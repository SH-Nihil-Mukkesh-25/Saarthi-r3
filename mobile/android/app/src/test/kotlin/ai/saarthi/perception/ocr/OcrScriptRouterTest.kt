package ai.saarthi.perception.ocr

import ai.saarthi.perception.OcrScript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OcrScriptRouterTest {

    @Test
    fun languageMappingCoversTamilHindiEnglishAndMixed() {
        assertEquals(OcrScript.TAMIL, OcrScriptRouter.primaryScriptForLanguage("ta"))
        assertEquals(OcrScript.TAMIL, OcrScriptRouter.primaryScriptForLanguage("ta_mixed"))
        assertEquals(OcrScript.DEVANAGARI, OcrScriptRouter.primaryScriptForLanguage("hi"))
        assertEquals(OcrScript.DEVANAGARI, OcrScriptRouter.primaryScriptForLanguage("hi_mixed"))
        assertEquals(OcrScript.LATIN, OcrScriptRouter.primaryScriptForLanguage("en"))

        assertEquals(setOf(OcrScript.TAMIL, OcrScript.LATIN), OcrScriptRouter.scriptsForLanguage("ta"))
        assertEquals(setOf(OcrScript.DEVANAGARI, OcrScript.LATIN), OcrScriptRouter.scriptsForLanguage("hi"))
        assertEquals(setOf(OcrScript.LATIN), OcrScriptRouter.scriptsForLanguage("en"))
    }

    @Test
    fun lruKeepsAtMostTwoRecognizersAndEvictsOldest() {
        val evicted = mutableListOf<Pair<OcrScript, String>>()
        val router = OcrScriptRouter<String>(
            maxLoaded = 2,
            loader = { s -> "handle-${s.name}" },
            onEvict = { s, h -> evicted += s to h },
        )

        assertNull(router.getOrLoad(OcrScript.UNKNOWN))
        assertEquals("handle-LATIN", router.getOrLoad(OcrScript.LATIN))
        assertEquals("handle-TAMIL", router.getOrLoad(OcrScript.TAMIL))
        assertEquals(listOf(OcrScript.LATIN, OcrScript.TAMIL), router.loadedScripts())

        // Touch LATIN so TAMIL becomes LRU.
        assertEquals("handle-LATIN", router.getOrLoad(OcrScript.LATIN))
        assertEquals("handle-DEVANAGARI", router.getOrLoad(OcrScript.DEVANAGARI))

        assertEquals(listOf(OcrScript.TAMIL to "handle-TAMIL"), evicted)
        assertEquals(setOf(OcrScript.LATIN, OcrScript.DEVANAGARI), router.loadedScripts().toSet())

        router.releaseAll()
        assertEquals(emptyList<OcrScript>(), router.loadedScripts())
        assertEquals(3, evicted.size)
    }
}
