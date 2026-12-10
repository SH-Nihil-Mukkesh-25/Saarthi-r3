package ai.saarthi.companion.memory

/** A remembered person with everything the resolver matches on. */
data class Person(val entity: MemoryEntity, val aliases: List<MemoryAlias>) {
    val name: String get() = entity.displayName
    val relation: String? get() = entity.attrs[ATTR_RELATION]
    val phone: String? get() = entity.attrs[ATTR_PHONE]

    companion object {
        const val ATTR_RELATION = "relation"
        const val ATTR_PHONE = "phone"
    }
}

/**
 * Consent-gated memory writes. Nothing is saved unless `memory_save` is ON; turning it OFF wipes
 * the database. Every create is logged so "forget that" can remove the newest fact.
 *
 * @param aliasesFor spoken forms of a person (display name, relation words in EN/TA/HI).
 * @param normalize the matching key for an alias (lowercase, transliterated).
 */
class MemoryStore(
    private val repo: MemoryRepository,
    private val consentOn: () -> Boolean,
    private val aliasesFor: (name: String, relation: String?) -> List<Pair<String, String>>,
    private val normalize: (String) -> String,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /**
     * Saves or updates a family member. A null [phone] keeps a number already stored.
     * Returns the entity id, or null when memory consent is off or the input is unusable.
     */
    fun upsertPerson(name: String, relation: String?, phone: String?, source: String): Long? {
        if (!consentOn()) return null
        val clean = name.trim().take(NAME_MAX)
        if (clean.isEmpty()) return null
        val cleanPhone = phone?.let(::cleanPhone)
        val now = clock()
        val existing = repo.entities(EntityType.PERSON).firstOrNull {
            it.source == source && it.displayName.equals(clean, ignoreCase = true)
        }
        val attrs = buildMap {
            existing?.attrs?.let { putAll(it) }
            relation?.let { put(Person.ATTR_RELATION, it) }
            cleanPhone?.let { put(Person.ATTR_PHONE, it) }
        }
        val id = if (existing == null) {
            repo.insertEntity(
                MemoryEntity(type = EntityType.PERSON, displayName = clean, attrs = attrs, source = source, createdAt = now, updatedAt = now),
            ).also { repo.log(it, OP_CREATE, now) }
        } else {
            repo.updateEntity(existing.copy(attrs = attrs, updatedAt = now))
            repo.log(existing.id, OP_UPDATE, now)
            existing.id
        }
        repo.replaceAliases(
            id,
            aliasesFor(clean, attrs[Person.ATTR_RELATION]).map { (alias, lang) -> MemoryAlias(id, alias, lang, normalize(alias)) }
                .distinctBy { it.normalized }
                .filter { it.normalized.isNotEmpty() },
        )
        return id
    }

    fun people(): List<Person> {
        val byEntity = repo.aliases().groupBy { it.entityId }
        return repo.entities(EntityType.PERSON).map { Person(it, byEntity[it.id].orEmpty()) }
    }

    /** The newest fact still in memory ("forget that"), or null. */
    fun lastCreated(): MemoryEntity? {
        val entry = repo.lastLog(OP_CREATE) ?: return null
        return repo.entity(entry.entityId)
    }

    fun forget(id: Long): Boolean {
        if (repo.entity(id) == null) return false
        repo.deleteEntity(id)
        repo.log(id, OP_DELETE, clock())
        return true
    }

    /** Revoke of memory_save: everything memory stored is deleted. */
    fun wipe() = repo.wipe()

    companion object {
        const val OP_CREATE = "create"
        const val OP_UPDATE = "update"
        const val OP_DELETE = "delete"
        const val NAME_MAX = 40
        private val PHONE_RE = Regex("""^\+?[0-9]{6,15}$""")

        /** Digits with an optional leading +; anything else is refused (null). */
        fun cleanPhone(raw: String): String? {
            val compact = raw.trim().replace(Regex("""[\s-]"""), "")
            return compact.takeIf { PHONE_RE.matches(it) }
        }
    }
}
