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


class Files(
    val pick: () -> Unit,
    val camera: (() -> Unit)?,
    val save: () -> Unit,
    val load: () -> Unit,
    val book: () -> Unit,
    val crop: (Photo) -> Unit
)

val colors @Composable get() = MaterialTheme.colorScheme
val radius = RoundedCornerShape(24.dp)
internal val tabs = listOf(Page.Home,Page.History,Page.Knowledge,Page.Library,Page.Settings)
private val glyphs = listOf(Icons.Default.Home, Icons.Default.DateRange, Icons.Default.Star, Icons.AutoMirrored.Filled.List, Icons.Default.Settings)

@Composable
fun STDeel(w: Workspace, files: Files, backProgress: Float = 0f) {
    val dark = w.theme == "dark" || (w.theme == "system" && isSystemInDarkTheme())
    val scheme = if (dark) darkColorScheme(primary=Color(0xffb3baff),onPrimary=Color(0xff172368),
        background=Color(0xff0e1325),surface=Color(0xff20273d),onSurface=Color(0xffecedff),onSurfaceVariant=Color(0xffb6bdd4))
    else lightColorScheme(primary=Color(0xff4651c7),onPrimary=Color.White,background=Color(0xfff4f6ff),
        surface=Color.White,onSurface=Color(0xff171e3c),onSurfaceVariant=Color(0xff59617e))
    MaterialTheme(colorScheme=scheme) {
        Box(Modifier.fillMaxSize().background(scheme.background),contentAlignment=Alignment.TopCenter) {
            GlassRoot(w.glass,dark, w.ready && w.page in tabs, { GlassNavigation(w,tabs,glyphs) }) {
            Column(Modifier.widthIn(max=840.dp).fillMaxSize().safeDrawingPadding().imePadding()) {
                if (w.loading || !w.ready) {
                    Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.Center,Alignment.CenterHorizontally) {
                        if (w.loading) CircularProgressIndicator() else {
                            Text("数据启动核查未完成，已保留原文件",color=colors.onSurface)
                            Button(onClick=w::start) { Text("重新读取") }
                        }
                    }
                } else {
                    PageTransition(w,backProgress) { screen ->
                        Column(Modifier.fillMaxSize()) {
                            Column(Modifier.weight(1f)) {
                                Row(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                                    if (screen !in tabs) IconButton(onClick=w::back) {
                                        Icon(Icons.AutoMirrored.Filled.ArrowBack,"返回",tint=colors.onSurface)
                                    }
                                    if (screen == Page.Home) {
                                        Box(Modifier.size(38.dp).background(Color(0xff4854d4),RoundedCornerShape(13.dp)),Alignment.Center) {
                                            Text("∑",fontSize=24.sp,color=Color.White,fontWeight=FontWeight.Bold)
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Text("思谛",fontWeight=FontWeight.Bold,fontSize=23.sp,color=colors.onSurface)
                                        Text("  STDeel",fontWeight=FontWeight.Medium,fontSize=14.sp,color=colors.onSurfaceVariant)
                                        Spacer(Modifier.weight(1f))
                                        IconButton(onClick={ w.go(Page.Models) }) { Icon(Icons.Default.Build,"模型配置",tint=colors.onSurface) }
                                    } else Text(screen.title,fontSize=25.sp,color=colors.onSurface,fontWeight=FontWeight.Bold)
                                }
                                if (w.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                key(screen) {
                                    when (screen) {
                                        Page.Home -> Home(w,files)
                                        Page.History,Page.Knowledge,Page.Library -> Browse(w,screen)
                                        else -> More(w,files,screen)
                                    }
                                }
                            }
                            if (screen in tabs && !w.glass) {
                                NavigationBar(containerColor=colors.surface,windowInsets=WindowInsets(0)) {
                                    tabs.forEachIndexed { index, page ->
                                        NavigationBarItem(selected=screen == page,onClick={ w.go(page) },
                                            icon={ Icon(glyphs[index],null) },label={ Text(page.title,maxLines=1) },
                                            colors=NavigationBarItemDefaults.colors(indicatorColor=colors.primary.copy(alpha=.14f),
                                                selectedIconColor=colors.primary,selectedTextColor=colors.primary))
                                    }
                                }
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

@Composable
fun Sheet(modifier: Modifier = Modifier, lens: Boolean = true, body: @Composable ColumnScope.() -> Unit) {
    val inner: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp),content=body)
    }
    if (glassEnabled()) GlassPane(modifier.fillMaxWidth(),lens=lens,content=inner)
    else Card(modifier.fillMaxWidth(),shape=radius,colors=CardDefaults.cardColors(containerColor=colors.surface)) { inner() }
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
private fun InputPhoto(w: Workspace,files: Files) {
    w.photo?.let { image ->
        Box {
            Image(image.bitmap,"所选题目",Modifier.fillMaxWidth().heightIn(max=175.dp).clip(RoundedCornerShape(16.dp)).clickable(enabled=!w.running) { files.crop(image) })
            FilledIconButton(onClick={ w.photo = null },modifier=Modifier.align(Alignment.TopEnd),enabled=!w.running) { Icon(Icons.Default.Close,"移除图片") }
            FilledTonalButton(onClick={ files.crop(image) },enabled=!w.running,modifier=Modifier.align(Alignment.BottomStart)) { Text("裁切") }
        }
    }
}

@Composable
private fun Capture(label: String,camera: Boolean,modifier: Modifier,onClick: () -> Unit) {
    val ink = colors.primary
    Row(modifier.height(48.dp).clip(RoundedCornerShape(14.dp)).background(ink.copy(alpha=.085f)).clickable(onClick=onClick),
        horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
        Canvas(Modifier.size(21.dp)) {
            val width = size.width
            val stroke = Stroke(width*.079f)
            drawRoundRect(ink,Offset(.045f*width,.20f*width),Size(.91f*width,.69f*width),CornerRadius(width*.13f),stroke)
            if (camera) {
                drawCircle(ink,.197f*width,Offset(.5f*width,.55f*width),style=stroke)
                drawLine(ink,Offset(.37f*width,.08f*width),Offset(.63f*width,.08f*width),width*.1f,StrokeCap.Round)
            } else {
                drawCircle(ink,.088f*width,Offset(.30f*width,.41f*width))
                drawLine(ink,Offset(.28f*width,.87f*width),Offset(.65f*width,.49f*width),stroke.width)
                drawLine(ink,Offset(.64f*width,.49f*width),Offset(.94f*width,.77f*width),stroke.width)
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(label,color=ink,fontSize=14.sp,fontWeight=FontWeight.Medium)
    }
}

@Composable
private fun Home(w: Workspace,files: Files) {
    val focus = LocalFocusManager.current
    val scroll = rememberLazyListState()
    LaunchedEffect(w.answer.isNotEmpty()) { if (w.answer.isNotEmpty()) scroll.animateScrollToItem(1) }
    LazyColumn(Modifier.fillMaxSize(),state=scroll,contentPadding=PaddingValues(18.dp,6.dp,18.dp,if (w.glass) 108.dp else 24.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        item {
            Sheet {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Heading("输入题目")
                    Spacer(Modifier.weight(1f))
                    if (w.question.isNotEmpty() || w.answer.isNotEmpty() || w.photo != null)
                        TextButton(enabled=!w.running,onClick=w::reset) { Text("清空") }
                    FilterChip(selected=w.ai,onClick={ w.ai = !w.ai },enabled=!w.running && w.photo==null,
                        label={ Text(if (w.ai) "AI 解题" else "离线计算") },trailingIcon={ Icon(Icons.Default.Refresh,null,Modifier.size(16.dp)) })
                }
                InputPhoto(w,files)
                BasicTextField(value=w.question,onValueChange={ w.question=it; w.result=null; w.answer="" },enabled=!w.running,
                    modifier=Modifier.fillMaxWidth().heightIn(min=92.dp,max=165.dp),
                    textStyle=MaterialTheme.typography.bodyLarge.copy(color=colors.onSurface,fontSize=18.sp,lineHeight=28.sp),
                    cursorBrush=SolidColor(colors.primary),decorationBox={ inner ->
                        Box { if (w.question.isEmpty()) Text(if (w.ai) "输入题目，或添加图片…" else "输入一元方程，例如 2x + 3 = 11",color=colors.onSurfaceVariant)
                            inner() }
                    })
                if (!w.running) Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    files.camera?.let { Capture("拍照识题",true,Modifier.weight(1f),it) }
                    Capture("选择图片",false,Modifier.weight(1f),files.pick)
                }
                Button(onClick={ focus.clearFocus(); if (w.running) w.stop() else w.solve() },
                    shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth().height(54.dp)) {
                    Text(if (w.running) "停止生成" else "开始解题",fontWeight=FontWeight.Bold,fontSize=17.sp)
                    Spacer(Modifier.width(10.dp))
                    if (w.running) CircularProgressIndicator(Modifier.size(19.dp),color=colors.onPrimary,strokeWidth=2.dp)
                    else Icon(Icons.AutoMirrored.Filled.ArrowForward,null,Modifier.size(20.dp))
                }
            }
        }
        item {
            if (w.answer.isNotEmpty() || w.running) Sheet {
                Heading(if (w.running) "正在解题…" else if (w.result != null) "解题结果" else "未完成的回答")
                SelectionContainer { AnswerText(w.answer,w.running) }
                w.result?.let { Actions(w,it) }
            } else if (!w.ai) {
                Sheet {
                    Heading("试试这些方程")
                    listOf("x² − 5x + 6 = 0", "3x − 7 = 2x + 4").forEachIndexed { i, q ->
                        LinkRow(Icons.Default.Edit,q,if (i==0) "一元二次方程" else "一元一次方程") { w.question=q; w.solve() }
                    }
                }
            } else Sheet {
                LinkRow(Icons.Default.Build,w.providers.models().firstOrNull { it.ready }?.label ?: "添加解题模型",
                    "按配置顺序自动切换模型") { w.go(Page.Models) }
            }
        }
        if (w.recent.isNotEmpty()) item {
            Sheet { Heading("最近解题"); w.recent.forEach { RecordLink(w,it) } }
        }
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
private fun RecordLink(w: Workspace,row: Row) {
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
    LinkRow(icon,title,row.str("subject")+" · "+subtitle) {
        w.selected=row
        w.go(Page.Detail)
    }
}

@Composable
private fun Browse(w: Workspace,screen: Page) {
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
        LazyColumn(contentPadding=PaddingValues(top=14.dp,bottom=if (w.glass) 106.dp else 14.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if (screen==Page.Knowledge && w.mastery.isNotEmpty() && w.filter.isBlank()) item { MasteryChart(w) }
            if (w.rows.isEmpty()) item { Sheet { Hint(if (w.filter.isEmpty()) "暂无数据，解题后可在这里查看。" else "没有找到匹配内容") } }
            items(w.rows) { row ->
                Sheet(lens=false) {
                    if (screen==Page.Knowledge) Topic(w,row) else RecordLink(w,row)
                }
            }
            if (w.rows.size==w.limit) item { TextButton(onClick={ w.limit+=40; w.refresh() }) { Text("加载更多") } }
        }
    }
}
