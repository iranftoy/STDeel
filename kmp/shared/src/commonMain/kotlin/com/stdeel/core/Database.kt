package com.stdeel.core

import kotlinx.serialization.json.*

typealias Row = JsonObject
fun Row.str(key: String, default: String = "") = (get(key) as? JsonPrimitive)?.contentOrNull ?: default
fun Row.long(key: String) = str(key).toLongOrNull() ?: 0L
fun json(raw: String): JsonElement? = runCatching { Json.parseToJsonElement(raw) }.getOrNull()

// All operations on one connection are serialized by the repository.
interface Sql : AutoCloseable {
    fun query(sql: String, vararg args: String): List<Row>
    fun exec(sql: String, vararg args: Any?)
    fun <T> transaction(block: () -> T): T
}

val tables = listOf("solve_records", "knowledge_mastery", "answer_library", "answer_papers", "pending_deletes", "app_settings")
private const val timestamp = "INTEGER NOT NULL DEFAULT (CAST(strftime('%s','now') AS INTEGER))"
private const val subject = "TEXT NOT NULL DEFAULT '未分类'"
private const val id = "id INTEGER PRIMARY KEY AUTOINCREMENT"
private const val answerFields = """
    solution TEXT NOT NULL DEFAULT '', knowledge_points TEXT NOT NULL DEFAULT '[]',
    subject $subject, created_at $timestamp"""
private val schema = listOf(
    """CREATE TABLE IF NOT EXISTS solve_records ($id,
        question_text TEXT NOT NULL, answer TEXT NOT NULL DEFAULT '', $answerFields,
        ai_model TEXT NOT NULL DEFAULT '', latency_ms INTEGER NOT NULL DEFAULT 0,
        tokens_used INTEGER NOT NULL DEFAULT 0, matched INTEGER NOT NULL DEFAULT 0,
        user_feedback TEXT NOT NULL DEFAULT 'none', action_type TEXT NOT NULL DEFAULT 'solve',
        synced INTEGER NOT NULL DEFAULT 0, remote_id INTEGER, image_path TEXT NOT NULL DEFAULT '')""",
    """CREATE TABLE IF NOT EXISTS knowledge_mastery ($id, knowledge_point TEXT NOT NULL,
        subject $subject, correct_count INTEGER NOT NULL DEFAULT 0, wrong_count INTEGER NOT NULL DEFAULT 0,
        updated_at $timestamp)""",
    """CREATE TABLE IF NOT EXISTS answer_library ($id, question_text TEXT NOT NULL DEFAULT '',
        question_hash TEXT NOT NULL DEFAULT '', paper_id INTEGER, question_no INTEGER,
        answer TEXT NOT NULL, $answerFields, source TEXT NOT NULL DEFAULT 'local')""",
    "CREATE TABLE IF NOT EXISTS answer_papers ($id, name TEXT NOT NULL, subject $subject, created_at $timestamp)",
    "CREATE TABLE IF NOT EXISTS pending_deletes ($id, remote_id INTEGER NOT NULL, created_at $timestamp)",
    "CREATE TABLE IF NOT EXISTS app_settings (key TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL, updated_at $timestamp)"
)

fun Sql.openSchema() = transaction {
    val v = query("PRAGMA user_version").single().long("user_version")
    check(v in 0L..8L) { "数据来自更高版本，已保护原数据库" }
    if (v == 8L) return@transaction
    if (v == 0L) check(query("SELECT name FROM sqlite_master WHERE type='table' AND name='solve_records'").isEmpty())
    if (v > 0) {
        fun add(table: String, name: String, type: String) {
            if (query("PRAGMA table_info($table)").none { it.str("name") == name }) {
                exec("ALTER TABLE $table ADD COLUMN $name $type")
            }
        }
        if (v < 2) add("solve_records", "action_type", "TEXT NOT NULL DEFAULT 'solve'")
        if (v < 3) add("solve_records", "remote_id", "INTEGER")
        if (v < 4) add("knowledge_mastery", "subject", subject)
        if (v < 5) for (table in listOf("solve_records", "answer_library")) add(table, "subject", subject)
        if (v < 7) for (field in listOf("paper_id", "question_no")) add("answer_library", field, "INTEGER")
    }
    schema.forEach { exec(it) }
    exec("CREATE INDEX IF NOT EXISTS idx_answer_hash ON answer_library(question_hash)")
    exec("CREATE INDEX IF NOT EXISTS idx_solve_feedback ON solve_records(user_feedback)")
    exec("CREATE INDEX IF NOT EXISTS idx_solve_remote ON solve_records(remote_id)")
    exec("CREATE INDEX IF NOT EXISTS idx_knowledge_subject ON knowledge_mastery(subject)")
    exec("CREATE INDEX IF NOT EXISTS idx_ans_paper_no ON answer_library(paper_id,question_no)")
    exec("PRAGMA user_version=8")
}

const val MODELS = "ai_combos_json"

class KeyValueStore(private val db: Sql) {
    operator fun get(key: String) = db.query("SELECT value FROM app_settings WHERE key=?", key).singleOrNull()?.str("value")
    private fun write(key: String, value: String) {
        db.exec("INSERT OR REPLACE INTO app_settings(key,value) VALUES(?,?)", key, value)
        check(get(key) == value) { "设置写入校验失败" }
    }

    // Caller wraps related writes, including the old value, in a single transaction.
    fun set(key: String, value: String) {
        val old = get(key)
        if (old == value) return
        if (old != null) {
            val prev = if (key == "integrity_snapshot_json") "integrity_snapshot_prev_json" else "${key}_prev"
            write(prev, old)
        }
        write(key, value)
    }

    fun migrate(readLegacy: () -> Map<String, String>?) {
        val flag = "_kv_migrated_from_prefs_v1"
        if (get(flag) != null) return
        val allowed = setOf("backend_url","backend_url_intranet","backend_use_public","user_id","device_id","username",
            "user_api_key",MODELS,"ai_combos_json_prev","ai_combos_json_corrupt","integrity_snapshot_json",
            "integrity_snapshot_prev_json","think_timeout_seconds","theme_mode","fault_logs_json","last_sync_at")
        // An unavailable reader must not mark migration complete for a future supported client.
        val legacy = readLegacy() ?: return
        db.transaction {
            for ((key, value) in legacy) if (key in allowed && value.isNotBlank() && get(key) == null) write(key, value)
            set(flag, "1")
        }
    }
}
