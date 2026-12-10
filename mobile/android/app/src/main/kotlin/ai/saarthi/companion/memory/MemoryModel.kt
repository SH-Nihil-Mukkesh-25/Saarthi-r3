package ai.saarthi.companion.memory

/**
 * Saarthi Memory (prompt 03) data model. Memory lives on the phone only: the server never stores
 * people, numbers, medicines or facts about the senior. One database per install.
 */
object EntityType {
    const val PERSON = "person"
    const val ROUTINE = "routine"
    const val DOC_FACT = "doc_fact"
    const val SKILL = "skill"
    const val PREFERENCE = "preference"
}

object EntitySource {
    const val FAMILY = "family"
    const val SENIOR_VOICE = "senior_voice"
    const val READ_THIS = "read_this"
    const val SYSTEM = "system"
}

data class MemoryEntity(
    val id: Long = 0,
    val type: String,
    val displayName: String,
    val attrs: Map<String, String> = emptyMap(),
    val source: String,
    val createdAt: Long,
    val updatedAt: Long,
)

data class MemoryAlias(val entityId: Long, val alias: String, val lang: String, val normalized: String)

data class MemoryLogEntry(val id: Long, val entityId: Long, val op: String, val ts: Long)

/** Storage seam: SQLite on the phone, in-memory in JVM tests. */
interface MemoryRepository {
    fun insertEntity(entity: MemoryEntity): Long
    fun updateEntity(entity: MemoryEntity)
    fun entity(id: Long): MemoryEntity?
    fun entities(type: String): List<MemoryEntity>

    /** Removes the entity with its aliases and edges. */
    fun deleteEntity(id: Long)
    fun replaceAliases(entityId: Long, aliases: List<MemoryAlias>)
    fun aliases(): List<MemoryAlias>
    fun log(entityId: Long, op: String, ts: Long)
    fun lastLog(op: String): MemoryLogEntry?

    /** Deletes everything memory stored (revoke of memory_save). */
    fun wipe()
}

class InMemoryMemoryRepository : MemoryRepository {
    private val entities = linkedMapOf<Long, MemoryEntity>()
    private val aliases = mutableListOf<MemoryAlias>()
    private val logs = mutableListOf<MemoryLogEntry>()
    private var nextId = 1L
    private var nextLog = 1L

    override fun insertEntity(entity: MemoryEntity): Long {
        val id = nextId++
        entities[id] = entity.copy(id = id)
        return id
    }

    override fun updateEntity(entity: MemoryEntity) {
        if (entity.id in entities) entities[entity.id] = entity
    }

    override fun entity(id: Long) = entities[id]
    override fun entities(type: String) = entities.values.filter { it.type == type }

    override fun deleteEntity(id: Long) {
        entities.remove(id)
        aliases.removeAll { it.entityId == id }
    }

    override fun replaceAliases(entityId: Long, aliases: List<MemoryAlias>) {
        this.aliases.removeAll { it.entityId == entityId }
        this.aliases += aliases
    }

    override fun aliases(): List<MemoryAlias> = aliases.toList()

    override fun log(entityId: Long, op: String, ts: Long) {
        logs += MemoryLogEntry(nextLog++, entityId, op, ts)
    }

    override fun lastLog(op: String) = logs.lastOrNull { it.op == op }

    override fun wipe() {
        entities.clear()
        aliases.clear()
        logs.clear()
    }

    fun logCount() = logs.size
}
