package com.stdeel.core

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import kotlin.io.encoding.Base64
import kotlin.time.TimeSource

enum class Page(val title: String) {
    Home("解题"), History("记录"), Knowledge("知识点"), Library("答案库"), Settings("设置"),
    Models("模型配置"), Editor("编辑模型"), Storage("存储与缓存"), Detail("解题详情"), Account("账号与后端")
}

class Photo(val bitmap: ImageBitmap, val jpeg: ByteArray)

interface Platform {
    val version: String
    fun open(): Sql
    fun legacy(): Map<String,String> = emptyMap()
    fun background(active: Boolean) {}
}

class Workspace(private val scope: CoroutineScope, val platform: Platform) {
    private val worker = Dispatchers.IO.limitedParallelism(1)
    private lateinit var settings: SettingsProvider
    private lateinit var records: Records
    private val network = Network()
    private var solving: Job? = null
    private var refreshJob: Job? = null
    var busy by mutableStateOf(false)
    var loading by mutableStateOf(true)
    var ready by mutableStateOf(false)
    var message by mutableStateOf("")
    var report by mutableStateOf("")
    var username by mutableStateOf("")
    var server by mutableStateOf("")
    var timeoutSeconds by mutableStateOf(20)
    var glass by mutableStateOf(false)
    var theme by mutableStateOf("system")
    var providers by mutableStateOf<List<Row>>(emptyList(),referentialEqualityPolicy())
    var editing by mutableStateOf<Model?>(null)
    var ai by mutableStateOf(false)
    var question by mutableStateOf("")
    var answer by mutableStateOf("")
    var photo by mutableStateOf<Photo?>(null)
    var running by mutableStateOf(false)
    var result by mutableStateOf<Row?>(null)
    var selected by mutableStateOf<Row?>(null)
    var rows by mutableStateOf<List<Row>>(emptyList())
    var filter by mutableStateOf("")
    var limit by mutableStateOf(40)
    var page by mutableStateOf(Page.Home)
    val stack = mutableStateListOf<Page>()

    init { start() }
    fun start() = task {
        loading = true
        try {
            report = withContext(worker) {
                if (!::settings.isInitialized) {
                    settings = SettingsProvider(platform.open())
                    records = Records(settings.db)
                }
                settings.load(platform::legacy,network::bind)
            }
            reload()
            ready = true
            refresh()
        } finally { loading = false }
    }

    private suspend fun reload() {
        val values = withContext(worker) {
            val kv = settings.kv
            listOf(kv[MODELS].orEmpty(),kv["username"].orEmpty(),settings.backend(),kv["theme_mode"] ?: "system",kv["liquid_glass"].orEmpty(),kv["think_timeout_seconds"].orEmpty())
        }
        providers = providers(json(values[0]))
        ai = providers.models().any { it.ready }
        username = values[1]
        server = values[2]
        theme = values[3]
        glass = values[4] == "true"
        timeoutSeconds = values[5].toIntOrNull()?.coerceIn(5,300) ?: 20
    }

