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

private val verdicts = setOf("correct", "partial", "wrong")

// A numeric remote id alone is not an identity. A restored database can contain
// ids from another user or another server. Do not use those to authorize deletes.
internal fun SettingsProvider.syncOwner(): String {
    val id = kv["user_id"].orEmpty()
    if (id.isBlank()) return ""
    val identity = listOf(endpoint(backend()), id, kv["username"].orEmpty())
    return JsonArray(identity.map { JsonPrimitive(it) }).toString().encodeUtf8().sha256().hex()
}

private fun ownerKey(id: Long) = "sync_record_owner_$id"
private fun deleteKey(id: Long) = "sync_delete_owner_$id"
private fun proof(owner: String, row: Row) =
    "$owner:${row.long("id")}:${contentKey(row.str("question_text"), row.long("created_at"))}"

private fun SettingsProvider.legacyOwnerMatches(owner: String): Boolean {
    if (owner.isBlank() || kv["sync_cursor_owner"]?.let { it != owner } == true) return false
    return listOf("user_id", "username", "backend_url", "backend_url_intranet", "backend_use_public").none { key ->
        val previous = kv["${key}_prev"]
        !previous.isNullOrBlank() && previous != kv[key]
    }
}

// Called inside the local record removal transaction. Never overwrite another
// account's queue entry when two servers have assigned the same numeric id.
internal fun SettingsProvider.queueDelete(remoteId: Long, row: Row) {
    require(remoteId > 0 && remoteId == row.long("remote_id"))
    val owner = syncOwner()
    val verified = kv[ownerKey(remoteId)]
    val existing = db.query("SELECT id FROM pending_deletes WHERE remote_id=?", remoteId.toString())
    if (owner.isBlank()) {
        // The user can remove an unbound local record. Keep an explicitly
        // unowned marker so a later sign-in cannot inherit its DELETE.
        if (existing.isEmpty()) {
            kv.set(deleteKey(remoteId), "")
            db.exec("INSERT INTO pending_deletes(remote_id) VALUES(?)", remoteId)
        }
        return
    }
    if ((verified?.let { it != proof(owner, row) } ?: !legacyOwnerMatches(owner)) ||
        (existing.isNotEmpty() && kv[deleteKey(remoteId)] != owner)) {
        throw UserFailure("无法确认这条云端记录的归属，请先重新绑定原账号并同步")
    }
    kv.set(deleteKey(remoteId), owner)
    if (existing.isEmpty()) db.exec("INSERT INTO pending_deletes(remote_id) VALUES(?)", remoteId)
}

private fun Row.checkUser(user: String) {
    if ("user_id" in this && str("user_id") != user) throw UserFailure("服务端返回了其他账号的记录")
}

private fun Sql.merge(item: Row, protectedIds: Set<Long>): Pair<Row, Boolean> {
    val id = item.long("id")
    val q = item.str("question_text")
    if (id <= 0 || q.isBlank()) throw UserFailure("云端记录缺少编号或题目")
    val time = Instant.parse(item.str("created_at")).epochSeconds
    val rawAction = item.str("action_type").ifBlank { item.str("status") }
    val feedback = item.str("user_feedback").takeIf { it in verdicts } ?: rawAction.takeIf { it in verdicts }
    val action = if (rawAction in listOf("retry","detail")) rawAction else feedback ?: rawAction
    val byId = query("SELECT * FROM solve_records WHERE remote_id=?", id.toString())
    val existing = if (byId.isNotEmpty()) {
        val row = byId.single()
        if (row.long("created_at") != time || contentKey(row.str("question_text"), time) != contentKey(q, time))
            throw UserFailure("云端编号对应的题目已变化")
        row
    } else {
        // The sync protocol deduplicates on normalized question and solve time,
        // independent of later changes to the answer or feedback.
        val matches = query("SELECT * FROM solve_records WHERE created_at=?", time.toString()).filter {
            contentKey(it.str("question_text"), time) == contentKey(q, time)
        }
        if (matches.size > 1) throw UserFailure("同一时间存在多条相同题干，已保留本地记录")
        matches.firstOrNull()
    }
    if (existing != null) {
        if (existing.long("synced") == 1L && id !in protectedIds) {
            exec("UPDATE solve_records SET remote_id=? WHERE id=?", id, existing.long("id"))
            if (feedback != null) exec("UPDATE solve_records SET user_feedback=?,action_type=? WHERE id=?",
                feedback, action.ifBlank { feedback }, existing.long("id"))
        }
        return existing to false
    }
    val local = insert("solve_records",listOf("question_text","answer","solution","ai_model","created_at","knowledge_points","subject",
        "user_feedback","action_type","remote_id","latency_ms","tokens_used","synced","matched"),
        listOf(q,item.str("answer"),item.str("solution"),item.str("ai_model"),time,
            (item["knowledge_points"] as? JsonArray)?.toString() ?: "[]",item.str("subject").ifBlank { "未分类" },
            feedback ?: "none",action.ifBlank { feedback ?: "solve" },id,item.long("latency_ms"),
            item.long("tokens_used"),1,if (item.str("matched")=="true") 1 else 0))
    return query("SELECT * FROM solve_records WHERE id=?",local.toString()).single() to true
}

