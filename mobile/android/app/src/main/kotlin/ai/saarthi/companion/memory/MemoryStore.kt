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
        val existing = current(EntityType.PERSON).firstOrNull {
            it.source == source && it.displayName.equals(clean, ignoreCase = true)
        }
        val attrs = buildMap {
            existing?.attrs?.let { putAll(it) }
            relation?.let { put(Person.ATTR_RELATION, it) }
            cleanPhone?.let { put(Person.ATTR_PHONE, it) }
        }
        val id = when {
            existing == null -> repo.insertEntity(
                MemoryEntity(type = EntityType.PERSON, displayName = clean, attrs = attrs, source = source, createdAt = now, updatedAt = now),
            ).also { repo.log(it, OP_CREATE, now) }
            existing.attrs == attrs -> {
                repo.updateEntity(existing.copy(updatedAt = now))
                repo.log(existing.id, OP_UPDATE, now)
                existing.id
            }
            else -> supersede(existing, attrs, now)
        }
        val aliases = aliasesFor(clean, attrs[Person.ATTR_RELATION]).map { (alias, lang) -> MemoryAlias(id, alias, lang, normalize(alias)) }
            .distinctBy { it.normalized }
            .filter { it.normalized.isNotEmpty() }
        repo.replaceAliases(id, aliases)
        repo.indexFact(id, factText(clean, aliases))
        return id
    }

    /** C11: the old version is closed (valid_to), never overwritten; the new one points back at it. */
    private fun supersede(old: MemoryEntity, attrs: Map<String, String>, now: Long): Long {
        repo.updateEntity(old.copy(validTo = now))
        repo.replaceAliases(old.id, emptyList())
        repo.indexFact(old.id, null)
        val id = repo.insertEntity(old.copy(id = 0, attrs = attrs, createdAt = now, updatedAt = now, validTo = null, supersedes = old.id))
        repo.log(id, OP_SUPERSEDE, now)
        return id
    }

    /** C05: name and alias words only; phone numbers are never searchable. */
    private fun factText(name: String, aliases: List<MemoryAlias>): String =
        (listOf(normalize(name)) + aliases.map { it.normalized })
            .flatMap { it.split(' ') }
            .filter { it.isNotEmpty() && it.none(Char::isDigit) }
            .distinct()
            .joinToString(" ")

    private fun current(type: String) = repo.entities(type).filter { it.validTo == null }

    fun people(): List<Person> {
        val byEntity = repo.aliases().groupBy { it.entityId }
        return current(EntityType.PERSON).map { Person(it, byEntity[it.id].orEmpty()) }
    }

    /** C05: current people whose name or relation words match [text] (any language). */
    fun search(text: String): List<Person> {
        val query = ftsQuery(normalize(text)) ?: return emptyList()
        val ids = repo.searchFacts(query).toSet()
        return people().filter { it.entity.id in ids }
    }

    /** C05: indexes current people saved before search existed (database v1). */
    fun reindex() {
        people().forEach { repo.indexFact(it.entity.id, factText(it.name, it.aliases)) }
    }

    /** The newest fact still in memory ("forget that"), or null: its current version. */
    fun lastCreated(): MemoryEntity? {
        val entry = repo.lastLog(OP_CREATE) ?: return null
        return chain(entry.entityId).firstOrNull { it.validTo == null }
    }

    /** C11: forgetting removes every version, not only the current one. */
    fun forget(id: Long): Boolean {
        val versions = chain(id)
        if (versions.isEmpty()) return false
        val now = clock()
        versions.forEach {
            repo.deleteEntity(it.id)
            repo.log(it.id, OP_DELETE, now)
        }
        return true
    }

    /** Every version linked to [id] through `supersedes`, in either direction. */
    private fun chain(id: Long): List<MemoryEntity> {
        val start = repo.entity(id) ?: return emptyList()
        val all = repo.entities(start.type)
        val found = linkedMapOf(start.id to start)
        var grew = true
        while (grew) {
            grew = false
            all.forEach { e ->
                val linked = e.supersedes in found || found.values.any { it.supersedes == e.id }
                if (e.id !in found && linked) {
                    found[e.id] = e
                    grew = true
                }
            }
        }
        return found.values.toList()
    }

    /** Revoke of memory_save: everything memory stored is deleted. */
    fun wipe() = repo.wipe()

    companion object {
        const val OP_CREATE = "create"
        const val OP_UPDATE = "update"
        const val OP_DELETE = "delete"
        const val OP_SUPERSEDE = "supersede"
        const val NAME_MAX = 40
        private val PHONE_RE = Regex("""^\+?[0-9]{6,15}$""")

        /**
         * C05: an FTS query from plain words only (letters and digits in any script), each a
         * quoted prefix, so nothing the senior says can become FTS syntax. Null when no word is left.
         */
        fun ftsQuery(text: String): String? {
            val words = Regex("[\\p{L}\\p{M}\\p{N}]+").findAll(text.lowercase()).map { it.value }.toList()
            return words.takeIf { it.isNotEmpty() }?.joinToString(" ") { "\"$it\"*" }
        }

        /** Digits with an optional leading +; anything else is refused (null). */
        fun cleanPhone(raw: String): String? {
            val compact = raw.trim().replace(Regex("""[\s-]"""), "")
            return compact.takeIf { PHONE_RE.matches(it) }
        }
    }
}
