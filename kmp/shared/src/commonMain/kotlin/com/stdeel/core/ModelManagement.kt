package com.stdeel.core

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

private fun Workspace.editProvider(provider: Row?, model: Model? = null) {
    editingProvider = provider
    editing = model
    go(Page.Editor)
}

@Composable
fun ManageModels(w: Workspace) {
    var phase by remember { mutableStateOf<ModelPhase?>(null) }
    val editable = !w.busy && !w.running
    Sheet {
        Heading("模型与调用顺序")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(phase == null, { phase = null }, label = { Text("供应商") })
            ModelPhase.entries.forEach { mode ->
                FilterChip(phase == mode, { phase = mode }, label = { Text(mode.label + "顺序") })
            }
        }
        if (phase == null) {
            Hint("同一供应商可以添加多个模型，共用接口地址与密钥。")
            for (provider in w.providers) {
                val models = listOf(provider).models()
                val summary = models.joinToString("、") { it.config.str("name").ifBlank { it.name } }
                LinkRow(Icons.Default.Edit, provider.str("name"), summary.ifEmpty { "尚未添加模型" }) {
                    w.editProvider(provider)
                }
            }
            Button(onClick = { w.editProvider(null) }, enabled = editable, modifier = Modifier.fillMaxWidth()) {
                Text("添加供应商与模型")
            }
        } else {
            val mode = checkNotNull(phase)
            Hint(if (mode == ModelPhase.Solve) "按顺序尝试已启用的模型，图片题只使用图文模型。"
                 else "按顺序识别答案册。PDF 需要支持图片，DOCX 和 TXT 可以使用文本模型。")
            val chain = mode.sorted(w.providers)
            if (chain.isEmpty()) Hint("请先在供应商中添加模型。")
            chain.forEachIndexed { i, model ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { w.editProvider(model.provider, model) }) {
                        Text("${i+1}. ${model.config.str("name").ifBlank { model.name }}",
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Hint(model.provider.str("name") + if (model.vision) " · 图文" else " · 文本")
                    }
                    fun move(to: Int) = w.persistProviders(mode.change(w.providers, i, to), "调用顺序已保存")
                    IconButton(onClick = { move(i-1) }, enabled = editable && i > 0) {
                        Icon(Icons.Default.KeyboardArrowUp, "上移")
                    }
                    IconButton(onClick = { move(i+1) }, enabled = editable && i < chain.lastIndex) {
                        Icon(Icons.Default.KeyboardArrowDown, "下移")
                    }
                    Switch(checked = model.config.str(mode.enabled) != "false", enabled = editable,
                        onCheckedChange = {
                            w.persistProviders(mode.change(w.providers, i, toggle = true), "调用设置已保存")
                        })
                }
            }
        }
    }
    var seconds by remember(w.timeoutSeconds) { mutableStateOf(w.timeoutSeconds.toString()) }
    Sheet {
        Heading("解题设置")
        Field("首包超时，5 至 300 秒", seconds) { seconds = it.filter(Char::isDigit).take(3) }
        Hint("超时仍未收到推理或回答时，自动尝试下一个模型。")
        TextButton(onClick = { w.changeTimeout(seconds.toInt()) },
            enabled = editable && seconds.toIntOrNull() in 5..300) { Text("保存超时设置") }
    }
}

@Composable
private fun ModelPicker(ids: List<String>, dismiss: () -> Unit, choose: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(ids, query) { ids.filter { it.contains(query.trim(), ignoreCase = true) } }
    AlertDialog(onDismissRequest = dismiss, title = { Text("选择模型") }, text = {
        Column {
            Field("搜索模型 ID", query) { query = it }
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(filtered) { name ->
                    Text(name, Modifier.fillMaxWidth().clickable { choose(name) }.padding(vertical = 12.dp))
                }
            }
        }
    }, confirmButton = { TextButton(onClick = dismiss) { Text("关闭") } })
}

