// Theme and shell metrics adapted from QPlayer design/Ui.kt (Apache-2.0).
package com.stdeel.core

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlin.time.Instant


class Files(
    val pick: () -> Unit,
    val camera: (() -> Unit)?,
    val save: () -> Unit,
    val load: () -> Unit,
    val book: () -> Unit,
    val crop: (Photo) -> Unit
)

val colors @Composable get() = MaterialTheme.colorScheme
val radius = RoundedCornerShape(20.dp)
internal val tabs = listOf(Page.Home,Page.Knowledge,Page.Library,Page.Settings)

@Composable
fun STDeel(w: Workspace, files: Files, backProgress: Float = 0f) {
    val dark = w.theme == "dark" || (w.theme == "system" && isSystemInDarkTheme())
    val scheme = if (dark) darkColorScheme(primary=Color(0xffbec6ff), onPrimary=Color(0xff242b64),
        background=Color(0xff131318),surface=Color(0xff202025),onSurface=Color(0xfff2f1f7),
        onSurfaceVariant=Color(0xffbdbcc7), surfaceVariant=Color(0xff303036),
        secondaryContainer=Color(0xff41445b),onSecondaryContainer=Color(0xffe1e4ff),outlineVariant=Color(0xff414148))
    else lightColorScheme(primary=Color(0xff4954ab),onPrimary=Color.White,
        background=Color(0xfff6f6fa),surface=Color.White,onSurface=Color(0xff19191f),
        onSurfaceVariant=Color(0xff676770),surfaceVariant=Color(0xffeeeeF3),
        secondaryContainer=Color(0xffe0e3ff),onSecondaryContainer=Color(0xff393f88),outlineVariant=Color(0xffdedee5))
    MaterialTheme(colorScheme=scheme) {
        CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
        BoxWithConstraints(Modifier.fillMaxSize().background(scheme.background),contentAlignment=Alignment.TopCenter) {
            val wide = maxWidth >= 720.dp
            val glass = w.glass && !wide
            val root = w.ready && w.page in tabs
            GlassRoot(glass, root, { GlassNavigation(w) }) {
                Row(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                    if (wide && root) Sidebar(w)
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment=Alignment.TopCenter) {
                        Column(Modifier.widthIn(max=840.dp).fillMaxSize()) {
                            if (w.loading || !w.ready) {
                                Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                                    if (w.loading) CircularProgressIndicator() else {
                                        Text("数据启动核查未完成，已保留原文件")
                                        Button(onClick=w::start) { Text("重新读取") }
                                    }
                                }
                            } else {
                                Box(Modifier.weight(1f)) {
                                    PageTransition(w,backProgress) { screen ->
                                        Column(Modifier.fillMaxSize()) {
                                            PageHeader(w,screen)
                                            when (screen) {
                                                Page.Home -> Home(w,files)
                                                Page.Answer -> AnswerPage(w,files)
                                                Page.History,Page.Knowledge,Page.Library -> Browse(w,screen)
                                                else -> More(w,files,screen)
                                            }
                                        }
                                    }
                                    if (w.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                }
                                AnimatedVisibility(visible=root && !wide && !glass,enter=expandVertically(tween(210)),exit=shrinkVertically(tween(180))) {
                                    MaterialTabs(w)
                                }
                            }
                        }
                    }
                }
            }
            if (w.message.isNotBlank()) {
                LaunchedEffect(w.message) { delay(5500); w.message = "" }
                Snackbar(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().imePadding().padding(horizontal=18.dp,vertical=88.dp),
                    action={ TextButton(onClick={ w.message = "" }) { Text("知道了",color=colors.inversePrimary) } }) { Text(w.message) }
            }
        }
        }
    }
}

@Composable
fun Sheet(modifier: Modifier = Modifier, body: @Composable ColumnScope.() -> Unit) {
    val inner: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp),content=body)
    }
    Card(modifier.fillMaxWidth(),shape=radius,colors=CardDefaults.cardColors(containerColor=colors.surface)) { inner() }
}

@Composable
fun Hint(text: String) = Text(text,fontSize=13.sp,lineHeight=20.sp,color=colors.onSurfaceVariant)

@Composable
fun Heading(text: String) = Text(text,fontSize=18.sp,fontWeight=FontWeight.Bold,color=colors.onSurface)

