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
fun More(w: Workspace, files: Files,screen: Page) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp,6.dp,18.dp,if (glassEnabled() && screen==Page.Settings) 108.dp else 28.dp),
        verticalArrangement=Arrangement.spacedBy(16.dp)) {
        when (screen) {
            Page.EntryForm -> NewEntry(w)
            Page.ImportBook -> ImportBook(w,files)
            Page.Logs -> {
                if (w.logs.isEmpty()) Sheet { Hint("暂无故障记录") }
                else {
                    var confirm by remember { mutableStateOf(false) }
                    TextButton(enabled=!w.busy, onClick={ confirm=true }) { Text("清空故障记录",color=colors.error) }
                    if (confirm) Confirm("清空故障记录？","会清除所有核查和诊断日志，保留解题数据与设置。",{ confirm=false }) { w.clearLogs() }
                }
                w.logs.forEach { log -> Sheet {
                    Heading(log.str("source"))
                    Hint(log.str("timestamp").take(19).replace('T',' ')+" · "+log.str("code"))
                    SelectionContainer { Text(log.str("summary")) }
                } }
            }
            Page.Settings -> SettingsGroups(w)
            Page.Models -> ManageModels(w)
            Page.Editor -> ManageEditor(w)
            Page.Storage -> {
                Sheet {
                    Heading("数据完整性核查")
                    Text(w.report,lineHeight=26.sp)
                    LinkRow(Icons.Default.Info,"故障记录","查看启动和接口诊断") { w.go(Page.Logs) }
                }
                Sheet {
                    var confirm by remember { mutableStateOf(false) }
                    Heading("原题图片")
                    Hint("缓存 ${w.cacheBytes/1024} KB · 重答时用于还原图表和选项")
                    OutlinedButton(enabled=w.cacheBytes>0 && !w.running && !w.busy,onClick={ confirm=true }) { Text("清除图片缓存") }
                    if (confirm) Confirm("清除图片缓存？","清除后无法再从历史记录中查看原图，文字记录会保留。",{ confirm=false }) { w.clearImages() }
                }
                Sheet {
                    Heading("备份与恢复")
                    Hint("v3 备份包含 API 密钥、绑定用户名、解题记录、知识点、卷次与答案。请仅存放在可信位置，导入时会按用户名重绑账号。")
                    Button(onClick=files.save,enabled=!w.busy,modifier=Modifier.fillMaxWidth()) { Text("导出完整备份") }
                    OutlinedButton(onClick=files.load,enabled=!w.busy,modifier=Modifier.fillMaxWidth()) { Text("导入并合并备份") }
                }
            }
            Page.Account -> AccountPanel(w)
            Page.Detail -> w.selected?.let { row ->
                Sheet {
                    AnswerText(row.str("question_text").ifBlank { row.str("paper","图片题目") })
                    val path = row.str("image_path")
                    if (path.isNotBlank()) {
                        val preview by produceState<ImageBitmap?>(null, path) { value = w.preview(path) }
                        preview?.let { bitmap ->
                            Image(bitmap, "原题图片", Modifier.fillMaxWidth().heightIn(max = 440.dp).clip(RoundedCornerShape(12.dp)))
                        }
                    }
                    SelectionContainer { AnswerText(listOf(row.str("answer"),row.str("solution")).filter { it.isNotBlank() }.joinToString("\n\n")) }
                    if ("ai_model" in row) {
                        Actions(w,row)
                        var confirm by remember { mutableStateOf(false) }
                        TextButton(enabled=!w.running && !w.busy,onClick={ confirm=true }) { Text("删除记录",color=colors.error) }
                        if (confirm) Confirm("删除记录？","本地记录将永久移除。已同步的记录会在下次同步时申请云端删除。",{ confirm=false }) { w.delete(row) }
                    } else if (row.str("question_text").isNotBlank()) {
                        OutlinedButton(enabled=!w.running,onClick={
                            w.reset()
                            w.question=row.str("question_text")
                            w.solve()
                        }) { Text("重新解题") }
                    }
                }
            }
            else -> Unit
        }
    }
}

@Composable
internal fun Field(label: String, text: String, secret: Boolean=false, update: (String) -> Unit) {
    OutlinedTextField(value=text,onValueChange=update,label={ Text(label) },singleLine=true,
        modifier=Modifier.fillMaxWidth(), shape=RoundedCornerShape(14.dp),
        visualTransformation=if (secret) PasswordVisualTransformation() else VisualTransformation.None)
}


@Composable
private fun SettingsGroups(w:Workspace) {
    Text("界面与主题",color=colors.onSurfaceVariant,fontSize=14.sp,modifier=Modifier.padding(start=12.dp))
    Sheet {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("深色模式",Modifier.weight(1f))
            val modes=listOf("system" to "跟随系统","light" to "浅色","dark" to "深色")
            val i=modes.indexOfFirst { it.first==w.theme }.coerceAtLeast(0)
            val x by animateDpAsState(62.dp*i,tween(200,easing=CubicBezierEasing(.65f,0f,.35f,1f)))
            Box(Modifier.background(colors.surfaceVariant,RoundedCornerShape(12.dp)).padding(4.dp)) {
                Box(Modifier.offset(x=x).size(62.dp,31.dp).background(colors.primary.copy(.16f),RoundedCornerShape(9.dp)))
                Row {
                    modes.forEachIndexed { j,(id,label) ->
                        Box(Modifier.size(62.dp,31.dp).clip(RoundedCornerShape(9.dp)).clickable(enabled=!w.busy) { w.changeTheme(id) },
                            Alignment.Center) {
                            Text(label,color=if(i==j) colors.primary else colors.onSurface,fontSize=12.sp,
                                fontWeight=if(i==j) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }
        }
        HorizontalDivider(color=colors.onSurface.copy(.09f))
        Row(verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("液态玻璃特效")
                Hint("在手机底栏启用折射与拖动效果")
            }
            Switch(w.glass,w::changeGlass,enabled=!w.busy)
        }
    }
    Text("解题与数据",color=colors.onSurfaceVariant,fontSize=14.sp,modifier=Modifier.padding(start=12.dp))
    Sheet {
        SettingsLink("模型配置","已配置 ${w.providers.models().count { it.configured }} 个模型") { w.go(Page.Models) }
        HorizontalDivider(color=colors.onSurface.copy(.09f))
        SettingsLink("账号与后端",when {
            w.accountBound -> "已绑定"
            w.username.isNotBlank() -> "等待重新绑定"
            else -> "未绑定账号"
        }) { w.go(Page.Account) }
        HorizontalDivider(color=colors.onSurface.copy(.09f))
        SettingsLink("存储与缓存","备份与恢复") { w.go(Page.Storage) }
    }
    Text("关于思谛",color=colors.onSurfaceVariant,fontSize=14.sp,modifier=Modifier.padding(start=12.dp))
    UpdatePanel(w)
}

@Composable
private fun SettingsLink(name:String, summary:String, open:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=42.dp).clickable(onClick=open),verticalAlignment=Alignment.CenterVertically) {
        Text(name,Modifier.weight(1f))
        Hint(summary)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,Modifier.size(20.dp),tint=colors.onSurfaceVariant)
    }
}