    private fun task(action: suspend () -> Unit) {
        if (busy) { message = "上一项操作还在进行中"; return }
        scope.launch {
            busy = true
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = (e as? UserFailure)?.message ?: "操作失败，数据未确认保存。请检查文件和存储空间后重试。" }
            finally { busy = false }
        }
    }

    fun go(next: Page, search: String = "") {
        if (next == page) return
        if (next in listOf(Page.Home,Page.History,Page.Knowledge,Page.Library,Page.Settings)) {
            stack.clear()
            if (next != Page.Home) stack.add(Page.Home)
        } else stack.add(page)
        page = next
        if (next != Page.Detail) { filter = search; limit = 40 }
        refresh()
    }

    fun back() {
        if (stack.isEmpty()) return
        if (page != Page.Detail) { filter = ""; limit = 40 }
        page = stack.removeAt(stack.lastIndex)
        refresh()
    }

    fun refresh() {
        refreshJob?.cancel()
        val target = page
        val query = filter
        val size = if (target == Page.Home) 3 else limit
        if (target !in listOf(Page.Home,Page.History,Page.Library,Page.Knowledge)) return
        rows = emptyList()
        refreshJob = scope.launch {
            try {
                if (query.isNotEmpty()) delay(160)
                rows = withContext(worker) { records.list(target,query,size) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = "数据读取失败，原始记录已保留" }
        }
    }

    fun saveModel(name: String, url: String, key: String, id: String, vision: Boolean, enabled: Boolean, order: Int) = task {
        val current = editing
        if (current != null && providers.none { it === current.provider }) throw UserFailure("模型配置已更新，请返回重新选择")
        val root = endpoint(url)
        if (id.isBlank()) throw UserFailure("请输入模型 ID")
        val model = buildJsonObject {
            current?.config?.forEach { (k,v) -> put(k,v) }
            put("id",current?.config?.str("id") ?: newId())
            put("name",current?.config?.str("name") ?: id.trim())
            put("modelId",id.trim())
            put("multimodal",vision)
            put("solveEnabled",enabled)
            put("solveOrder",order)
        }
        val p = current?.provider
        val entry = buildJsonObject {
            p?.forEach { (k,v) -> put(k,v) }
            put("id",p?.str("id") ?: newId())
            put("name",name.trim().ifBlank { id.trim() })
            put("baseUrl",root)
            put("apiKey",key.trim())
            put("models",if (p == null) JsonArray(listOf(model))
                else JsonArray(p.getValue("models").jsonArray.map { if (it === current.config) model else it }))
        }
        val updated = if (p == null) providers + listOf(entry) else providers.map { if (it === p) entry else it }
        withContext(worker) { settings.saveModels(updated) }
        reload()
        if (page == Page.Editor) back()
        message = "模型已保存并校验"
    }

    fun changeTimeout(value: Int) = task {
        val seconds = value.coerceIn(5,300)
        withContext(worker) { settings.db.transaction { settings.kv.set("think_timeout_seconds",seconds.toString()) } }
        timeoutSeconds = seconds
        message = "已保存首包超时设置"
    }

    fun changeGlass(value: Boolean) = task {
        withContext(worker) { settings.db.transaction { settings.kv.set("liquid_glass", value.toString()) } }
        glass = value
    }

    fun changeTheme(value: String) = task {
        withContext(worker) { settings.db.transaction { settings.kv.set("theme_mode", value) } }
        theme = value
    }

    fun bind(name: String, base: String) = task {
        val root = endpoint(base)
        if (name.isBlank()) throw UserFailure("请输入用户名")
        report = withContext(worker) {
            val id = network.bind(root,name.trim())
            if (id.isBlank()) throw UserFailure("绑定失败，原账号已保留")
            settings.db.transaction {
                val kv = settings.kv
                kv.set("backend_url", root)
                kv.set("backend_use_public","true")
                kv.set("username",name.trim())
                kv.set("user_id",id)
            }
            DataIntegrityService(settings).run(network::bind)
        }
        reload()
        message = "账号已绑定"
    }

    fun sync() = task {
        message = withContext(worker) { Sync(settings,network.http).run() }
        refresh()
    }

    fun export(write: (String) -> Unit) = task {
        withContext(worker) { write(BackupService(settings).export()) }
        message = "已导出完整备份，请妥善保管"
    }

    fun restore(read: () -> String) = task {
        val summary = withContext(worker) { BackupService(settings).restore(read()) }
        try {
            report = withContext(worker) { settings.load(platform::legacy,network::bind) }
            reload()
            refresh()
            message = summary
        } catch (e: Exception) { message = "$summary，复核未完成，请重新启动" }
    }

    fun feedback(row: Row, verdict: String) = task {
        val updated = withContext(worker) { records.feedback(row.str("id"),verdict) }
        if (selected == row) selected = updated
        if (result == row) result = updated
        refresh()
    }

    fun collect(row: Row) = task {
        withContext(worker) { records.collect(row) }
        message = "已保存到答案库"
    }

    fun reset() {
        if (running) return
        question = ""
        photo = null
        result = null
        answer = ""
    }

    fun solve(rematch: Boolean = true) {
        if (running || busy) return
        val q = question.trim()
        val image = photo
        if (q.isBlank() && image == null) { message = "请输入题目或选择图片"; return }
        val online = ai || image != null
        val models = providers.models().filter { it.ready && (image == null || it.vision) }
        if (online && models.isEmpty() && image != null) {
            message = "请先配置支持图片的模型"
            go(Page.Models)
            return
        }
        solving = scope.launch {
            running = true
            answer = ""
            result = null
            val start = TimeSource.Monotonic.markNow()
            try {
                val hit = if (rematch && image == null) withContext(worker) { records.match(q) } else null
                val source = when {
                    hit != null -> {
                        answer = listOf(hit.str("answer"),hit.str("solution")).filter { it.isNotBlank() }.joinToString("\n")
                        "答案库"
                    }
                    !online -> { answer = solveEquation(q); "离线计算" }
                    else -> {
                        if (models.isEmpty()) { go(Page.Models); throw UserFailure("请先启用解题模型") }
                        platform.background(true)
                        val data = withContext(worker) { image?.let { Base64.encode(it.jpeg) } }
                        request(models,q,data)
                    }
                }
                val text = answer
                val title = q.ifBlank {
                    text.lineSequence().firstOrNull { it.startsWith("题目：") }?.removePrefix("题目：")
                        ?.trim()?.takeIf { it.isNotBlank() } ?: "图片题目"
                }
                result = withContext(worker) { records.save(title,text,source,start.elapsedNow().inWholeMilliseconds,hit) }
                refresh()
            } catch (e: CancellationException) { message = "已停止解题" }
            catch (e: UserFailure) { message = e.message.orEmpty() }
            catch (e: IllegalArgumentException) { message = if (!online) e.message.orEmpty() else "请检查模型接口配置" }
            catch (_: Exception) { message = if (answer.isEmpty()) "解题失败，请检查网络和模型配置" else "未能保存结果，请先复制答案" }
            finally {
                running = false
                if (online) platform.background(false)
            }
        }
    }

    private suspend fun request(models: List<Model>, q: String, data: String?): String {
        var failure = "模型未返回内容"
        for (model in models) {
            val output = StringBuilder()
            var last = TimeSource.Monotonic.markNow()
            answer = ""
            try {
                withContext(Dispatchers.IO) {
                    network.stream(model,q,data,timeoutSeconds) { delta ->
                        output.append(delta)
                        if (last.elapsedNow().inWholeMilliseconds >= 60) {
                            val part = output.toString()
                            withContext(Dispatchers.Main) { answer = part }
                            last = TimeSource.Monotonic.markNow()
                        }
                    }
                }
                if (output.isNotBlank()) { answer = output.toString(); return model.label }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { failure = (e as? UserFailure)?.message ?: "服务连接失败，请检查网络和模型配置" }
        }
        throw UserFailure(failure)
    }

    fun stop() { solving?.cancel() }
    fun close() {
        stop()
        network.close()
        CoroutineScope(worker).launch { if (::settings.isInitialized) settings.db.close() }
    }
}
