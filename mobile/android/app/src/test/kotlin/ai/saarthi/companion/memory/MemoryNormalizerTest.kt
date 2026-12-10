package ai.saarthi.companion.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryNormalizerTest {
    private fun n(s: String) = MemoryNormalizer.normalize(s)

    @Test
    fun sameNameMeetsAcrossScripts() {
        val table = listOf(
            listOf("Ravi", "ரவி", "रवि", "RAVI"),
            listOf("Meera", "மீரா", "मीरा"),
            listOf("Seetha", "சீதா", "सीता"),
            listOf("magan", "மகன்"),
            listOf("beta", "बेटा"),
            listOf("thambi", "தம்பி"),
            listOf("bhai", "भाई"),
            listOf("periya paiyan", "பெரிய பையன்"),
        )
        table.forEach { row ->
            val keys = row.map(::n).toSet()
            assertEquals("row $row gave $keys", 1, keys.size)
        }
    }

    @Test
    fun hindiDropsFinalInherentVowel() {
        assertEquals(n("Ram"), n("राम"))
    }

    @Test
    fun differentNamesStayDifferent() {
        assertNotEquals(n("Ravi"), n("Raju"))
        assertNotEquals(n("magan"), n("magal"))
        assertNotEquals(n("beta"), n("beti"))
    }

    @Test
    fun punctuationAndSpacesAreCleaned() {
        assertEquals("ravi", n("  Ravi! "))
        assertEquals(n("maganukku"), n("magan-ukku"))
    }

    @Test
    fun everyRelationHasWordsInAllThreeLanguages() {
        AliasSeeds.RELATIONS.forEach { relation ->
            val langs = AliasSeeds.forRelation(relation).map { it.second }.toSet()
            assertTrue("$relation lacks a language: $langs", langs.containsAll(listOf("en", "ta", "hi")))
            AliasSeeds.forRelation(relation).forEach { (alias, _) ->
                assertTrue("empty key for $alias", n(alias).isNotEmpty())
            }
        }
        assertTrue(AliasSeeds.forRelation("other").isEmpty())
        assertEquals("Ravi" to "any", AliasSeeds.aliasesFor("Ravi", "son").first())
    }
}
