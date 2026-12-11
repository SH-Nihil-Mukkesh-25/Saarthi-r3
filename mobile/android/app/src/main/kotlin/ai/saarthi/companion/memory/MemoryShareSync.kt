package ai.saarthi.companion.memory

import org.json.JSONArray
import org.json.JSONObject

/**
 * Maga port M1 (Tier B): shares what Saarthi remembers with the family website while she has
 * turned on `memory_family_share` (OFF by default).
 *
 * The phone stays the source of truth. Every change sends a full snapshot of the people she saved
 * (`replace = true`), so an edit, a forget or a memory wipe reaches the server without tracking
 * deletes: the server drops whatever the snapshot no longer holds. Turning the consent off tells
 * the server, which deletes her shared file. Blocking; call off the main thread.
 */
class MemoryShareSync(
    private val people: () -> List<Person>,
    /** C09/C10: her places, routines and likes. */
    private val items: () -> List<MemoryEntity> = { emptyList() },
    private val shareOn: () -> Boolean,
    private val memoryOn: () -> Boolean,
    private val paired: () -> Boolean,
    /** POSTs [body] to /v1/family/phone/memory/[path]; returns the HTTP code, or null on no network. */
    private val post: (path: String, body: JSONObject) -> Int?,
) {
    enum class Result { DELIVERED, RETRY, SKIPPED }

    /** Pushes the current snapshot. SKIPPED when the consent is off or no family is paired. */
    fun sync(): Result {
        if (!shareOn() || !paired()) return Result.SKIPPED
        return outcome(post(SYNC, snapshot()))
    }

    /** The consent changed on the phone: tell the server, then send what she has now. */
    fun consentChanged(on: Boolean): Result {
        if (!paired()) return Result.SKIPPED
        val told = outcome(post(CONSENT, JSONObject().put("on", on)))
        return if (on && told == Result.DELIVERED) sync() else told
    }

    /** The snapshot body. Empty when memory_save is off: the server then drops every shared fact. */
    fun snapshot(): JSONObject {
        val upserts = JSONArray()
        if (memoryOn()) {
            people().take(MAX_ITEMS).forEach { upserts.put(item(it)) }
            items().take(MAX_ITEMS).forEach { upserts.put(typed(it)) }
        }
        return JSONObject().put("upserts", upserts).put("deletes", JSONArray()).put("replace", true)
    }

    private fun item(p: Person): JSONObject {
        val meta = JSONObject().put("name", p.name)
        p.relation?.let { meta.put("relation", it) }
        // No phone numbers: the server refuses long digit runs (account/OTP guard) and the family
        // does not need her contacts' numbers to see who she knows.
        return JSONObject()
            .put("id", "p${p.entity.id}")
            .put("kind", if (p.relation == DOCTOR) DOCTOR else "person")
            .put("text", "")
            .put("meta", meta)
    }

    /** A place (address), routine (time, sent as the server's "schedule") or like. */
    private fun typed(e: MemoryEntity): JSONObject {
        val meta = JSONObject().put("name", e.displayName)
        e.attrs["address"]?.let { meta.put("address", it) }
        e.attrs["time"]?.let { meta.put("schedule", it) }
        return JSONObject().put("id", "i${e.id}").put("kind", e.type).put("text", "").put("meta", meta)
    }

    private fun outcome(code: Int?): Result = when {
        code == null -> Result.RETRY
        code in 200..299 -> Result.DELIVERED
        code == 401 || code == 408 || code == 429 || code >= 500 -> Result.RETRY
        else -> Result.SKIPPED
    }

    companion object {
        const val SYNC = "sync"
        const val CONSENT = "consent"
        private const val DOCTOR = "doctor"
        private const val MAX_ITEMS = 200
    }
}
