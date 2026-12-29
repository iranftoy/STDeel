package com.stdeel.core

import io.ktor.client.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.utils.io.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

class UserFailure(message: String) : Exception(message)

fun endpoint(raw: String): String {
    val base = raw.trim().trimEnd('/')
    val url = Url(if ("://" in base) base else "https://$base")
    if (url.protocol != URLProtocol.HTTPS || url.host.isBlank() || url.user != null || !url.parameters.isEmpty()) {
        throw UserFailure("请填写 HTTPS 接口地址，不要在地址中附带密钥")
    }
    return url.toString().trimEnd('/')
}

internal fun content(data: String): String {
    val response = json(data) as? Row ?: throw UserFailure("模型返回的内容无法解析")
    if ("error" in response) throw UserFailure("模型服务返回错误，请检查模型和密钥")
    val choice = (response["choices"] as? JsonArray)?.firstOrNull() as? Row ?: return ""
    if (choice.str("finish_reason") in setOf("length", "content_filter")) throw UserFailure("回答被截断，请重试")
    return ((choice["delta"] ?: choice["message"]) as? Row)?.str("content").orEmpty()
}

class Network(injected: HttpClient? = null) : AutoCloseable {
    private val client = lazy {
        injected ?: HttpClient {
            followRedirects = false
            install(HttpTimeout) {
                connectTimeoutMillis = 15000
                socketTimeoutMillis = 120000
                requestTimeoutMillis = 300000
            }
        }
    }

    internal val http by client

    fun bind(base: String, user: String) = runBlocking {
        val response = http.post(endpoint(base) + "/users/register") {
            timeout { requestTimeoutMillis = 8000 }
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("username", user); put("platform", "android") }.toString())
        }
        if (!response.status.isSuccess()) throw UserFailure("账号绑定失败")
        val data = Json.parseToJsonElement(response.bodyAsText()).jsonObject
        data.str("user_id", data.str("id"))
    }

    suspend fun stream(model: Model, question: String, image: String?, timeoutSeconds: Int = 20, emit: suspend (String) -> Unit) {
        val base = endpoint(model.provider.str("baseUrl"))
        val url = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        val payload = buildJsonObject {
            put("model", model.name)
            put("stream", true)
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "system")
                    put("content", "你是思谛学习助手。请用中文分步解题，给出清晰的结论。图片题在首行以「题目：」转写题干。用 Unicode 数学符号表示公式。最后两行依次输出「学科：」后跟学科名、「知识点：」后跟逗号分隔的知识点。")
                }
                addJsonObject {
                    put("role", "user")
                    if (image == null) put("content", question) else putJsonArray("content") {
                        addJsonObject { put("type", "text"); put("text", question.ifBlank { "识别图片中的题目并解答" }) }
                        addJsonObject {
                            put("type", "image_url")
                            putJsonObject("image_url") { put("url", "data:image/jpeg;base64,$image") }
                        }
                    }
                }
            }
        }
        coroutineScope {
            val deadline = launch {
                delay(timeoutSeconds*1000L)
                throw UserFailure("模型在 ${timeoutSeconds} 秒内没有响应")
            }
            try {
                http.preparePost(url) {
                    val key = model.provider.str("apiKey").trim()
                    if (key.isNotEmpty()) bearerAuth(key)
                    contentType(ContentType.Application.Json)
                    setBody(payload.toString())
                }.execute { response ->
                    if (!response.status.isSuccess()) throw UserFailure("模型请求失败，HTTP ${response.status.value}")
                    if (response.contentType()?.match(ContentType.Application.Json) == true) {
                        val body = response.bodyAsText()
                        deadline.cancel()
                        emit(content(body))
                        return@execute
                    }
                    val channel = response.bodyAsChannel()
                    var ended = false
                    while (true) {
                        val line = channel.readUTF8Line() ?: break
                        if (!line.startsWith("data:")) continue
                        val data = line.drop(5).trim()
                        if (data == "[DONE]") { ended = true; break }
                        if (data.isBlank()) continue
                        val part = content(data)
                        if (part.isNotEmpty() || data.contains("\"reasoning_content\"")) deadline.cancel()
                        if (part.isNotEmpty()) emit(part)
                        if (data.contains("\"finish_reason\"") && data.contains("\"stop\"")) ended = true
                    }
                    if (!ended) throw UserFailure("回答传输中断，请重试")
                }
            } finally { deadline.cancel() }
        }
    }
    override fun close() { if (client.isInitialized()) http.close() }
}
