package ai.saarthi.companion.memory

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryShareSyncTest {
    private val sent = mutableListOf<Pair<String, JSONObject>>()
    private var share = true
    private var memory = true
    private var paired = true
    private var code: Int? = 200
    private var saved = listOf(person(7, "Ravi", "son", "+919845011111"), person(9, "Dr. Rao", "doctor", null))

    private var things = listOf<MemoryEntity>()

    private val sync = MemoryShareSync(
        people = { saved },
        items = { things },
        shareOn = { share },
        memoryOn = { memory },
        paired = { paired },
        post = { path, body -> sent += path to body; code },
    )

    @Test
    fun sendsAFullSnapshotOfSavedPeople() {
        assertEquals(MemoryShareSync.Result.DELIVERED, sync.sync())
        val (path, body) = sent.single()
        assertEquals("sync", path)
        assertTrue(body.getBoolean("replace"))
        val items = body.getJSONArray("upserts")
        assertEquals(2, items.length())
        val ravi = items.getJSONObject(0)
        assertEquals("p7", ravi.getString("id"))
        assertEquals("person", ravi.getString("kind"))
        assertEquals("son", ravi.getJSONObject("meta").getString("relation"))
        assertFalse("numbers never leave the phone", ravi.getJSONObject("meta").has("phone"))
        assertEquals("doctor", items.getJSONObject(1).getString("kind"))
    }

    @Test
    fun sendsNothingWhileTheConsentIsOffOrUnpaired() {
        share = false
        assertEquals(MemoryShareSync.Result.SKIPPED, sync.sync())
        share = true
        paired = false
        assertEquals(MemoryShareSync.Result.SKIPPED, sync.sync())
        assertTrue(sent.isEmpty())
    }

    @Test
    fun aForgottenPersonIsAbsentFromTheNextSnapshot() {
        saved = saved.take(1)
        sync.sync()
        assertEquals(1, sent.single().second.getJSONArray("upserts").length())
    }

    @Test
    fun memoryOffSendsAnEmptySnapshotSoTheServerDropsEverything() {
        memory = false
        sync.sync()
        assertEquals(0, sent.single().second.getJSONArray("upserts").length())
    }

    @Test
    fun consentOffTellsTheServerAndSendsNoFacts() {
        assertEquals(MemoryShareSync.Result.DELIVERED, sync.consentChanged(false))
        assertEquals(listOf("consent"), sent.map { it.first })
        assertEquals(false, sent.single().second.getBoolean("on"))
    }

    @Test
    fun consentOnTellsTheServerThenSyncs() {
        sync.consentChanged(true)
        assertEquals(listOf("consent", "sync"), sent.map { it.first })
    }

    @Test
    fun networkAndServerErrorsAreRetriedClientErrorsAreNot() {
        code = null
        assertEquals(MemoryShareSync.Result.RETRY, sync.sync())
        code = 503
        assertEquals(MemoryShareSync.Result.RETRY, sync.sync())
        code = 403
        assertEquals(MemoryShareSync.Result.SKIPPED, sync.sync())
    }

    private fun person(id: Long, name: String, relation: String?, phone: String?): Person {
        val attrs = buildMap {
            relation?.let { put(Person.ATTR_RELATION, it) }
            phone?.let { put(Person.ATTR_PHONE, it) }
        }
        val entity = MemoryEntity(
            id = id, type = "person", displayName = name, attrs = attrs, source = "senior_voice",
            createdAt = 1L, updatedAt = 1L,
        )
        return Person(entity, emptyList())
    }

    @Test
    fun placesRoutinesAndLikesGoInTheSnapshot() {
        things = listOf(
            MemoryEntity(4, EntityType.PLACE, "Temple", mapOf("address" to "Mylapore"), "senior_voice", 1, 1),
            MemoryEntity(5, EntityType.ROUTINE, "Morning walk", mapOf("time" to "06:30"), "senior_voice", 1, 1),
            MemoryEntity(6, EntityType.PREFERENCE, "Old Tamil songs", emptyMap(), "family", 1, 1),
        )
        sync.sync()
        val items = sent.single().second.getJSONArray("upserts")
        assertEquals(5, items.length())
        val place = items.getJSONObject(2)
        assertEquals("i4", place.getString("id"))
        assertEquals("place", place.getString("kind"))
        assertEquals("Mylapore", place.getJSONObject("meta").getString("address"))
        assertEquals("06:30", items.getJSONObject(3).getJSONObject("meta").getString("schedule"))
        assertEquals("preference", items.getJSONObject(4).getString("kind"))
    }
}
