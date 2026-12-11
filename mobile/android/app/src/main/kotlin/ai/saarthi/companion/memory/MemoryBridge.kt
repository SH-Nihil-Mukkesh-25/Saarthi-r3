package ai.saarthi.companion.memory

/**
 * `memory.*` methods of the saarthi/companion channel. Plain maps in and out so JVM tests can
 * drive it. [dial] opens the dialer pre-filled (ACTION_DIAL); it never places a call.
 */
class MemoryBridge(
    private val store: MemoryStore,
    private val dial: (phone: String) -> Boolean,
    private val familyName: () -> String? = { null },
) {
    /** Returns [UNKNOWN] for a method this bridge does not own. */
    fun handle(method: String, args: Map<String, Any?>): Any? = when (method) {
        "memory.savePerson" -> savePerson(args)
        // The paired family member's own number, relayed once by the server (M1.3).
        // Returns the name it was saved under, or null (consent off, no family, bad number).
        "memory.saveFamilyNumber" -> saveFamilyNumber(args["phone"] as? String)
        "memory.resolve" -> resolve(args["utterance"] as? String ?: "")
        "memory.dial" -> (args["phone"] as? String)?.let(MemoryStore::cleanPhone)?.let(dial) ?: false
        "memory.lastCreated" -> store.lastCreated()?.let { mapOf("id" to it.id, "name" to it.displayName) }
        "memory.forget" -> (args["id"] as? Number)?.let { store.forget(it.toLong()) } ?: false
        "memory.people" -> store.people().map { mapOf("name" to it.name, "relation" to it.relation) }
        "memory.saveItem" -> saveItem(args)
        "memory.items" -> store.items(args["type"] as? String ?: "").map(::itemMap)
        "memory.searchItems" -> store.searchItems(args["text"] as? String ?: "").map(::itemMap)
        "memory.search" -> store.search(args["text"] as? String ?: "").map { mapOf("name" to it.name, "relation" to it.relation) }
        else -> UNKNOWN
    }

    /** memory_save turned OFF: everything memory stored goes. */
    fun wipe() = store.wipe()

    private fun saveFamilyNumber(phone: String?): String? {
        val name = familyName() ?: return null
        val clean = phone?.let(MemoryStore::cleanPhone) ?: return null
        return store.upsertPerson(name, null, clean, EntitySource.FAMILY)?.let { name }
    }

    private fun savePerson(args: Map<String, Any?>): Long? {
        val name = args["name"] as? String ?: return null
        val source = (args["source"] as? String)?.takeIf { it in SOURCES } ?: return null
        val relation = (args["relation"] as? String)?.takeIf { it in AliasSeeds.RELATIONS || it == "other" }
        return store.upsertPerson(name, relation, args["phone"] as? String, source)
    }

    /** C09/C10: a place, routine or like. Attributes not allowed for the type are dropped. */
    private fun saveItem(args: Map<String, Any?>): Long? {
        val type = args["type"] as? String ?: return null
        val name = args["name"] as? String ?: return null
        val source = (args["source"] as? String)?.takeIf { it in SOURCES } ?: return null
        val attrs = (args["attrs"] as? Map<*, *>).orEmpty()
            .mapNotNull { (k, v) -> if (k is String && v is String) k to v else null }.toMap()
        return store.upsertItem(type, name, attrs, source)
    }

    private fun itemMap(e: MemoryEntity): Map<String, Any?> =
        mapOf("id" to e.id, "type" to e.type, "name" to e.displayName, "attrs" to e.attrs)

    private fun resolve(utterance: String): Map<String, Any?>? =
        when (val r = PersonResolver.resolve(utterance, store.people())) {
            null -> null
            is Resolution.Resolved -> mapOf(
                "kind" to "resolved", "name" to r.person.name, "phone" to r.phone, "whatsapp" to r.whatsapp,
            )
            is Resolution.NoNumber -> mapOf("kind" to "no_number", "name" to r.person.name, "whatsapp" to r.whatsapp)
            is Resolution.Ambiguous -> mapOf(
                "kind" to "ambiguous", "name" to r.first.name, "other" to r.second.name, "whatsapp" to r.whatsapp,
            )
        }

    companion object {
        val UNKNOWN = Any()
        private val SOURCES = setOf(EntitySource.FAMILY, EntitySource.SENIOR_VOICE)
    }
}
