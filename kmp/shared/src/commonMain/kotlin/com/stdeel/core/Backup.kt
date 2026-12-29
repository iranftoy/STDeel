package com.stdeel.core

import kotlinx.serialization.json.*

private val recordKeys = listOf("question_text", "answer", "solution", "knowledge_points", "subject", "ai_model",
    "latency_ms", "tokens_used", "matched", "user_feedback", "action_type", "synced", "remote_id", "image_path")
private fun String.camel() = replace(Regex("_([a-z])")) { it.groupValues[1].uppercase() }
private fun Row.required(key: String) = str(key).also { require(it.isNotBlank()) }
private fun Row.points() = get("knowledgePoints")?.takeIf { it is JsonArray }?.toString() ?: str("knowledgePoints","[]")

fun Sql.insert(table: String, columns: List<String>, values: List<Any?>): Long {
    val placeholders = columns.joinToString { "?" }
    exec("INSERT INTO $table (${columns.joinToString()}) VALUES($placeholders)", *values.toTypedArray())
    return query("SELECT last_insert_rowid() AS n").single().long("n")
}

class BackupService(private val settings: SettingsProvider) {
    private val db = settings.db
    private val kv = settings.kv

    fun export(): String = db.transaction {
        val raw = kv[MODELS]
        val items = providers(json(raw.orEmpty()))
        if (!raw.isNullOrEmpty() && items.isEmpty()) throw UserFailure("模型配置无法解析，已保留原文，请先恢复配置再导出")
        buildJsonObject {
            put("type", "stdeel-backup")
            put("version", 3)
            put("exported_at", now())
            put("username", kv["username"].orEmpty())
            put("ai_providers", JsonArray(items))
            putJsonArray("solve_records") {
                for (row in db.query("SELECT * FROM solve_records")) addJsonObject {
                    for (key in recordKeys) {
                        if (key == "matched" || key == "synced") put(key, row.long(key) == 1L)
                        else put(key.camel(), row.getValue(key))
                    }
                    put("createdAtEpochMs", row.long("created_at") * 1000)
                }
            }
            putJsonArray("knowledge") {
                for (row in db.query("SELECT * FROM knowledge_mastery")) addJsonObject {
                    for (key in listOf("knowledge_point","subject","correct_count","wrong_count")) put(key.camel(), row.getValue(key))
                }
            }
            for (table in listOf("answer_papers", "answer_library")) put(table, JsonArray(db.query("SELECT * FROM $table")))
        }.toString()
    }

    fun restore(text: String): String {
        val data = when (val root = json(text.trim().removePrefix("\uFEFF"))) {
            is JsonArray -> buildJsonObject { put("ai_providers", root) }
            is Row -> root
            else -> throw UserFailure("无法读取备份，请检查 JSON 文件")
        }
        val sections = listOf("ai_providers","answer_papers","answer_library","solve_records","knowledge")
        if (sections.none { data[it] is JsonArray } && data.str("type") != "stdeel-backup") throw UserFailure("无法识别思谛备份")
        val issues = mutableListOf<String>()
        var count = 0
        val incoming = (data["ai_providers"] as? JsonArray).orEmpty()
        val items = incoming.flatMapIndexed { i, element ->
            providers(element).also { if (it.isEmpty()) issues += "模型 ${i+1}" }
        }
        if (items.isNotEmpty()) {
            val existing = providers(json(kv[MODELS].orEmpty()))
            val merged = (items + existing).distinct()
            settings.saveModels(merged)
            count += items.size
        }
        val username = data.str("username").trim()
        if (username.isNotEmpty()) try { settings.setUsername(username) } catch (_: Exception) { issues += "用户名" }

        fun rows(key: String, label: String, action: (Row) -> Unit) {
            val section = data[key] ?: return
            if (section !is JsonArray) { issues += label; return }
            section.forEachIndexed { index, value ->
                try {
                    db.transaction { action(value.jsonObject) }
                    count++
                } catch (_: Exception) { issues += "$label ${index+1}" }
            }
        }
        val papers = mutableMapOf<Long,Long>()
        rows("answer_papers","卷次") { row ->
            val name = row.required("name")
            val subject = row.str("subject","未分类")
            papers[row.long("id")] = db.query("SELECT id FROM answer_papers WHERE name=? AND subject=? AND created_at=?",
                name, subject, row.str("created_at")).firstOrNull()?.long("id")
                ?: db.insert("answer_papers", listOf("name","subject","created_at"), listOf(name,subject,row.long("created_at")))
        }
        rows("answer_library","答案") { row ->
            val paper = row.str("paper_id").takeIf { it.isNotEmpty() }?.toLong()?.let { papers.getValue(it) }
            val keys = listOf("question_text","question_hash","answer","solution","knowledge_points","subject","source")
            val args = keys.map { row.str(it) } + listOf(paper,row.str("question_no").toLongOrNull(),row.long("created_at"))
            if (db.query("""SELECT id FROM answer_library WHERE question_text=? AND answer=? AND
                IFNULL(paper_id,0)=CAST(? AS INTEGER) AND IFNULL(question_no,0)=CAST(? AS INTEGER) AND created_at=?""",
                row.str("question_text"),row.required("answer"),(paper ?: 0).toString(),
                row.long("question_no").toString(),row.str("created_at")).isEmpty()) {
                db.insert("answer_library", keys + listOf("paper_id","question_no","created_at"), args)
            }
        }
        rows("solve_records","记录") { row ->
            val question = row.str("questionText")
            require(question.isNotEmpty() || row.str("answer").isNotBlank())
            val time = row.long("createdAtEpochMs") / 1000
            if (db.query("SELECT id FROM solve_records WHERE question_text=? AND created_at=? AND answer=? AND solution=?",
                question, time.toString(), row.str("answer"),row.str("solution")).isEmpty()) {
                val values = recordKeys.map { field ->
                    val key = field.camel()
                    when (field) {
                        "matched","synced" -> if (row.str(key) == "true") 1 else 0
                        "latency_ms","tokens_used" -> row.long(key)
                        "remote_id" -> row.str(key).toLongOrNull()
                        "knowledge_points" -> row.points()
                        "subject" -> row.str(key,"未分类")
                        "action_type" -> row.str(key,"solve")
                        "user_feedback" -> row.str(key,"none")
                        else -> row.str(key)
                    }
                }
                if (time > 0) db.insert("solve_records", recordKeys + "created_at", values + time)
                else db.insert("solve_records", recordKeys, values)
            }
        }
        rows("knowledge","知识点") { row ->
            val point = row.required("knowledgePoint")
            val subject = row.str("subject","未分类")
            val correct = row.long("correctCount")
            val wrong = row.long("wrongCount")
            if (db.query("SELECT id FROM knowledge_mastery WHERE knowledge_point=? AND subject=?",point,subject).isEmpty()) {
                db.exec("INSERT INTO knowledge_mastery(knowledge_point,subject,correct_count,wrong_count) VALUES(?,?,?,?)", point,subject,correct,wrong)
            } else {
                db.exec("""UPDATE knowledge_mastery SET correct_count=max(correct_count,?), wrong_count=max(wrong_count,?)
                    WHERE knowledge_point=? AND subject=?""",correct,wrong,point,subject)
            }
        }
        return "已恢复或合并 $count 项" + if (issues.isEmpty()) "" else "，跳过 ${issues.size} 项（${issues.take(8).joinToString()}）"
    }
}
