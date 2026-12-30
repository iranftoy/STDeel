package com.stdeel.core

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

data class BackendConfig(
    val publicUrl: String = "",
    val intranetUrl: String = "",
    val usePublic: Boolean = true
) {
    // Keep both legacy fields, including an intentionally blank one. Only the
    // effective destination falls back to the other channel or built-in URL.
    val active: String get() {
        val selected = if (usePublic) publicUrl else intranetUrl
        val other = if (usePublic) intranetUrl else publicUrl
        return selected.ifBlank { other }.ifBlank { "https://api.stdeel.com/api/v1" }.trim().trimEnd('/')
    }
}

fun SettingsProvider.backendConfig() = BackendConfig(
    kv["backend_url"].orEmpty(),
    kv["backend_url_intranet"].orEmpty(),
    kv["backend_use_public"] !in listOf("false", "0")
)

private fun backendAddress(raw: String): String {
    val value = raw.trim()
    val authority = value.substringAfter("://").substringBefore('/')
    if (value.isNotBlank() && value.none { it.isWhitespace() || it in "?#\\" } &&
        authority.isNotBlank() && '@' !in authority && !authority.endsWith(':')) {
        try { return endpoint(value) } catch (_: Exception) { /* Never echo a malformed URL. */ }
    }
    throw UserFailure("请填写 HTTPS 接口地址，不要附带账号、密钥或查询参数")
}

private suspend fun <T : Any> requestOrFail(millis: Long, message: String, request: suspend () -> T?): T {
    val result = try {
        withTimeoutOrNull(millis) { request() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    return result ?: throw UserFailure(message)
}

internal suspend fun Network.checkBackend(config: BackendConfig) {
    val target = URLBuilder(backendAddress(config.active)).apply { encodedPath = "/healthz" }.build()
    requestOrFail(5_000, "后端不可达，请检查地址、证书或网络") {
        // Older installations may answer with 401 or 404 at the root health
        // route. Only registration can confirm support for the selected API.
        http.get(target).status.value.takeIf { it in 200..499 }
    }
}

internal suspend fun Network.registerAccount(base: String, user: String): String {
    val root = backendAddress(base)
    return requestOrFail(8_000, "绑定失败，请检查接口地址。原账号和地址已保留") {
        val response = http.post("$root/users/register") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("username", user); put("platform", "android") }.toString())
        }
        if (!response.status.isSuccess()) return@requestOrFail null
        val row = json(response.bodyAsText()) as? Row ?: return@requestOrFail null
        if ("username" in row && row.str("username") != user) return@requestOrFail null
        val id = (row["user_id"]?.takeUnless { it == JsonNull } ?: row["id"]) as? JsonPrimitive
            ?: return@requestOrFail null
        if (!id.isString && (id.longOrNull ?: 0L) <= 0L) return@requestOrFail null
        id.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && it != "null" && it != "0" }
    }
}

suspend fun SettingsProvider.bindAccount(network: Network, name: String, config: BackendConfig) {
    val user = name.trim()
    if (user.isBlank()) throw UserFailure("请输入用户名")
    val old = backendConfig()
    val previousUser = kv["username"]
    val previousId = kv["user_id"]
    // An inactive, unchanged legacy HTTP address must remain recoverable.
    // Activating it or entering a new one always requires HTTPS.
    fun normalize(value: String, previous: String) = when {
        value == previous -> previous
        value.isBlank() -> ""
        else -> backendAddress(value)
    }
    val next = config.copy(
        publicUrl = normalize(config.publicUrl, old.publicUrl),
        intranetUrl = normalize(config.intranetUrl, old.intranetUrl)
    )
    network.checkBackend(next)
    val id = network.registerAccount(next.active, user)
    currentCoroutineContext().ensureActive()
    db.transaction {
        if (old != backendConfig() || previousUser != kv["username"] || previousId != kv["user_id"]) {
            throw UserFailure("账号或后端已变更，请重新打开设置后再试")
        }
        kv.set("backend_url", next.publicUrl)
        kv.set("backend_url_intranet", next.intranetUrl)
        kv.set("backend_use_public", next.usePublic.toString())
        kv.set("username", user)
        kv.set("user_id", id)
    }
}

