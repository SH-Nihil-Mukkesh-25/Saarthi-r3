package ai.saarthi.companion.memory

/** On-phone memory schema; kept apart from the SQLite helper so JVM tests can check it. */
object MemorySchema {
    const val DB_NAME = "saarthi_memory.db"
    val TABLES = listOf("aliases", "edges", "facts_fts", "memory_log", "entities")

    val TABLES_DDL = listOf(
        """CREATE TABLE entities (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            type TEXT NOT NULL,
            display_name TEXT NOT NULL,
            attrs_json TEXT NOT NULL DEFAULT '{}',
            source TEXT NOT NULL,
            created_at INTEGER NOT NULL,
            updated_at INTEGER NOT NULL,
            valid_to INTEGER,
            supersedes INTEGER)""",
        """CREATE TABLE aliases (
            entity_id INTEGER NOT NULL REFERENCES entities(id) ON DELETE CASCADE,
            alias TEXT NOT NULL,
            lang TEXT NOT NULL,
            normalized TEXT NOT NULL)""",
        "CREATE INDEX aliases_normalized ON aliases(normalized)",
        """CREATE TABLE edges (
            src_id INTEGER NOT NULL REFERENCES entities(id) ON DELETE CASCADE,
            dst_ref TEXT NOT NULL,
            relation TEXT NOT NULL,
            weight REAL NOT NULL DEFAULT 1.0)""",
        """CREATE TABLE memory_log (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            entity_id INTEGER NOT NULL,
            op TEXT NOT NULL,
            ts INTEGER NOT NULL)""",
    )
    /** v1 -> v2 (C11): versioned entities. */
    val UPGRADE_V2 = listOf(
        "ALTER TABLE entities ADD COLUMN valid_to INTEGER",
        "ALTER TABLE entities ADD COLUMN supersedes INTEGER",
    )
    const val FTS5 = "CREATE VIRTUAL TABLE facts_fts USING fts5(entity_id UNINDEXED, text)"
    const val FTS4 = "CREATE VIRTUAL TABLE facts_fts USING fts4(entity_id, text)"
}
