package ai.saarthi.companion.memory

import ai.saarthi.companion.CompanionBridgeLogic
import ai.saarthi.companion.ConsentBackingStore
import ai.saarthi.companion.ConsentKey
import ai.saarthi.companion.ConsentStore
import ai.saarthi.companion.TemplateLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryBridgeTest {
    private class Mem : ConsentBackingStore {
        val v = mutableMapOf<String, String>()
        override fun read(key: String) = v[key]
        override fun write(key: String, value: String) { v[key] = value }
    }

    private val consent = ConsentStore(Mem(), clock = { 1L })
    private val dialed = mutableListOf<String>()
    private val store = MemoryStore(
        repo = InMemoryMemoryRepository(),
        consentOn = { consent.isOn(ConsentKey.MEMORY_SAVE) },
        aliasesFor = AliasSeeds::aliasesFor,
        normalize = MemoryNormalizer::normalize,
    )
    private val logic = CompanionBridgeLogic(
        consent,
        TemplateLines(emptyMap()),
        { _, _, _ -> },
        memory = MemoryBridge(store, dial = { dialed += it; true }, familyName = { "Ravi" }),
    )

    private fun memoryOn() =
        logic.handle("setConsent", mapOf("key" to "memory_save", "on" to true, "source" to "voice"))

    private fun save(name: String, relation: String?, phone: String?, source: String = "family") =
        logic.handle(
            "memory.savePerson",
            mapOf("name" to name, "relation" to relation, "phone" to phone, "source" to source),
        )

    @Test
    fun savingNeedsMemoryConsentAndAKnownSource() {
        assertNull(save("Ravi", "son", "9876543210"))
        memoryOn()
        assertTrue(save("Ravi", "son", "9876543210") is Long)
        assertNull(save("Ravi", "son", "9876543210", source = "server"))
    }

    @Test
    fun resolveReturnsNameAndNumberThenDialOnlyOpensDialer() {
        memoryOn()
        save("Ravi", "son", "+919876543210")
        @Suppress("UNCHECKED_CAST")
        val r = logic.handle("memory.resolve", mapOf("utterance" to "magan-ukku call pannu")) as Map<String, Any?>
        assertEquals("resolved", r["kind"])
        assertEquals("Ravi", r["name"])
        assertEquals("+919876543210", r["phone"])
        assertEquals(true, logic.handle("memory.dial", mapOf("phone" to r["phone"])))
        assertEquals(listOf("+919876543210"), dialed)
        assertEquals(false, logic.handle("memory.dial", mapOf("phone" to "tel:evil")))
        assertNull(logic.handle("memory.resolve", mapOf("utterance" to "what is the weather")))
    }

    @Test
    fun forgetThatDeletesNewestAndRevokeWipesAll() {
        memoryOn()
        save("Ravi", "son", null)
        save("Meena", "daughter", null)
        @Suppress("UNCHECKED_CAST")
        val last = logic.handle("memory.lastCreated", emptyMap()) as Map<String, Any?>
        assertEquals("Meena", last["name"])
        assertEquals(true, logic.handle("memory.forget", mapOf("id" to last["id"])))
        assertEquals(listOf("Ravi"), store.people().map { it.name })

        logic.handle("setConsent", mapOf("key" to "memory_save", "on" to false, "source" to "settings"))
        assertTrue(store.people().isEmpty())
        assertNull(logic.handle("memory.lastCreated", emptyMap()))
        assertFalse(consent.isOn(ConsentKey.MEMORY_SAVE))
    }

    @Test
    fun familyNumberAttachesToThePairedFamilyMemberOnlyWithConsent() {
        assertNull(logic.handle("memory.saveFamilyNumber", mapOf("phone" to "9876543210")))
        memoryOn()
        save("Ravi", "son", null)
        assertEquals("Ravi", logic.handle("memory.saveFamilyNumber", mapOf("phone" to "9876543210")))
        assertNull(logic.handle("memory.saveFamilyNumber", mapOf("phone" to "nope")))
        val ravi = store.people().single()
        assertEquals("9876543210", ravi.phone)
        assertEquals("son", ravi.relation)
    }

    @Test
    fun unknownMemoryMethodIsNotImplemented() {
        assertSame(CompanionBridgeLogic.NOT_IMPLEMENTED, logic.handle("memory.nope", emptyMap()))
    }

    @Test
    fun savesAndListsAPlaceOnlyWithMemoryOn() {
        val args = mapOf("type" to "place", "name" to "Temple", "attrs" to mapOf("address" to "Mylapore"), "source" to "senior_voice")
        assertNull(logic.handle("memory.saveItem", args))
        memoryOn()
        val id = logic.handle("memory.saveItem", args)
        assertTrue(id is Long)
        val place = (logic.handle("memory.items", mapOf("type" to "place")) as List<*>).single() as Map<*, *>
        assertEquals(id, place["id"])
        assertEquals("Temple", place["name"])
        assertEquals(mapOf("address" to "Mylapore"), place["attrs"])
        assertEquals(1, (logic.handle("memory.searchItems", mapOf("text" to "temple")) as List<*>).size)
    }

    @Test
    fun saveItemRefusesAnUnknownTypeOrSource() {
        memoryOn()
        assertNull(logic.handle("memory.saveItem", mapOf("type" to "person", "name" to "Ravi", "source" to "family")))
        assertNull(logic.handle("memory.saveItem", mapOf("type" to "place", "name" to "Temple", "source" to "server")))
    }
}
