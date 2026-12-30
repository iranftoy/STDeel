package com.stdeel.core

import androidx.compose.foundation.layout.Row as UiRow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalUriHandler
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonArray

private const val repo = "IFFCheckPass/STDeel"
private const val releases = "https://github.com/$repo/releases"
internal expect val showAndroidPackage: Boolean

internal data class AppRelease(
    val tag: String, val preview: Boolean, val summary: String, val apk: String?
) {
    val details get() = "$releases/tag/$tag"
}

private val releaseTag = Regex("""v?[0-9]+\.[0-9]+\.[0-9]+""")

private fun versionParts(value: String): List<Int>? {
    val tag = value.substringBefore('+').trim()
    if (!releaseTag.matches(tag)) return null
    return tag.removePrefix("v").split('.').map { it.toIntOrNull() ?: return null }
}

internal fun compareReleaseVersions(a: String, b: String): Int {
    val left = requireNotNull(versionParts(a))
    val right = requireNotNull(versionParts(b))
    for (i in left.indices) {
        val diff = left[i].compareTo(right[i])
        if (diff != 0) return diff
    }
    return 0
}

internal fun latestRelease(body: String, includePreview: Boolean): AppRelease? {
    val list = json(body) as? JsonArray ?: throw UserFailure("GitHub 返回的版本列表无法解析")
    var best: AppRelease? = null
    for (entry in list.filterIsInstance<Row>()) {
        val tag = entry.str("tag_name")
        val preview = entry.str("prerelease") == "true"
        if (entry.str("draft") == "true" || (!includePreview && preview)) continue
        if (!releaseTag.matches(tag) || versionParts(tag) == null) continue
        if (best != null && compareReleaseVersions(tag, best.tag) <= 0) continue
        // Only link to this repository's published APK. Neither release notes nor
        // HTML URLs supplied by the response are used as navigation targets.
        val filename = "app-${tag.removePrefix("v")}.apk"
        val direct = "$releases/download/$tag/$filename"
        val assets = (entry["assets"] as? JsonArray).orEmpty().filterIsInstance<Row>()
        val apk = direct.takeIf { assets.any { asset ->
            asset.str("name") == filename && asset.str("browser_download_url") == direct
        } }
        val notes = entry.str("body").trim().ifBlank { entry.str("name").trim() }
        best = AppRelease(tag, preview, if (notes.length <= 360) notes else notes.take(360) + "…", apk)
    }
    return best
}

internal suspend fun checkReleases(client: HttpClient, includePreview: Boolean): AppRelease {
    val response = client.get("https://api.github.com/repos/$repo/releases") {
        parameter("per_page", 100)
        header(HttpHeaders.Accept, "application/vnd.github+json")
        header(HttpHeaders.UserAgent, "STDeel/update-check")
        timeout { requestTimeoutMillis = 15_000 }
    }
    if (!response.status.isSuccess()) throw UserFailure(when (response.status.value) {
        403, 429 -> "GitHub 访问受限，请稍后再试"
        404 -> "未找到 GitHub 发布页"
        else -> "GitHub 检查失败，HTTP ${response.status.value}"
    })
    return latestRelease(response.bodyAsText(), includePreview)
        ?: throw UserFailure(if (includePreview) "暂未找到可用版本" else "暂未找到正式版，可以勾选预发布版后重试")
}

@Composable
fun UpdatePanel(w: Workspace) {
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var includePreview by remember { mutableStateOf(true) }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var release by remember { mutableStateOf<AppRelease?>(null) }

    fun open(url: String) {
        try { uri.openUri(url) }
        catch (_: Exception) { w.message = "无法打开链接，请检查默认浏览器" }
    }

    Sheet {
        Heading("版本更新")
        Hint("当前版本 v${w.platform.version} · 手动查询 GitHub Releases")
        UiRow(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = includePreview, enabled = !checking, onCheckedChange = {
                includePreview = it
                release = null
                error = ""
            })
            Text("包含预发布版")
        }
        OutlinedButton(enabled = !checking, onClick = {
            checking = true
            error = ""
            release = null
            scope.launch {
                try {
                    release = withContext(Dispatchers.IO) { checkReleases(w.network.http, includePreview) }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    error = (e as? UserFailure)?.message ?: "连接 GitHub 失败，请检查网络后重试"
                } finally { checking = false }
            }
        }) { Text(if (checking) "正在检查…" else "检查更新") }
        if (error.isNotEmpty()) {
            Hint(error)
            TextButton(onClick = { open(releases) }) { Text("打开发布页") }
        }
        release?.let { current ->
            val status = when (compareReleaseVersions(current.tag, w.platform.version)) {
                1 -> "发现新版本"
                0 -> "已是最新版本"
                else -> "当前版本高于线上版本"
            }
            Text("$status · ${current.tag}" + if (current.preview) "（预发布）" else "")
            if (current.summary.isNotBlank()) Hint(current.summary)
            TextButton(onClick = { open(current.details) }) { Text("查看发布详情") }
            if (showAndroidPackage && current.apk != null) {
                Hint("官方 APK 使用正式应用包名，会安装或更新正式应用，无法覆盖 QA 测试版。")
                Button(onClick = { open(current.apk) }) { Text("下载官方 APK") }
            }
        }
    }
}
