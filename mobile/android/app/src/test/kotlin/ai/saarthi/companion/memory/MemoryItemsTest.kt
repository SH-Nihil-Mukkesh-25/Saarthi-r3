package ai.saarthi.companion.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Maga port C09/C10: places, routines and likes kept like people (consent, versions, forget). */
class MemoryItemsTest {
    private var consent = true
    private var now = 1_000L
    private val repo = InMemoryMemoryRepository()
    private val store = MemoryStore(
        repo = repo,
        consentOn = { consent },
        aliasesFor = AliasSeeds::aliasesFor,
        normalize = MemoryNormalizer::normalize,
        clock = { now },
    )

    @Test
    fun nothingIsSavedWhileConsentIsOff() {
        consent = false
        assertNull(store.upsertItem(EntityType.PLACE, "Temple", mapOf("address" to "Mylapore"), EntitySource.SENIOR_VOICE))
        assertTrue(store.items(EntityType.PLACE).isEmpty())
    }

    @Test
    fun savesAPlaceWithItsAddressAndFindsIt() {
        val id = store.upsertItem(EntityType.PLACE, "Kapaleeshwarar temple", mapOf("address" to "Mylapore"), EntitySource.SENIOR_VOICE)
        val place = store.items(EntityType.PLACE).single()
        assertEquals(id, place.id)
        assertEquals("Mylapore", place.attrs["address"])
        assertEquals(listOf(id), store.searchItems("temple").map { it.id })
        assertEquals(listOf(id), store.searchItems("mylapore").map { it.id })
    }

    @Test
    fun routineKeepsAValidTimeAndDropsABadOne() {
        store.upsertItem(EntityType.ROUTINE, "Morning walk", mapOf("time" to "06:30"), EntitySource.SENIOR_VOICE)
        store.upsertItem(EntityType.ROUTINE, "Evening prayer", mapOf("time" to "7 pm"), EntitySource.SENIOR_VOICE)
        val byName = store.items(EntityType.ROUTINE).associateBy { it.displayName }
        assertEquals("06:30", byName.getValue("Morning walk").attrs["time"])
        assertNull(byName.getValue("Evening prayer").attrs["time"])
    }

    @Test
    fun unknownTypesAndAttributesAreRefused() {
        assertNull(store.upsertItem(EntityType.PERSON, "Ravi", emptyMap(), EntitySource.FAMILY))
        assertNull(store.upsertItem("bank", "HDFC", emptyMap(), EntitySource.FAMILY))
        val id = store.upsertItem(EntityType.PREFERENCE, "Old Tamil songs", mapOf("phone" to "9876543210"), EntitySource.FAMILY)
        assertTrue(store.items(EntityType.PREFERENCE).single { it.id == id }.attrs.isEmpty())
    }

    @Test
    fun longDigitRunsNeverReachMemory() {
        assertNull(store.upsertItem(EntityType.PLACE, "Account 123456789", emptyMap(), EntitySource.SENIOR_VOICE))
        val id = store.upsertItem(EntityType.PLACE, "Bank", mapOf("address" to "A/c 1234567890"), EntitySource.SENIOR_VOICE)
        assertTrue(store.items(EntityType.PLACE).single { it.id == id }.attrs.isEmpty())
        // A short door number is fine.
        val home = store.upsertItem(EntityType.PLACE, "Home", mapOf("address" to "12 North Street"), EntitySource.SENIOR_VOICE)
        assertEquals("12 North Street", store.items(EntityType.PLACE).single { it.id == home }.attrs["address"])
    }

    @Test
    fun aChangeMakesANewVersionAndForgetRemovesBoth() {
        val first = store.upsertItem(EntityType.PLACE, "Clinic", mapOf("address" to "Adyar"), EntitySource.FAMILY)!!
        now = 2_000L
        val second = store.upsertItem(EntityType.PLACE, "clinic", mapOf("address" to "Besant Nagar"), EntitySource.FAMILY)!!
        assertNotEquals(first, second)
        assertEquals("Besant Nagar", store.items(EntityType.PLACE).single().attrs["address"])
        assertEquals(listOf(second), store.searchItems("besant").map { it.id })
        assertTrue(store.searchItems("adyar").isEmpty())
        assertTrue(store.forget(second))
        assertTrue(store.items(EntityType.PLACE).isEmpty())
        assertNull(repo.entity(first))
    }

    @Test
    fun forgetThatRemovesTheNewestItem() {
        store.upsertPerson("Ravi", "son", null, EntitySource.FAMILY)
        now = 2_000L
        val walk = store.upsertItem(EntityType.ROUTINE, "Morning walk", emptyMap(), EntitySource.SENIOR_VOICE)
        assertEquals(walk, store.lastCreated()?.id)
    }
}
