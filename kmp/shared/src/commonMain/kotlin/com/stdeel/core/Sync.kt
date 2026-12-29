package com.stdeel.core

import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*
import okio.ByteString.Companion.encodeUtf8
import kotlin.time.Instant

internal fun contentKey(q: String, seconds: Long): String {
    val normalized = q.trim().replace(Regex("""\s+""")," ")
    return "$normalized|${seconds*1000}".encodeUtf8().sha256().hex()
}

private fun payload(row: Row, device: String) = buildJsonObject {
    put("local_id",row.long("id"))
    put("client_ref","$device:${row.long("id")}")
    put("content_key",contentKey(row.str("question_text"),row.long("created_at")))
    put("created_at",Instant.fromEpochSeconds(row.long("created_at")).toString())
    put("knowledge_points",json(row.str("knowledge_points")) as? JsonArray ?: JsonArray(emptyList()))
    put("matched",row.long("matched")==1L)
    for (key in listOf("question_text","answer","solution","ai_model","latency_ms","tokens_used",
        "action_type","user_feedback","image_path","subject")) put(key,row.getValue(key))
}

// Bring in missing records without overwriting local answers or unsent feedback.
internal fun Sql.receive(item: Row): Boolean {
    val id = item.long("id")
    val q = item.str("question_text")
    if (id<=0 || q.isBlank()) throw UserFailure("云端记录缺少编号或题目")
    if (query("SELECT id FROM pending_deletes WHERE remote_id=?",id.toString()).isNotEmpty()) return false
    val time = Instant.parse(item.str("created_at")).epochSeconds
    val existing = query("""SELECT * FROM solve_records WHERE remote_id=? OR
        (question_text=? AND created_at=? AND answer=?) LIMIT 1""",id.toString(),q,time.toString(),item.str("answer")).firstOrNull()
    if (existing != null) {
        if (existing.str("question_text")==q && existing.long("created_at")==time) {
            exec("UPDATE solve_records SET remote_id=? WHERE id=?",id,existing.long("id"))
            val feedback = item.str("user_feedback")
            if (existing.long("synced")==1L && feedback in listOf("correct","wrong","partial")) {
                exec("UPDATE solve_records SET user_feedback=?,action_type=? WHERE id=?",feedback,feedback,existing.long("id"))
            }
        }
        return false
    }
    insert("solve_records",listOf("question_text","answer","solution","ai_model","created_at","knowledge_points","subject",
        "user_feedback","action_type","remote_id","latency_ms","tokens_used","synced","matched"),
        listOf(q,item.str("answer"),item.str("solution"),item.str("ai_model"),time,
            (item["knowledge_points"] as? JsonArray)?.toString() ?: "[]",item.str("subject","未分类"),
            item.str("user_feedback","none"),item.str("action_type","solve"),id,item.long("latency_ms"),
            item.long("tokens_used"),1,if (item.str("matched")=="true") 1 else 0))
    return true
}

class Sync(private val settings: SettingsProvider,private val http: HttpClient) {
    private val db = settings.db
    private val user = settings.kv["user_id"].orEmpty()
    private val device = settings.kv["device_id"].orEmpty()
    private val path = endpoint(settings.backend()) + "/solve-records"

    private suspend fun HttpResponse.obj(): Row {
        if (!status.isSuccess()) throw UserFailure("同步失败，HTTP ${status.value}")
        return Json.parseToJsonElement(bodyAsText()).jsonObject
    }

    suspend fun run(): String {
        if (user.isBlank() || device.isBlank()) throw UserFailure("请先绑定账号")
        var up = 0
        var down = 0
        var failed = 0
        var last = 0L
        try {
            while (true) {
                val rows = db.query("SELECT * FROM solve_records WHERE id>? AND synced=0 ORDER BY id LIMIT 100",last.toString())
                if (rows.isEmpty()) break
                last = rows.last().long("id")
                val sent = rows.associateBy { "$device:${it.long("id")}" }
                val result = http.post("$path/bulk") {
                    contentType(ContentType.Application.Json)
                    setBody(buildJsonObject {
                        put("user_id",user)
                        put("device_id",device)
                        put("records",JsonArray(rows.map { payload(it,device) }))
                    }.toString())
                }.obj()
                val ids = (result["items"] as? JsonArray).orEmpty().filterIsInstance<Row>()
                    .filter { it.long("id")>0 }.associate { it.str("client_ref") to it.long("id") }
                db.transaction {
                    for ((ref,row) in sent) {
                        val remote = ids[ref]
                        if (remote==null) { failed++; continue }
                        db.exec("UPDATE solve_records SET synced=1,remote_id=? WHERE id=? AND user_feedback=?",
                            remote,row.long("id"),row.str("user_feedback"))
                        up++
                    }
                }
            }
            val cursors = mutableSetOf<String>()
            var cursor = ""
            do {
                check(cursors.add(cursor))
                val response = http.get(path) {
                    parameter("user_id",user)
                    parameter("limit",200)
                    parameter("all",1)
                    if (cursor.isNotEmpty()) parameter("cursor",cursor)
                }.obj()
                for (item in response.getValue("items").jsonArray) {
                    try { if (db.transaction { db.receive(item.jsonObject) }) down++ }
                    catch (_: Exception) { failed++ }
                }
                cursor = response.str("next_cursor")
            } while (cursor.isNotBlank())
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { return "同步中断，已上传 $up 条，新增 $down 条，请稍后重试" }
        return "上传 $up 条，新增 $down 条，失败 $failed 条"
    }
}
