package com.stdeel.core

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlin.time.Instant


@Composable
fun More(w: Workspace, files: Files) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp,6.dp,18.dp,28.dp),
        verticalArrangement=Arrangement.spacedBy(16.dp)) {
        when (w.page) {
            Page.Settings -> {
                Sheet {
                    LinkRow(Icons.Default.Build,"模型配置","已配置 ${w.providers.models().size} 个模型") { w.go(Page.Models) }
                    LinkRow(Icons.Default.AccountCircle,"账号与后端",w.username.ifBlank { "未绑定账号" }) { w.go(Page.Account) }
                    LinkRow(Icons.Default.Lock,"存储与缓存","启动核查、备份与恢复") { w.go(Page.Storage) }
                }
                Sheet {
                    Heading("外观")
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("液态玻璃")
                            Hint(if (w.glass) "半透明卡片和弹性导航" else "当前使用 Material 3")
                        }
                        Switch(w.glass,w::changeGlass,enabled=!w.busy)
                    }
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        for ((id,label) in listOf("system" to "跟随系统","light" to "浅色","dark" to "深色")) {
                            FilterChip(selected=w.theme==id,onClick={ w.changeTheme(id) },label={ Text(label) })
                        }
                    }
                }
                Box(Modifier.fillMaxWidth(),Alignment.Center) { Hint("思谛 STDeel  ·  v"+w.platform.version) }
            }
            Page.Models -> {
                var seconds by remember(w.timeoutSeconds) { mutableStateOf(w.timeoutSeconds.toString()) }
                Sheet {
                    Heading("解题顺序")
                    Hint("优先调用序号较小的模型。图片只会发送给已启用图片识别的模型。")
                    w.providers.models().forEach { model ->
                        LinkRow(Icons.Default.Edit,model.label,if (!model.enabled) "已停用" else
                            "顺序 ${model.config.long("solveOrder")} · "+(if (model.vision) "图文" else "文本")) {
                            w.editing=model
                            w.go(Page.Editor)
                        }
                    }
                    Button(onClick={ w.editing=null; w.go(Page.Editor) },modifier=Modifier.fillMaxWidth()) { Text("添加模型") }
                }
                Sheet {
                    Heading("解题设置")
                    Field("首包超时，5 至 300 秒",seconds) { seconds=it.filter(Char::isDigit).take(3) }
                    Hint("超过设定时间仍未收到推理或回答时，自动切换到下一个可用模型。")
                    TextButton(onClick={ w.changeTimeout(seconds.toInt()) },enabled=seconds.toIntOrNull() in 5..300 && !w.busy) { Text("保存超时设置") }
                }
            }
            Page.Editor -> Editor(w)
            Page.Storage -> {
                Sheet {
                    Heading("数据完整性核查")
                    Text(w.report,lineHeight=26.sp)
                }
                Sheet {
                    Heading("备份与恢复")
                    Hint("v3 备份包含 API 密钥、绑定用户名、解题记录、知识点、卷次与答案。请仅存放在可信位置，导入时会按用户名重绑账号。")
                    Button(onClick=files.save,enabled=!w.busy,modifier=Modifier.fillMaxWidth()) { Text("导出完整备份") }
                    OutlinedButton(onClick=files.load,enabled=!w.busy,modifier=Modifier.fillMaxWidth()) { Text("导入并合并备份") }
                }
            }
            Page.Account -> {
                var name by remember { mutableStateOf(w.username) }
                var base by remember { mutableStateOf(w.server) }
                Sheet {
                    Field("用户名",name) { name=it }
                    Field("后端 API 根地址",base) { base=it }
                    Hint("绑定时会将用户名发送到指定的服务端。")
                    Button(onClick={ w.bind(name,base) },enabled=!w.busy) { Text("绑定账号") }
                    if (w.username.isNotEmpty() && name==w.username && base==w.server) {
                        Hint("手动同步会向该账号上传本机未同步的解题记录，并补回云端历史。")
                        OutlinedButton(onClick=w::sync,enabled=!w.busy && !w.running) { Text("同步解题记录") }
                    }
                }
            }
            Page.Detail -> w.selected?.let { row ->
                Sheet {
                    Heading(row.str("question_text").ifBlank { row.str("paper","图片题目") })
                    SelectionContainer { AnswerText(listOf(row.str("answer"),row.str("solution")).filter { it.isNotBlank() }.joinToString("\n\n")) }
                    if ("ai_model" in row) Actions(w,row)
                    if (row.str("question_text").isNotBlank()) {
                        OutlinedButton(enabled=!w.running,onClick={
                            w.reset()
                            w.question=row.str("question_text")
                            w.go(Page.Home)
                            w.solve(false)
                        }) { Text("重新解题") }
                    }
                }
            }
            else -> Unit
        }
    }
}

@Composable
private fun Field(label: String, text: String, secret: Boolean=false, update: (String) -> Unit) {
    OutlinedTextField(value=text,onValueChange=update,label={ Text(label) },singleLine=true,
        modifier=Modifier.fillMaxWidth(), shape=RoundedCornerShape(14.dp),
        visualTransformation=if (secret) PasswordVisualTransformation() else VisualTransformation.None)
}

@Composable
private fun Editor(w: Workspace) {
    val m = w.editing
    var name by remember { mutableStateOf(m?.provider?.str("name").orEmpty()) }
    var id by remember { mutableStateOf(m?.name.orEmpty()) }
    var url by remember { mutableStateOf(m?.provider?.str("baseUrl") ?: "https://api.openai.com/v1") }
    var key by remember { mutableStateOf(m?.provider?.str("apiKey").orEmpty()) }
    var vision by remember { mutableStateOf(m?.vision ?: false) }
    var enabled by remember { mutableStateOf(m?.enabled ?: true) }
    var order by remember { mutableStateOf((m?.config?.long("solveOrder") ?: w.providers.models().size).toString()) }
    Sheet {
        Heading(if (m==null) "添加兼容 OpenAI 的模型" else "编辑调用配置")
        if (m!=null) Hint("同一供应商下的模型共用接口地址与密钥。")
        Field("供应商名称",name) { name=it }
        Field("接口地址",url) {
            if (it != url && key.isNotEmpty()) key=""
            url=it
        }
        Field("API Key",key,true) { key=it }
        Field("模型 ID",id) { id=it }
        Field("调用顺序",order) { order=it.filter(Char::isDigit).take(4) }
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("支持图片识别",Modifier.weight(1f)); Switch(vision,{ vision=it })
        }
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("启用解题",Modifier.weight(1f)); Switch(enabled,{ enabled=it })
        }
        Button(onClick={ w.saveModel(name,url,key,id,vision,enabled,order.toIntOrNull() ?: 0) },
            enabled=!w.busy,modifier=Modifier.fillMaxWidth()) { Text("保存模型") }
    }
}
