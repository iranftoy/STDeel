package com.stdeel.core

import io.ktor.client.plugins.timeout
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.serialization.json.*

internal enum class ModelPhase(val label: String, val order: String, val enabled: String) {
    Solve("解题", "solveOrder", "solveEnabled"),
    Book("答案册", "splitOrder", "splitEnabled");

    fun sorted(items: List<Row>) = items.models().sortedBy { it.config.long(order) }

    // Imported IDs can be blank or repeated. Use the actual provider/model pair,
    // and preserve any unknown fields or malformed sibling rows untouched.
    fun change(items: List<Row>, at: Int, to: Int = at, toggle: Boolean = false): List<Row> {
        val sorted = sorted(items).toMutableList()
        val selected = sorted.removeAt(at)
        sorted.add(to, selected)
        return items.map { provider ->
            val children = provider["models"] as? JsonArray ?: return@map provider
            val revised = children.map child@ { config ->
                if (config !is Row) return@child config
                val index = sorted.indexOfFirst { it.provider === provider && it.config === config }
                if (index == -1) return@child config
                if (toggle) {
                    if (index == to) config.withField(enabled, JsonPrimitive(config.str(enabled) == "false")) else config
                } else config.withField(order, JsonPrimitive(index))
            }
            provider.withField("models", JsonArray(revised))
        }
    }
}

internal fun Row.withField(key: String, value: JsonElement): Row = JsonObject(this + (key to value))

internal fun List<Row>.replaceProvider(original: Row?, replacement: Row?): List<Row> {
    if (original == null) return this + listOf(requireNotNull(replacement))
    val index = indexOfFirst { it === original }
    if (index < 0) throw UserFailure("配置已更新，请返回重新选择供应商")
    if (replacement == null && size == 1) throw UserFailure("请至少保留一个供应商")
    return toMutableList().apply {
        if (replacement == null) removeAt(index) else set(index, replacement)
    }
}

internal fun defaultModel(all: List<Row>, children: List<JsonElement>, modelId: String = ""): Row {
    val models = all.models().map { it.config } + children.filterIsInstance<Row>()
    return buildJsonObject {
        put("id", newId())
        put("name", "")
        put("modelId", modelId)
        put("multimodal", false)
        for (phase in ModelPhase.entries) {
            put(phase.enabled, true)
            put(phase.order, (models.maxOfOrNull { it.long(phase.order) } ?: -1L) + 1)
        }
    }
}

// Never forward a saved credential to a new URL. Keep the original string
// intact on an unrelated edit, including legacy URLs with a trailing slash.
internal fun providerEdit(
    original: Row?, name: String, address: String, secret: String, children: List<JsonElement>
): Row {
    val oldUrl = original?.str("baseUrl").orEmpty()
    val oldKey = original?.str("apiKey").orEmpty()
    val same = original != null && oldUrl == address
    val url = if (same) oldUrl else try {
        if (address.isBlank()) throw UserFailure("请填写接口地址")
        endpoint(address)
    } catch (_: Exception) {
        throw UserFailure("请填写有效的 HTTPS 接口地址")
    }
    if (!same && oldKey.isNotBlank() && secret.isBlank()) {
        throw UserFailure("修改接口地址后请重新填写密钥")
    }
    return buildJsonObject {
        original?.forEach { (key, value) -> put(key, value) }
        if (original == null) put("id", newId())
        put("baseUrl", url)
        put("apiKey", if (secret.isBlank() && same) oldKey else secret.trim())
        put("name", name.trim().ifBlank { children.filterIsInstance<Row>().firstOrNull()?.str("modelId") ?: "供应商" })
        put("models", JsonArray(children))
    }
}

internal suspend fun Network.listModelIds(provider: Row): List<String> {
    val root = endpoint(provider.str("baseUrl")).removeSuffix("/chat/completions")
    val response = http.get("$root/models") {
        timeout { requestTimeoutMillis = 15_000 }
        provider.str("apiKey").trim().takeIf { it.isNotEmpty() }?.let { bearerAuth(it) }
    }
    if (!response.status.isSuccess()) throw UserFailure("获取模型失败，HTTP ${response.status.value}")
    val data = json(response.bodyAsText())
    val rows = (data as? Row)?.get("data") as? JsonArray ?: data as? JsonArray
    val ids = rows.orEmpty().mapNotNull {
        when (it) {
            is Row -> it.str("id")
            is JsonPrimitive -> it.contentOrNull
            else -> null
        }
    }.filter { it.isNotBlank() }.distinct().sorted()
    if (ids.isEmpty()) throw UserFailure("接口未列出模型，请手动填写模型 ID")
    return ids
}
