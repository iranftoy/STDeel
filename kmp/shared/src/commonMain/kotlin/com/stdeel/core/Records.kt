package com.stdeel.core

import kotlinx.serialization.json.*
import okio.ByteString.Companion.encodeUtf8

fun questionHash(text: String) = if (text.isBlank()) "" else text.trim().replace(Regex("""\s+""")," ").encodeUtf8().sha256().hex()

data class Entry(val question: String,val answer: String,val solution: String="",
                 val points: List<String> = emptyList(),val subject: String="未分类",val number: Long?=null)

fun Entry.payload() = buildJsonObject {
    put("question_text",question)
    put("question_hash",questionHash(question))
    put("answer",answer)
    put("solution",solution)
    put("subject",subject)
    put("knowledge_points",JsonArray(points.map { JsonPrimitive(it) }))
    number?.let { put("question_no",it) }
}

fun Row.tags() = ((this["knowledge_points"] as? JsonArray) ?: (json(str("knowledge_points")) as? JsonArray)).orEmpty()
    .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.distinct()

class Records(private val db: Sql) {
    fun list(page: Page, filter: String, limit: Int, subjectFilter: String="", mistakes: Boolean=false): List<Row> {
        val term = "%$filter%"
        return when (page) {
            Page.Library -> db.query("""SELECT a.*,p.name AS paper FROM answer_library a
                LEFT JOIN answer_papers p ON a.paper_id=p.id
                WHERE a.question_text LIKE ? OR a.answer LIKE ? OR p.name LIKE ? ORDER BY a.id DESC LIMIT $limit""",term,term,term)
            Page.Knowledge -> db.query("""SELECT * FROM knowledge_mastery WHERE (knowledge_point LIKE ? OR subject LIKE ?)
                AND (?='' OR subject=?) ORDER BY wrong_count DESC,updated_at DESC LIMIT $limit""",term,term,subjectFilter,subjectFilter)
            else -> db.query("""SELECT * FROM solve_records WHERE (question_text LIKE ? OR subject LIKE ?
                OR knowledge_points LIKE ? OR answer LIKE ?) AND (?='0' OR user_feedback IN ('wrong','partial'))
                ORDER BY created_at DESC,id DESC LIMIT $limit""",term,term,term,term,if (mistakes) "1" else "0")
        }
    }

    fun match(question: String) = db.query("""SELECT * FROM answer_library WHERE question_text<>'' AND
        (question_text=? OR question_hash=?) ORDER BY id DESC LIMIT 1""",question,questionHash(question)).firstOrNull()

    fun subjects() = db.query("SELECT DISTINCT subject FROM knowledge_mastery ORDER BY subject").map { it.str("subject") }
    fun mastery(subject: String) = db.query("""SELECT knowledge_point,subject,correct_count,wrong_count
        FROM knowledge_mastery WHERE (?='' OR subject=?) ORDER BY wrong_count DESC,correct_count DESC""",subject,subject)

    fun categorize(point: String, from: String, to: String) = db.transaction {
        require(to.isNotBlank() && to.length<=40)
        if (from==to) return@transaction
        val rows=db.query("SELECT * FROM knowledge_mastery WHERE knowledge_point=? AND subject=?",point,from)
        if (rows.isEmpty()) return@transaction
        ensurePoint(point,to)
        val id=db.query("SELECT id FROM knowledge_mastery WHERE knowledge_point=? AND subject=? LIMIT 1",point,to).single().long("id")
        db.exec("""UPDATE knowledge_mastery SET correct_count=correct_count+?,wrong_count=wrong_count+?,
            updated_at=strftime('%s','now') WHERE id=?""",rows.sumOf { it.long("correct_count") },rows.sumOf { it.long("wrong_count") },id)
        db.exec("DELETE FROM knowledge_mastery WHERE knowledge_point=? AND subject=?",point,from)
        // A question may cover multiple subjects. Store per-point routing for future feedback.
        val kv=KeyValueStore(db)
        kv.set("knowledge_route_"+questionHash(JsonArray(listOf(JsonPrimitive(from),JsonPrimitive(point))).toString()),to)
    }

    fun save(question: String, text: String, model: String, elapsed: Long, hit: Row? = null, imagePath: String="", revisit: Row?=null, action: String="solve"): Row = db.transaction {
        saveOne(Entry(question,text), model, elapsed, hit, imagePath, revisit, action)
    }

    internal fun saveBatch(entries: List<Pair<Entry, Row?>>, model: String, elapsed: Long, path: String,
                           previous: Row?, action: String): List<Row> = db.transaction {
        require(entries.isNotEmpty() && (previous == null || entries.size == 1))
        entries.map { (entry,hit) -> saveOne(entry,model,elapsed,hit,path,previous,action) }
    }

