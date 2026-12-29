package com.stdeel.core

import kotlinx.serialization.json.*

fun Row.tags() = (json(str("knowledge_points")) as? JsonArray).orEmpty()
    .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.distinct()

class Records(private val db: Sql) {
    fun list(page: Page, filter: String, limit: Int): List<Row> {
        val term = "%$filter%"
        return when (page) {
            Page.Library -> db.query("""SELECT a.*,p.name AS paper FROM answer_library a
                LEFT JOIN answer_papers p ON a.paper_id=p.id
                WHERE a.question_text LIKE ? OR a.answer LIKE ? OR p.name LIKE ? ORDER BY a.id DESC LIMIT $limit""",term,term,term)
            Page.Knowledge -> db.query("""SELECT * FROM knowledge_mastery WHERE knowledge_point LIKE ? OR subject LIKE ?
                ORDER BY wrong_count DESC,updated_at DESC LIMIT $limit""",term,term)
            else -> db.query("""SELECT * FROM solve_records WHERE question_text LIKE ? OR subject LIKE ?
                OR knowledge_points LIKE ? ORDER BY created_at DESC,id DESC LIMIT $limit""",term,term,term)
        }
    }

    fun match(question: String) = db.query("SELECT * FROM answer_library WHERE question_text=? AND question_text<>'' ORDER BY id DESC LIMIT 1",question).firstOrNull()

    fun save(question: String, text: String, model: String, elapsed: Long, hit: Row? = null): Row = db.transaction {
        val offline = model == "离线计算"
        val points = if (offline) listOf(if (question.contains("²") || question.contains("^2")) "一元二次方程" else "一元一次方程")
            else text.substringAfterLast("知识点：","").split('，',',','、').map { it.trim('*',' ','\n') }
                .filter { it.length in 1..40 }.distinct().take(10)
        val subject = hit?.str("subject") ?: if (offline) "数学" else text.substringAfterLast("学科：","")
            .substringBefore("\n").trim('*',' ').takeIf { it.length in 1..12 } ?: "未分类"
        val tags = hit?.str("knowledge_points") ?: JsonArray(points.map { JsonPrimitive(it) }).toString()
        val id = db.insert("solve_records",listOf("question_text","answer","solution","ai_model","latency_ms","knowledge_points","subject","matched"),
            listOf(question,hit?.str("answer") ?: text,hit?.str("solution").orEmpty(),model,elapsed,tags,subject,if (hit == null) 0 else 1))
        for (point in (hit?.tags() ?: points)) ensurePoint(point,subject)
        db.query("SELECT * FROM solve_records WHERE id=?",id.toString()).single()
    }

    private fun ensurePoint(point: String, subject: String) {
        db.exec("""INSERT INTO knowledge_mastery(knowledge_point,subject) SELECT ?,?
            WHERE NOT EXISTS(SELECT 1 FROM knowledge_mastery WHERE knowledge_point=? AND subject=?)""",point,subject,point,subject)
    }

    fun feedback(id: String, verdict: String): Row = db.transaction {
        val row = db.query("SELECT * FROM solve_records WHERE id=?",id).single()
        val prev = row.str("user_feedback")
        for (point in row.tags()) {
            val subject = row.str("subject")
            ensurePoint(point,subject)
            fun delta(value: String) = (if (verdict == value) 1 else 0) - (if (prev == value) 1 else 0)
            db.exec("""UPDATE knowledge_mastery SET correct_count=max(0,correct_count+?),wrong_count=max(0,wrong_count+?),
                updated_at=strftime('%s','now') WHERE knowledge_point=? AND subject=?""", delta("correct"),delta("wrong"),point,subject)
        }
        db.exec("UPDATE solve_records SET user_feedback=?,action_type=?,synced=0 WHERE id=?",verdict,verdict,id)
        db.query("SELECT * FROM solve_records WHERE id=?",id).single()
    }

    fun collect(row: Row) = db.transaction {
        if (db.query("SELECT id FROM answer_library WHERE question_text=? AND answer=?",row.str("question_text"),row.str("answer")).isEmpty()) {
            db.exec("""INSERT INTO answer_library(question_text,answer,solution,knowledge_points,subject)
                VALUES(?,?,?,?,?)""",row.str("question_text"),row.str("answer"),row.str("solution"),row.str("knowledge_points"),row.str("subject"))
        }
    }
}