@Composable
fun ManageEditor(w: Workspace) {
    val original = w.editingProvider ?: w.editing?.provider
    val originalChildren = (original?.get("models") as? JsonArray).orEmpty()
    var children by remember { mutableStateOf<List<JsonElement>>(
        if (original == null) listOf(defaultModel(w.providers, emptyList())) else originalChildren
    ) }
    var current by remember { mutableIntStateOf(children.indexOfFirst { it === w.editing?.config }
        .takeIf { it >= 0 } ?: children.indexOfFirst { it is Row }) }
    var name by remember { mutableStateOf(original?.str("name").orEmpty()) }
    var address by remember { mutableStateOf(original?.str("baseUrl") ?: "https://api.openai.com/v1") }
    var secret by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf(false) }
    var deleteModel by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf<List<String>>(emptyList()) }
    val scope = rememberCoroutineScope()
    val enabled = !w.running && !w.busy && !loading
    val selected = children.getOrNull(current) as? Row

    fun draft() = providerEdit(original, name, address, secret, children)
    fun update(field: String, value: JsonPrimitive) {
        children = children.toMutableList().apply { set(current, get(current).jsonObject.withField(field, value)) }
    }
    fun request(action: suspend (Row) -> Unit) {
        scope.launch {
            loading = true
            try {
                action(draft())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                w.message = (e as? UserFailure)?.message ?: "无法连接，请检查模型、地址与网络"
            } finally { loading = false }
        }
    }
    fun save(remove: Boolean) {
        try {
            val next = if (remove) null else {
                fun untouched(item: JsonElement) = originalChildren.any { it === item }
                if (children.filterIsInstance<Row>().any { !untouched(it) && it.str("modelId").isBlank() }) {
                    throw UserFailure("请填好每个模型的模型 ID，或移除空白模型")
                }
                val models = children.map {
                    if (it is Row && !untouched(it) && it.str("name").isBlank())
                        it.withField("name", JsonPrimitive(it.str("modelId"))) else it
                }
                draft().withField("models", JsonArray(models))
            }
            w.persistProviders(w.providers.replaceProvider(original, next),
                if (remove) "供应商已删除" else "供应商与模型已保存并校验")
        } catch (e: UserFailure) { w.message = e.message.orEmpty() }
    }

    Sheet {
        Heading(if (original == null) "新供应商" else "供应商")
        Field("供应商名称", name) { name = it }
        Field("接口地址", address) { address = it; secret = "" }
        val keep = original?.str("apiKey").orEmpty().isNotBlank() && original?.str("baseUrl") == address
        Field(if (keep) "API Key（留空保留原密钥）" else "API Key", secret, true) { secret = it }
        Hint("编辑后点击下方的保存按钮，供应商及所属模型会一并写入。")
    }
    Sheet {
        Heading("所属模型")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            children.forEachIndexed { index, row ->
                if (row is Row) FilterChip(current == index, { current = index }, enabled = enabled, label = {
                    Text(row.str("name").ifBlank { row.str("modelId").ifBlank { "新模型" } },
                        Modifier.widthIn(max = 160.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                })
            }
            OutlinedButton(enabled = enabled, onClick = {
                children = children + listOf(defaultModel(w.providers, children))
                current = children.lastIndex
            }) { Text("＋ 添加模型") }
        }
        if (selected != null) {
            Field("模型 ID", selected.str("modelId")) { update("modelId", JsonPrimitive(it.trim())) }
            Field("显示名称", selected.str("name")) { update("name", JsonPrimitive(it)) }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton(enabled = enabled, onClick = { request { options = w.network.listModelIds(it) } }) {
                    Text("获取模型列表")
                }
                TextButton(enabled = enabled && selected.str("modelId").isNotBlank(), onClick = {
                    request { provider ->
                        var received = false
                        w.network.stream(Model(provider, selected), "请仅回复 OK", null, w.timeoutSeconds, "连通性测试") {
                            if (it.isNotBlank()) received = true
                        }
                        w.message = if (received) "模型连接正常" else "模型没有返回文字"
                    }
                }) { Text("测试连接") }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            for ((field, title) in listOf("multimodal" to "支持图片识别", "solveEnabled" to "参与解题", "splitEnabled" to "参与答案册识别")) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f))
                    Switch(checked = selected.str(field, if (field == "multimodal") "false" else "true") == "true",
                        onCheckedChange = { update(field, JsonPrimitive(it)) }, enabled = enabled)
                }
            }
            TextButton(enabled = enabled, onClick = { deleteModel = true }) {
                Text("移除此模型", color = colors.error)
            }
        }
    }
    Button(enabled = enabled && (original != null || children.isNotEmpty()),
        onClick = { save(false) }, modifier = Modifier.fillMaxWidth()) {
        Text("保存供应商与模型")
    }
    if (original != null && w.providers.size > 1) {
        TextButton(enabled = enabled, onClick = { pendingDelete = true }) {
            Text("删除供应商", color = colors.error)
        }
    }
    if (options.isNotEmpty()) ModelPicker(options, { options = emptyList() }) {
        update("modelId", JsonPrimitive(it))
        options = emptyList()
    }
    if (deleteModel) Confirm("移除此模型？", "保存供应商后生效，其他模型和密钥将保留。", { deleteModel = false }) {
        children = children.toMutableList().apply { removeAt(current) }
        current = children.indexOfFirst { it is Row }
    }
    if (pendingDelete) Confirm("删除供应商？", "将移除这家供应商的密钥及其全部模型。", { pendingDelete = false }) {
        save(true)
    }
}