@Composable
fun AccountPanel(w: Workspace) {
    var config by remember(w.backendConfig) { mutableStateOf(w.backendConfig) }
    var name by remember(w.username) { mutableStateOf(w.username) }
    var visible by remember(w.username, w.busy) { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var status by remember(config, w.busy) { mutableStateOf("") }
    var confirm by remember(config, name) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val enabled = !checking && !w.busy && !w.running
    val changed = name.trim() != w.username || config != w.backendConfig
    val target = remember(config) { runCatching { backendAddress(config.active) }.getOrNull() }

    Sheet {
        Heading("后端地址")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((usePublic, label) in listOf(true to "公网优先", false to "内网优先")) {
                FilterChip(selected = config.usePublic == usePublic, enabled = enabled,
                    onClick = { config = config.copy(usePublic = usePublic) }, label = { Text(label) })
            }
        }
        for ((public, label) in listOf(true to "公网 API 地址", false to "内网 API 地址")) {
            OutlinedTextField(
                value = if (public) config.publicUrl else config.intranetUrl,
                onValueChange = { config = if (public) config.copy(publicUrl = it) else config.copy(intranetUrl = it) },
                label = { Text(label) }, enabled = enabled, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
            )
        }
        Hint(if (target == null) "请使用有效的 HTTPS 地址" else "将连接 $target")
        OutlinedButton(enabled = enabled && target != null, onClick = {
            checking = true
            status = ""
            scope.launch {
                try {
                    w.network.checkBackend(config)
                    status = "服务器可达"
                } catch (e: CancellationException) { throw e }
                catch (e: UserFailure) { status = e.message.orEmpty() }
                finally { checking = false }
            }
        }) { Text(if (checking) "正在测试…" else "测试连接") }
        if (status.isNotBlank()) Hint(status)
    }

    Sheet {
        Heading(when {
            w.accountBound -> "账号已绑定"
            w.username.isNotBlank() -> "账号待重新绑定"
            else -> "绑定账号"
        })
        OutlinedTextField(
            value = name, onValueChange = { name = it }, enabled = enabled, singleLine = true,
            label = { Text("用户名") }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                TextButton(enabled = enabled, onClick = { visible = !visible }) { Text(if (visible) "隐藏" else "显示") }
            }
        )
        Hint("绑定时会将用户名发送到所选后端。验证成功后才会保存地址和账号。")
        Button(enabled = enabled && name.isNotBlank() && target != null, modifier = Modifier.fillMaxWidth(),
            onClick = {
                if (w.username.isNotBlank() && changed) confirm = true else w.bind(name, config)
            }) { Text(if (changed || !w.accountBound) "验证并保存" else "重新验证账号") }
        if (confirm) Confirm("更改账号或后端？",
            "将向 $target 发送用户名。后续云端查询及手动同步会使用新的绑定。",
            { confirm = false }) { w.bind(name, config) }
    }

    if (w.accountBound) Sheet {
        Heading("云端服务")
        if (changed) Hint("请先验证并保存更改，或返回后重新打开此页。")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("查询云端答案库", Modifier.weight(1f))
            Switch(w.cloudMatch, w::changeMatch, enabled = enabled && !changed)
        }
        Hint("开启后，联网文本题在本地未命中时会将题干发送给绑定的后端。")
        HorizontalDivider()
        Hint("手动同步会上传本机未同步的解题记录、补回云端历史，并处理待同步的删除。")
        OutlinedButton(enabled = enabled && !changed, onClick = w::sync,
            modifier = Modifier.fillMaxWidth()) { Text("同步解题记录") }
    }
}
