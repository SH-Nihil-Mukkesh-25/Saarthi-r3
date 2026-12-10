package ai.saarthi.companion.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonResolverTest {
    private val store = MemoryStore(
        repo = InMemoryMemoryRepository(),
        consentOn = { true },
        aliasesFor = AliasSeeds::aliasesFor,
        normalize = MemoryNormalizer::normalize,
    )

    private fun people() = store.people()

    private fun withSon(phone: String? = "+919876543210") {
        store.upsertPerson("Ravi", "son", phone, EntitySource.FAMILY)
        store.upsertPerson("Meena", "daughter", "+919800000000", EntitySource.FAMILY)
    }

    @Test
    fun resolvesSonInThreeLanguages() {
        withSon()
        listOf(
            "call my son",
            "Call Ravi",
            "magan-ukku call pannu",
            "மகனுக்கு போன் பண்ணு",
            "बेटे को फोन करो",
            "ரவிக்கு கால் பண்ணு",
            "रवि को कॉल करो",
        ).forEach { utterance ->
            val r = PersonResolver.resolve(utterance, people())
            assertTrue("$utterance gave $r", r is Resolution.Resolved)
            r as Resolution.Resolved
            assertEquals("Ravi", r.person.name)
            assertEquals("+919876543210", r.phone)
            assertFalse(r.whatsapp)
        }
    }

    @Test
    fun whatsappCallIsFlagged() {
        withSon()
        val r = PersonResolver.resolve("WhatsApp call my daughter", people())
        assertTrue(r is Resolution.Resolved)
        assertEquals("Meena", (r as Resolution.Resolved).person.name)
        assertTrue(r.whatsapp)
    }

    @Test
    fun twoSonsAreAmbiguous() {
        withSon()
        store.upsertPerson("Kumar", "son", "+919811111111", EntitySource.FAMILY)
        val r = PersonResolver.resolve("call my son", people())
        assertTrue(r is Resolution.Ambiguous)
        r as Resolution.Ambiguous
        assertEquals(setOf("Ravi", "Kumar"), setOf(r.first.name, r.second.name))
    }

    @Test
    fun personWithoutNumberSaysSo() {
        withSon(phone = null)
        val r = PersonResolver.resolve("call my son", people())
        assertTrue(r is Resolution.NoNumber)
    }

    @Test
    fun nonCallsAndStrangersPassThrough() {
        withSon()
        assertNull(PersonResolver.resolve("how is my son", people()))
        assertNull(PersonResolver.resolve("call the doctor", people()))
        assertNull(PersonResolver.resolve("what is the weather", people()))
        assertNull(PersonResolver.resolve("call my son", emptyList()))
        assertFalse(PersonResolver.isCallRequest("tell me about Kalyani"))
    }
}