internal fun Sql.receive(item: Row): Boolean {
    if (query("SELECT id FROM pending_deletes WHERE remote_id=?",item.str("id")).isNotEmpty()) return false
    return merge(item, emptySet()).second
}

// Legacy single-record API. Only inspect contracted containers, never incidental
// fields such as user.id, and never pick the first of several ids.
private fun singleId(body: JsonElement, user: String): Long? {
    val root = body as? Row
    val data = root?.get("data") as? Row
    root?.checkUser(user)
    data?.checkUser(user)
    val ids = root?.get("ids") ?: data?.get("ids") ?: root?.get("items") ?: data?.get("items")
        ?: (root?.get("data") as? JsonArray) ?: (body as? JsonArray)
    val one = if (ids == null) root?.get("id") ?: data?.get("id") else (ids as? JsonArray)?.singleOrNull()
    val id = if (one is Row) {
        one.checkUser(user)
        one["id"]
    } else one
    return (id as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }
}

private class Progress {
    var up = 0
    var down = 0
    var failed = 0
    var removed = 0
    val warnings = mutableListOf<String>()
    val uploaded = mutableSetOf<Long>()
    val tombstones = mutableSetOf<Long>()
    fun failure(operation: String, error: Exception) {
        if (error is CancellationException) throw error
        failed++
        if (warnings.size < 8) warnings.add(operation + " " + ((error as? UserFailure)?.message ?: "数据或连接异常"))
    }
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

    suspend fun uploadAnswer(entry:Entry) {
        if (user.isBlank()) throw UserFailure("请先绑定账号")
        val response=http.post(endpoint(settings.backend())+"/answer-library") {
            contentType(ContentType.Application.Json)
            setBody(JsonObject(entry.payload()+("user_id" to JsonPrimitive(user))).toString())
        }
        if (!response.status.isSuccess()) throw UserFailure("答案上传失败")
    }