@Composable
fun LinkRow(icon: ImageVector,title: String,sub: String,action: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick=action).padding(vertical=7.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(40.dp).background(colors.primary.copy(alpha=.10f),RoundedCornerShape(13.dp)),Alignment.Center) {
            Icon(icon,null,tint=colors.primary,modifier=Modifier.size(21.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title,maxLines=2,overflow=TextOverflow.Ellipsis,fontSize=16.sp,fontWeight=FontWeight.SemiBold,color=colors.onSurface)
            if (sub.isNotBlank()) Text(sub,maxLines=2,overflow=TextOverflow.Ellipsis,fontSize=13.sp,color=colors.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,tint=colors.onSurfaceVariant)
    }
}

@Composable
fun Actions(w: Workspace,row: Row) {
    Hint(row.str("ai_model")+"  ·  "+row.long("latency_ms")+" ms")
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        for ((value,label) in listOf("correct" to "正确","partial" to "部分错误","wrong" to "错误")) {
            val active=row.str("user_feedback")==value
            FilterChip(selected=active,enabled=!w.busy && !w.running,onClick={ w.feedback(row,if(active) "none" else value) },label={ Text(label) })
        }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        TextButton(enabled=!w.running,onClick={ w.revisit(row,"retry") }) { Text("重答") }
        TextButton(enabled=!w.running,onClick={ w.revisit(row,"detail") }) { Text("疑问详解") }
        TextButton(onClick={ w.collect(row) }) { Text("收录答案") }
    }
}

@Composable
internal fun RecordLink(w: Workspace,row: Row) {
    val library = "ai_model" !in row
    val icon = when (row.str("user_feedback")) {
        "correct" -> Icons.Default.CheckCircle
        "partial","wrong" -> Icons.Default.Warning
        else -> Icons.Default.DateRange
    }
    val title = row.str("question_text").ifBlank { row.str("paper","图片题目")+" "+row.str("question_no") }
    val status=when(row.str("action_type")) {
        "partial" -> "部分错误"
        "correct" -> "正确"
        "wrong" -> "错误"
        "retry" -> "重答"
        "detail" -> "疑问"
        else -> ""
    }
    val subtitle=if (library) row.str("answer") else listOf(status,row.str("ai_model"),
        Instant.fromEpochSeconds(row.long("created_at")).toString().take(10)).filter { it.isNotEmpty() }.joinToString(" · ")
    LinkRow(icon,readableMath(title),row.str("subject")+" · "+readableMath(subtitle)) {
        w.selected=row
        w.go(Page.Detail)
    }
}

@Composable
private fun Browse(w: Workspace,screen: Page) {
    val rows = w.rows(screen)
    Column(Modifier.padding(horizontal=18.dp)) {
        OutlinedTextField(w.filter,{ w.filter=it; w.limit=40; w.refresh() },singleLine=true,
            modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp),
            leadingIcon={ Icon(Icons.Default.Search,null) },placeholder={ Text("搜索"+screen.title) })
        when (screen) {
            Page.Library -> Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                TextButton(onClick={ w.go(Page.EntryForm) }) { Text("＋ 录入标准答案") }
                TextButton(onClick={ w.go(Page.ImportBook) }) { Text("导入答案册") }
            }
            Page.History -> Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                for (wrong in listOf(false,true)) FilterChip(w.mistakes==wrong,
                    { w.mistakes=wrong; w.limit=40; w.refresh() },label={ Text(if(wrong) "仅看错题" else "全部记录") })
            }
            Page.Knowledge -> Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                (listOf("")+w.subjects).forEach { subject ->
                    FilterChip(w.subjectFilter==subject,{ w.subjectFilter=subject; w.refresh() },label={ Text(subject.ifEmpty { "全部学科" }) })
                }
            }
            else -> Unit
        }
        LazyColumn(contentPadding=PaddingValues(top=14.dp,bottom=if (glassEnabled() && screen in tabs) 96.dp else 14.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if (screen==Page.Knowledge && w.mastery.isNotEmpty() && w.filter.isBlank()) item { MasteryChart(w) }
            if (rows.isEmpty()) item { Sheet { Hint(if (w.filter.isEmpty()) when (screen) { Page.Library -> "暂无标准答案，可录入单题或导入答案册。"; Page.Knowledge -> "解题后会在这里显示知识点。"; else -> "还没有解题记录" } else "没有找到匹配内容") } }
            items(rows) { row ->
                Sheet {
                    if (screen==Page.Knowledge) Topic(w,row) else RecordLink(w,row)
                }
            }
            if (rows.size==w.limit) item { TextButton(onClick={ w.limit+=40; w.refresh() }) { Text("加载更多") } }
        }
    }
}
