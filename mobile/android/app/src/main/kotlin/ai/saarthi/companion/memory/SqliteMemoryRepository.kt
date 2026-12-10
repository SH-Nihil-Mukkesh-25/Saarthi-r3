package ai.saarthi.companion.memory

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject

/**
 * On-phone memory database (`saarthi_memory.db`). Nothing here is ever sent to the server.
 * Tables: entities, aliases, edges (dst_ref may point at a MedRemindersStore id), facts_fts
 * (FTS5, FTS4 fallback on older SQLite builds) and memory_log (for "forget that").
 */
class SqliteMemoryRepository(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION), MemoryRepository {

    override fun onCreate(db: SQLiteDatabase) {
        MemorySchema.TABLES_DDL.forEach(db::execSQL)
        try {
            db.execSQL(MemorySchema.FTS5)
        } catch (_: SQLiteException) {
            db.execSQL(MemorySchema.FTS4)
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) MemorySchema.UPGRADE_V2.forEach(db::execSQL)
    }

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun insertEntity(entity: MemoryEntity): Long =
        writableDatabase.insertOrThrow("entities", null, values(entity))

    override fun updateEntity(entity: MemoryEntity) {
        writableDatabase.update("entities", values(entity), "id = ?", arrayOf(entity.id.toString()))
    }

    override fun entity(id: Long): MemoryEntity? =
        query("SELECT * FROM entities WHERE id = ?", id.toString()).firstOrNull()

    override fun entities(type: String): List<MemoryEntity> =
        query("SELECT * FROM entities WHERE type = ? ORDER BY id", type)

    override fun deleteEntity(id: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val arg = arrayOf(id.toString())
            db.delete("aliases", "entity_id = ?", arg)
            db.delete("edges", "src_id = ?", arg)
            db.delete("facts_fts", "entity_id = ?", arg)
            db.delete("entities", "id = ?", arg)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override fun replaceAliases(entityId: Long, aliases: List<MemoryAlias>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("aliases", "entity_id = ?", arrayOf(entityId.toString()))
            aliases.forEach {
                db.insertOrThrow(
                    "aliases",
                    null,
                    ContentValues().apply {
                        put("entity_id", entityId)
                        put("alias", it.alias)
                        put("lang", it.lang)
                        put("normalized", it.normalized)
                    },
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override fun aliases(): List<MemoryAlias> =
        readableDatabase.rawQuery("SELECT entity_id, alias, lang, normalized FROM aliases", null).use { c ->
            buildList {
                while (c.moveToNext()) add(MemoryAlias(c.getLong(0), c.getString(1), c.getString(2), c.getString(3)))
            }
        }

    override fun indexFact(entityId: Long, text: String?) {
        val db = writableDatabase
        db.delete("facts_fts", "entity_id = ?", arrayOf(entityId.toString()))
        if (text.isNullOrBlank()) return
        db.insertOrThrow(
            "facts_fts",
            null,
            ContentValues().apply {
                put("entity_id", entityId)
                put("text", text)
            },
        )
    }

    /** FTS5 phrase-prefix syntax; on an FTS4 table the same words are retried as plain prefixes. */
    override fun searchFacts(query: String): List<Long> {
        val sql = "SELECT entity_id FROM facts_fts WHERE facts_fts MATCH ?"
        val run = { q: String ->
            readableDatabase.rawQuery(sql, arrayOf(q)).use { c ->
                buildList { while (c.moveToNext()) add(c.getString(0).toLong()) }
            }
        }
        return try {
            run(query)
        } catch (_: SQLiteException) {
            run(query.replace("\"", ""))
        }
    }

    override fun log(entityId: Long, op: String, ts: Long) {
        writableDatabase.insertOrThrow(
            "memory_log",
            null,
            ContentValues().apply {
                put("entity_id", entityId)
                put("op", op)
                put("ts", ts)
            },
        )
    }

    override fun lastLog(op: String): MemoryLogEntry? =
        readableDatabase.rawQuery(
            "SELECT id, entity_id, op, ts FROM memory_log WHERE op = ? ORDER BY id DESC LIMIT 1",
            arrayOf(op),
        ).use { c -> if (c.moveToFirst()) MemoryLogEntry(c.getLong(0), c.getLong(1), c.getString(2), c.getLong(3)) else null }

    override fun wipe() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            MemorySchema.TABLES.forEach { db.delete(it, null, null) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun query(sql: String, vararg args: String): List<MemoryEntity> =
        readableDatabase.rawQuery(sql, args).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        MemoryEntity(
                            id = c.getLong(c.getColumnIndexOrThrow("id")),
                            type = c.getString(c.getColumnIndexOrThrow("type")),
                            displayName = c.getString(c.getColumnIndexOrThrow("display_name")),
                            attrs = decodeAttrs(c.getString(c.getColumnIndexOrThrow("attrs_json"))),
                            source = c.getString(c.getColumnIndexOrThrow("source")),
                            createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
                            updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at")),
                            validTo = c.getColumnIndexOrThrow("valid_to").let { if (c.isNull(it)) null else c.getLong(it) },
                            supersedes = c.getColumnIndexOrThrow("supersedes").let { if (c.isNull(it)) null else c.getLong(it) },
                        ),
                    )
                }
            }
        }

    private fun values(e: MemoryEntity) = ContentValues().apply {
        put("type", e.type)
        put("display_name", e.displayName)
        put("attrs_json", JSONObject(e.attrs).toString())
        put("source", e.source)
        put("created_at", e.createdAt)
        put("updated_at", e.updatedAt)
        if (e.validTo == null) putNull("valid_to") else put("valid_to", e.validTo)
        if (e.supersedes == null) putNull("supersedes") else put("supersedes", e.supersedes)
    }

    private fun decodeAttrs(raw: String?): Map<String, String> {
        if (raw.isNullOrEmpty()) return emptyMap()
        val json = JSONObject(raw)
        return json.keys().asSequence().associateWith { json.optString(it) }
    }

    companion object {
        const val DB_NAME = MemorySchema.DB_NAME
        private const val DB_VERSION = 2
    }
}
