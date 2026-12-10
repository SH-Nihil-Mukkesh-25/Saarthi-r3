package ai.saarthi.companion.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryStoreTest {
    private var consent = true
    private val repo = InMemoryMemoryRepository()
    private val store = MemoryStore(
        repo = repo,
        consentOn = { consent },
        aliasesFor = AliasSeeds::aliasesFor,
        normalize = MemoryNormalizer::normalize,
        clock = { 1_000L },
    )

    @Test
    fun nothingIsSavedWhileMemoryConsentIsOff() {
        consent = false
        assertNull(store.upsertPerson("Ravi", "son", "+919876543210", EntitySource.FAMILY))
        assertTrue(store.people().isEmpty())
        assertEquals(0, repo.logCount())
    }

    @Test
    fun savesPersonWithRelationAliasesAndNumber() {
        val id = store.upsertPerson("Ravi", "son", "+91 98765 43210", EntitySource.FAMILY)
        val person = store.people().single()
        assertEquals(id, person.entity.id)
        assertEquals("+919876543210", person.phone)
        assertEquals("son", person.relation)
        val keys = person.aliases.map { it.normalized }
        assertTrue(MemoryNormalizer.normalize("Ravi") in keys)
        assertTrue(MemoryNormalizer.normalize("மகன்") in keys)
        assertTrue(MemoryNormalizer.normalize("बेटा") in keys)
    }

    @Test
    fun updateKeepsNumberWhenNoneGiven() {
        val first = store.upsertPerson("Ravi", "son", "9876543210", EntitySource.FAMILY)
        val second = store.upsertPerson("Ravi", "son", null, EntitySource.FAMILY)
        assertEquals(first, second)
        assertEquals("9876543210", store.people().single().phone)
    }

    @Test
    fun numberUpdateWithoutRelationKeepsRelationAliases() {
        store.upsertPerson("Ravi", "son", null, EntitySource.FAMILY)
        store.upsertPerson("Ravi", null, "+919876543210", EntitySource.FAMILY)
        val person = store.people().single()
        assertEquals("son", person.relation)
        assertEquals("+919876543210", person.phone)
        val keys = person.aliases.map { it.normalized }
        assertTrue(MemoryNormalizer.normalize("my son") in keys)
        assertTrue(MemoryNormalizer.normalize("magan") in keys)
    }

    @Test
    fun refusesMalformedNumbers() {
        assertNull(MemoryStore.cleanPhone("call me maybe"))
        assertNull(MemoryStore.cleanPhone("12"))
        assertEquals("+919876543210", MemoryStore.cleanPhone("+91-98765-43210"))
        store.upsertPerson("Ravi", "son", "not a number", EntitySource.FAMILY)
        assertNull(store.people().single().phone)
    }

    @Test
    fun forgetThatRemovesTheNewestFact() {
        store.upsertPerson("Ravi", "son", null, EntitySource.FAMILY)
        val newest = store.upsertPerson("Meena", "daughter", null, EntitySource.SENIOR_VOICE)
        val last = store.lastCreated()
        assertNotNull(last)
        assertEquals(newest, last!!.id)
        assertTrue(store.forget(last.id))
        assertEquals(listOf("Ravi"), store.people().map { it.name })
        assertTrue(repo.aliases().none { it.entityId == newest })
        assertFalse(store.forget(last.id))
    }

    @Test
    fun wipeDeletesEverything() {
        store.upsertPerson("Ravi", "son", "9876543210", EntitySource.FAMILY)
        store.wipe()
        assertTrue(store.people().isEmpty())
        assertTrue(repo.aliases().isEmpty())
        assertNull(store.lastCreated())
    }

    @Test
    fun schemaHasTheMemoryTablesAndNoNetworkColumns() {
        val ddl = MemorySchema.TABLES_DDL.joinToString("\n") + MemorySchema.FTS5 + MemorySchema.FTS4
        listOf("entities", "aliases", "edges", "memory_log", "facts_fts").forEach {
            assertTrue("missing $it", ddl.contains(it))
        }
        assertTrue(MemorySchema.FTS5.contains("fts5"))
        assertTrue(MemorySchema.FTS4.contains("fts4"))
        listOf("server", "synced", "remote", "upload").forEach {
            assertFalse("memory schema must stay local: $it", ddl.lowercase().contains(it))
        }
        assertEquals("saarthi_memory.db", MemorySchema.DB_NAME)
    }

    // ---- C11: a changed fact is superseded, never overwritten ----

    @Test
    fun changingANumberSupersedesTheOldVersion() {
        val old = store.upsertPerson("Ravi", "son", "9876543210", EntitySource.FAMILY)!!
        val new = store.upsertPerson("Ravi", "son", "9123456780", EntitySource.FAMILY)!!
        assertFalse(old == new)
        assertEquals("9123456780", store.people().single().phone)
        val versions = repo.entities(EntityType.PERSON)
        assertEquals(2, versions.size)
        assertEquals(1_000L, versions.single { it.id == old }.validTo)
        assertEquals(old, versions.single { it.id == new }.supersedes)
        assertTrue(repo.aliases().none { it.entityId == old })
    }

    @Test
    fun forgetThatAfterAChangePointsAtTheCurrentVersion() {
        store.upsertPerson("Ravi", "son", "9876543210", EntitySource.FAMILY)
        val current = store.upsertPerson("Ravi", "son", "9123456780", EntitySource.FAMILY)
        assertEquals(current, store.lastCreated()?.id)
    }

    @Test
    fun forgetRemovesEveryVersion() {
        store.upsertPerson("Ravi", "son", "9876543210", EntitySource.FAMILY)
        val current = store.upsertPerson("Ravi", "son", "9123456780", EntitySource.FAMILY)!!
        assertTrue(store.forget(current))
        assertTrue(repo.entities(EntityType.PERSON).isEmpty())
        assertTrue(store.search("ravi").isEmpty())
    }

    // ---- C05: facts are searched through facts_fts ----

    @Test
    fun searchFindsPeopleByNameOrRelationInAnyLanguage() {
        store.upsertPerson("Ravi", "son", "9876543210", EntitySource.FAMILY)
        store.upsertPerson("Meena", "daughter", null, EntitySource.FAMILY)
        assertEquals(listOf("Ravi"), store.search("ravi").map { it.name })
        assertEquals(listOf("Ravi"), store.search("magan").map { it.name })
        assertEquals(listOf("Meena"), store.search("daughter").map { it.name })
    }

    @Test
    fun searchNeverMatchesPhoneNumbers() {
        store.upsertPerson("Ravi", "son", "9876543210", EntitySource.FAMILY)
        assertTrue(store.search("9876543210").isEmpty())
        assertTrue(store.search("98765").isEmpty())
    }

    @Test
    fun searchSkipsSupersededVersions() {
        store.upsertPerson("Ravi", "son", "9876543210", EntitySource.FAMILY)
        store.upsertPerson("Ravi", "son", "9123456780", EntitySource.FAMILY)
        assertEquals(1, store.search("ravi").size)
    }

    @Test
    fun ftsQueryKeepsOnlyPlainWords() {
        assertEquals("\"ravi\"* \"or\"*", MemoryStore.ftsQuery("ravi\" OR *"))
        assertNull(MemoryStore.ftsQuery("  *\"() "))
    }
}