    private fun saveOne(entry: Entry, model: String, elapsed: Long, hit: Row?, imagePath: String,
                        revisit: Row?, action: String): Row {
        val subject = hit?.str("subject") ?: entry.subject
        val points = hit?.tags() ?: entry.points
        val tags = JsonArray(points.map { JsonPrimitive(it) }).toString()
        val id = if (revisit != null) {
            val existing=db.query("SELECT * FROM solve_records WHERE id=?",revisit.str("id")).single()
            // Never change the key, time, original image or feedback when retrying.
            val oldTags=existing.tags()
            val revisedTags=if (oldTags.isEmpty()) tags else existing.str("knowledge_points")
            val revisedSubject=if (oldTags.isEmpty()) subject else existing.str("subject")
            db.exec("""UPDATE solve_records SET answer=?,solution=?,ai_model=?,latency_ms=?,matched=0,
                knowledge_points=?,subject=?,action_type=?,synced=0 WHERE id=?""",
                entry.answer,entry.solution,model,elapsed,revisedTags,revisedSubject,action,existing.long("id"))
            existing.long("id")
        } else db.insert("solve_records",listOf("question_text","answer","solution","ai_model","latency_ms","knowledge_points","subject","matched","image_path"),
            listOf(entry.question,hit?.str("answer") ?: entry.answer,hit?.str("solution") ?: entry.solution,model,elapsed,tags,subject,if (hit == null) 0 else 1,imagePath))
        val record=db.query("SELECT * FROM solve_records WHERE id=?",id.toString()).single()
        for (point in record.tags()) ensurePoint(point,subjectOf(record,point))
        return record
    }

    private fun subjectOf(row: Row, point: String): String {
        val kv=KeyValueStore(db)
        var current=row.str("subject")
        val seen=mutableSetOf<String>()
        while (seen.add(current)) {
            if (db.query("SELECT id FROM knowledge_mastery WHERE knowledge_point=? AND subject=?",point,current).isNotEmpty()) break
            val key=questionHash(JsonArray(listOf(JsonPrimitive(current),JsonPrimitive(point))).toString())
            current=kv["knowledge_route_"+key] ?: break
        }
        return current
    }

    private fun ensurePoint(point: String, subject: String) {
        db.exec("""INSERT INTO knowledge_mastery(knowledge_point,subject) SELECT ?,?
            WHERE NOT EXISTS(SELECT 1 FROM knowledge_mastery WHERE knowledge_point=? AND subject=?)""",point,subject,point,subject)
    }

    fun feedback(id: String, verdict: String): Row = db.transaction {
        require(verdict in setOf("correct","partial","wrong","none"))
        val row = db.query("SELECT * FROM solve_records WHERE id=?",id).single()
        val prev = row.str("user_feedback")
        for (point in row.tags()) {
            val subject = subjectOf(row,point)
            ensurePoint(point,subject)
            fun delta(value: String) = (if (verdict == value || verdict == "partial") 1 else 0) - (if (prev == value || prev == "partial") 1 else 0)
            db.exec("""UPDATE knowledge_mastery SET correct_count=max(0,correct_count+?),wrong_count=max(0,wrong_count+?),
                updated_at=strftime('%s','now') WHERE knowledge_point=? AND subject=?""", delta("correct"),delta("wrong"),point,subject)
        }
        db.exec("UPDATE solve_records SET user_feedback=?,action_type=?,synced=0 WHERE id=?",verdict,verdict,id)
        db.query("SELECT * FROM solve_records WHERE id=?",id).single()
    }

    fun delete(row: Row) = db.transaction {
        val existing = db.query("SELECT * FROM solve_records WHERE id=?",row.str("id")).single()
        val remote = existing.long("remote_id")
        if (remote>0) SettingsProvider(db).queueDelete(remote,existing)
        db.exec("DELETE FROM solve_records WHERE id=?",existing.long("id"))
    }

    fun collect(row: Row) = add(Entry(row.str("question_text"),row.str("answer"),row.str("solution"),row.tags(),row.str("subject")))

    fun add(entry: Entry, paper: String=""): Boolean = db.transaction {
        require(entry.answer.isNotBlank() && (entry.question.isNotBlank() || (paper.isNotBlank() && entry.number!=null)))
        val paperId=if (paper.isBlank()) null else
            db.query("SELECT id FROM answer_papers WHERE name=? ORDER BY id LIMIT 1",paper).firstOrNull()?.long("id")
                ?: db.insert("answer_papers",listOf("name","subject"),listOf(paper,entry.subject))
        if (db.query("""SELECT id FROM answer_library WHERE question_text=? AND answer=? AND solution=? AND
            IFNULL(paper_id,0)=CAST(? AS INTEGER) AND IFNULL(question_no,0)=CAST(? AS INTEGER)""",
            entry.question,entry.answer,entry.solution,(paperId ?: 0).toString(),(entry.number ?: 0).toString()).isNotEmpty()) return@transaction false
        db.exec("""INSERT INTO answer_library(question_text,question_hash,answer,solution,knowledge_points,subject,paper_id,question_no)
            VALUES(?,?,?,?,?,?,?,?)""",entry.question,questionHash(entry.question),entry.answer,entry.solution,
            entry.payload()["knowledge_points"].toString(),entry.subject,paperId,entry.number)
        true
    }
}