    suspend fun match(question:String): Row? {
        if (user.isBlank()) return null
        val response=http.post(endpoint(settings.backend())+"/answer-library/match") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("user_id",user); put("question_text",question); put("question_hash",questionHash(question))
            }.toString())
        }.obj()
        if (response.str("hit")!="true" || (response.str("similarity").toDoubleOrNull() ?: 0.0)<.85) return null
        val row=response["answer"] as? Row ?: return null
        if (row.str("answer").isBlank()) return null
        return JsonObject(row + mapOf("knowledge_points" to JsonPrimitive(
            (row["knowledge_points"] as? JsonArray)?.toString() ?: row.str("knowledge_points","[]"))))
    }

    private val owner = settings.syncOwner()

    private fun checkBinding() {
        if (settings.syncOwner() != owner) throw UserFailure("账号或后端已切换，请重新同步")
    }

    private suspend fun flushDeletes(report: Progress) {
        for (item in db.query("SELECT DISTINCT remote_id FROM pending_deletes")) {
            val id = item.long("remote_id")
            report.tombstones.add(id) // Suppress stale pulls even after a successful DELETE.
            try {
                checkBinding()
                val queued = settings.kv[deleteKey(id)]
                if (id <= 0 || (queued?.let { it != owner } ?: !settings.legacyOwnerMatches(owner)))
                    throw UserFailure("待删除记录归属不明，已保留")
                if (db.query("SELECT id FROM solve_records WHERE remote_id=?", id.toString()).isNotEmpty())
                    throw UserFailure("本地已恢复该记录，已跳过云端删除")
                if (queued == null) db.transaction { settings.kv.set(deleteKey(id), owner) }
                val response = http.delete("$path/$id") {
                    contentType(ContentType.Application.Json)
                    setBody(buildJsonObject { put("user_id", user) }.toString())
                }
                if (!response.status.isSuccess()) throw UserFailure("HTTP ${response.status.value}")
                checkBinding()
                db.exec("DELETE FROM pending_deletes WHERE remote_id=?", id)
            } catch (e: Exception) { report.failure("删除 #$id", e) }
        }
    }

    private suspend fun uploadOne(row: Row): Long? {
        val fields = payload(row, device) - "client_ref" - "content_key"
        val response = http.post(path) {
            contentType(ContentType.Application.Json)
            setBody(JsonObject(fields + ("user_id" to JsonPrimitive(user))).toString())
        }
        if (!response.status.isSuccess()) throw UserFailure("HTTP ${response.status.value}")
        return singleId(Json.parseToJsonElement(response.bodyAsText()), user)
    }

    private suspend fun batch(rows: List<Row>): Map<String, Long>? {
        val response = http.post("$path/bulk") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("user_id", user)
                put("device_id", device)
                put("records", JsonArray(rows.map { payload(it, device) }))
            }.toString())
        }
        // Never replay a batch as single inserts after a timeout or 5xx: it
        // could already have been committed by the server.
        if (response.status.value in listOf(404, 405)) return null
        val body = response.obj()
        body.checkUser(user)
        val rejected = (body["failed"] as? JsonArray).orEmpty().filterIsInstance<Row>().map { it.str("client_ref") }.toSet()
        val accepted = (body["items"] as? JsonArray).orEmpty().filterIsInstance<Row>()
        return accepted.groupBy { it.str("client_ref") }.mapNotNull { (ref, answers) ->
            val item = answers.singleOrNull() ?: return@mapNotNull null
            item.checkUser(user)
            val id = item.long("id")
            if (id <= 0 || ref in rejected || item.str("status") in listOf("failed","error")) null else ref to id
        }.toMap()
    }

    private fun acknowledge(row: Row, remote: Long, report: Progress) {
        checkBinding()
        db.transaction {
            val local = row.long("id")
            if (remote in report.tombstones || db.query("SELECT id FROM solve_records WHERE remote_id=? AND id<>?",
                    remote.toString(), local.toString()).isNotEmpty()) throw UserFailure("云端编号重复或待删除")
            // The network call can suspend while an edit or deletion happens.
            if (db.query("SELECT * FROM solve_records WHERE id=?",local.toString()).singleOrNull() != row)
                throw UserFailure("本地记录已变更，将在下次重试")
            db.exec("UPDATE solve_records SET synced=1,remote_id=? WHERE id=?", remote, local)
            settings.kv.set(ownerKey(remote), proof(owner,row))
        }
        report.uploaded.add(remote)
        report.up++
    }

    private suspend fun push(report: Progress) {
        var last = 0L
        var legacy = false
        while (true) {
            checkBinding()
            val pending = db.query("SELECT * FROM solve_records WHERE id>? AND synced=0 ORDER BY id LIMIT 100",last.toString())
            if (pending.isEmpty()) return
            last = pending.last().long("id")
            val rows = pending.filter { row ->
                val id = row.long("remote_id")
                val known = if (id > 0) settings.kv[ownerKey(id)] else null
                val safe = known == null || known == proof(owner,row)
                if (!safe) report.failure("上传", UserFailure("记录属于其他账号或服务端，已保留在本地"))
                safe
            }
            if (rows.isEmpty()) continue
            val ids = if (legacy) null else batch(rows)
            legacy = ids == null
            for (row in rows) {
                val key = row.long("id")
                try {
                    checkBinding()
                    val id = if (ids == null) uploadOne(row) else ids["$device:$key"]
                    acknowledge(row, id ?: throw UserFailure("未返回唯一记录编号"), report)
                } catch (e: Exception) { report.failure("上传 #$key", e) }
            }
        }
    }

    private suspend fun fetch(cursor: String, stamp: String?, legacy: Boolean): HttpResponse = http.get(path) {
        parameter("user_id",user)
        if (legacy) {
            parameter("correct_days",30)
            parameter("wrong_days",90)
        } else {
            if (stamp == null) parameter("all",1) else parameter("updated_since",stamp)
            parameter("include_deleted",1)
            parameter("limit",200)
            if (cursor.isNotBlank()) parameter("cursor",cursor)
        }
    }

    private fun apply(item: Row, report: Progress): Boolean {
        item.checkUser(user)
        val remote = item.long("id")
        if (remote in report.tombstones) return false
        return db.transaction {
            val (row, created) = db.merge(item, report.uploaded)
            val known = settings.kv[ownerKey(row.long("remote_id"))]
            if (!created && known != null && known != proof(owner,row))
                throw UserFailure("云端编号已关联其他账号，原记录已保留")
            if (row.long("synced") == 1L) settings.kv.set(ownerKey(remote),proof(owner,row))
            created
        }
    }

    private suspend fun pull(report: Progress) {
        val checkpoint = if (settings.kv["sync_cursor_owner"] == owner) settings.kv["last_sync_at"]?.takeIf {
            runCatching { Instant.parse(it) }.isSuccess
        } else null
        val cursors = mutableSetOf<String>()
        val seen = mutableSetOf<Long>()
        val deleted = mutableSetOf<Long>()
        var cursor = ""
        var serverTime: String? = null
        val failuresBeforePull = report.failed
        do {
            checkBinding()
            if (!cursors.add(cursor)) throw UserFailure("同步分页游标重复")
            var response = fetch(cursor, checkpoint, false)
            val legacy = cursor.isEmpty() && response.status.value in listOf(400,404,405)
            if (legacy) response = fetch("",null,true)
            val page = response.obj()
            checkBinding()
            page.checkUser(user)
            val items = page["items"] as? JsonArray ?: throw UserFailure("下行缺少记录列表")
            for (item in items) {
                try {
                    val row = item.jsonObject
                    seen.add(row.long("id"))
                    if (apply(row, report)) report.down++
                } catch (e: Exception) { report.failure("下行记录", e) }
            }
            if (legacy) return
            if ("deleted" in page) {
                for (value in page.getValue("deleted").jsonArray) {
                    val id = value.jsonPrimitive.longOrNull
                    if (id == null || id <= 0) throw UserFailure("云端删除列表无效")
                    deleted.add(id)
                }
            }
            if (serverTime == null) serverTime = page.str("server_time").takeIf { it.isNotBlank() }
            if (page["next_cursor"] != null && page["next_cursor"] !is JsonPrimitive)
                throw UserFailure("同步分页游标无效")
            cursor = page.str("next_cursor")
        } while (cursor.isNotBlank())

        // A partial or inconsistent page must not remove local data or move
        // the checkpoint past items we could not import.
        if (report.failed != failuresBeforePull) return
        checkBinding()
        val stamp = serverTime
        if (stamp != null && checkpoint != null && Instant.parse(stamp) < Instant.parse(checkpoint))
            throw UserFailure("云端时间回退，已保留原同步位置")
        if (stamp != null) Instant.parse(stamp)
        val removed = db.transaction {
            var count = 0
            for (id in deleted) {
                if (id in report.tombstones) continue
                if (id in seen || id in report.uploaded) throw UserFailure("云端返回了互相冲突的删除记录")
                val matches = db.query("SELECT * FROM solve_records WHERE remote_id=?",id.toString())
                if (matches.isEmpty()) continue
                val local = matches.single()
                if (local.long("synced") != 1L || settings.kv[ownerKey(id)] != proof(owner,local))
                    throw UserFailure("未确认删除记录的归属或仍有本地修改")
                db.exec("DELETE FROM solve_records WHERE id=? AND synced=1 AND remote_id=?",local.long("id"),id)
                count++
            }
            if (stamp != null) {
                settings.kv.set("last_sync_at", stamp)
                settings.kv.set("sync_cursor_owner", owner)
            }
            count
        }
        report.removed = removed
    }

    private fun log(summary: String, report: Progress) {
        val detail = report.warnings.joinToString("；")
        val log = buildJsonObject {
            put("id",newId())
            put("timestamp",now())
            put("source","后端同步")
            put("code","同步异常")
            put("summary","$summary\n$detail")
            put("detail",detail)
        }
        db.transaction {
            val previous = json(settings.kv["fault_logs_json"].orEmpty()) as? JsonArray
            settings.kv.set("fault_logs_json",JsonArray(listOf(log) + previous.orEmpty().take(99)).toString())
        }
    }

    suspend fun run(): String {
        if (user.isBlank() || device.isBlank()) throw UserFailure("请先绑定账号")
        val report = Progress()
        var interrupted = false
        try {
            flushDeletes(report)
            push(report)
            pull(report)
        } catch (e: Exception) {
            interrupted = true
            report.failure("同步中断", e)
        }
        val summary = buildString {
            if (interrupted) append("同步中断，")
            append("上传 ${report.up} 条，新增 ${report.down} 条，失败 ${report.failed} 条")
            if (report.removed > 0) append("，移除 ${report.removed} 条")
        }
        if (report.failed > 0) {
            try { log(summary, report) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { return "$summary，故障明细写入失败" }
        }
        return summary
    }
}
