package com.stdeel.core

import kotlin.time.Clock
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

fun newId() = Uuid.random().toString()
fun now() = Clock.System.now().toString()

fun providers(element: JsonElement?, depth: Int = 0): List<Row> {
    if (depth > 24) return emptyList()
    return when (element) {
        is JsonArray -> element.flatMap { providers(it, depth + 1) }
        is JsonObject -> {
            val models = element["models"] as? JsonArray
            val url = element.str("baseUrl", element.str("base_url"))
            if (url.isEmpty() && "apiKey" !in element && "baseUrl" !in element) {
                return element.values.flatMap { providers(it, depth + 1) }
            }
            val list = models ?: buildJsonArray {
                val model = element.str("modelId", element.str("model"))
                if (model.isNotBlank()) add(buildJsonObject {
                    put("id", element.str("id", newId()))
                    put("name", element.str("name", model))
                    put("modelId", model)
                    put("multimodal", element.str("multimodal") == "true")
                    put("solveEnabled", element.str("enabled") != "false")
                })
            }
            listOf(buildJsonObject {
                element.forEach { (key, value) -> put(key, value) }
                put("id", element.str("id", newId()))
                put("name", element.str("name", "导入供应商"))
                put("baseUrl", url)
                put("apiKey", element.str("apiKey", element.str("api_key")))
                put("models", list)
            })
        }
        else -> emptyList()
    }
}

class Model(val provider: Row, val config: Row) {
    val name = config.str("modelId")
    val label = provider.str("name") + " · " + config.str("name", name)
    val vision = config.str("multimodal") == "true"
    val enabled = config.str("solveEnabled") != "false"
    val ready = enabled && name.isNotBlank() && provider.str("baseUrl").isNotBlank()
}

fun List<Row>.models() = flatMap { p ->
    (p["models"] as? JsonArray).orEmpty().filterIsInstance<Row>().map { Model(p, it) }
}.sortedBy { it.config.long("solveOrder") }

class SettingsProvider(val db: Sql, val kv: KeyValueStore = KeyValueStore(db)) {
    fun saveModels(items: List<Row>) = db.transaction {
        require(items.isNotEmpty())
        kv.set(MODELS, JsonArray(items).toString())
    }

    fun setUsername(name: String) = db.transaction {
        require(name.isNotBlank())
        if (kv["username"] != name.trim()) {
            kv.set("user_id", "")
            kv.set("username", name.trim())
        }
    }

    fun backend(): String {
        val public = kv["backend_url"].orEmpty()
        val local = kv["backend_url_intranet"].orEmpty()
        val urls = if (kv["backend_use_public"] in listOf("false", "0")) listOf(local, public) else listOf(public, local)
        return (urls.firstOrNull { it.isNotBlank() } ?: "https://api.stdeel.com/api/v1").trimEnd('/')
    }

    fun load(legacy: () -> Map<String,String>, binding: (String, String) -> String): String {
        db.openSchema()
        kv.migrate(legacy)
        val raw = kv[MODELS]
        db.transaction {
            if (kv["device_id"].isNullOrBlank()) kv.set("device_id", newId())
            if (raw != null && providers(json(raw)).isEmpty()) kv.set("ai_combos_json_corrupt", raw)
        }
        return DataIntegrityService(this).run(binding)
    }
}

class DataIntegrityService(private val settings: SettingsProvider) {
    fun run(binding: (String, String) -> String): String {
        val db = settings.db
        val kv = settings.kv
        val user = kv["username"].orEmpty()
        val timestamp = now()
        db.transaction {
            kv.set("integrity_snapshot_json", buildJsonObject {
                put("at", timestamp)
                put("ai_combos", kv[MODELS])
                for (key in listOf("username","device_id","user_id")) put(key, kv[key])
            }.toString())
        }
        val counts = tables.map { table ->
            try { db.query("SELECT COUNT(*) AS n FROM $table").single().long("n").toString() }
            catch (_: Exception) { "不可读" }
        }
        val issues = mutableListOf<String>()
        if ("不可读" in counts) issues += "数据表读取失败"
        if (providers(json(kv[MODELS].orEmpty())).models().none { it.name.isNotBlank() }) {
            issues += if (kv[MODELS] == null) "尚未配置模型" else "模型配置异常，原文已保留"
        }
        if (user.isNotBlank() && kv["user_id"].isNullOrBlank()) {
            val id = try { binding(settings.backend(), user) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { "" }
            if (id.isBlank()) issues += "账号待重新绑定，将在下次启动重试"
            else db.transaction { kv.set("user_id", id) }
        }
        val report = "解题 ${counts[0]} · 知识点 ${counts[1]} · 答案 ${counts[2]} · 卷次 ${counts[3]}\n" +
            "待删除 ${counts[4]} · 设置 ${counts[5]}\n" +
            (if (issues.isEmpty()) "核查通过" else issues.joinToString("；"))
        val log = buildJsonObject {
            put("id", newId())
            put("source", "数据完整性核查")
            put("timestamp", timestamp)
            put("code", if (issues.isEmpty()) "0" else "核查提示")
            put("summary", report)
            put("detail", "")
        }
        val previous = json(kv["fault_logs_json"].orEmpty()) as? JsonArray
        db.transaction { kv.set("fault_logs_json", JsonArray(listOf(log) + previous.orEmpty().take(99)).toString()) }
        return report
    }
}
