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


import kotlin.math.*

@Composable
fun Confirm(title:String,body:String,close:()->Unit,action:()->Unit) {
    AlertDialog(onDismissRequest=close,title={ Text(title) },text={ Text(body) },
        dismissButton={ TextButton(onClick=close) { Text("取消") } },
        confirmButton={ TextButton(onClick={ close(); action() }) { Text("确认") } })
}

@Composable
fun NewEntry(w:Workspace) {
    var question by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var steps by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }
    var upload by remember { mutableStateOf(false) }
    Sheet {
        OutlinedTextField(question,{ question=it },Modifier.fillMaxWidth(),label={ Text("题干") },minLines=2)
        OutlinedTextField(answer,{ answer=it },Modifier.fillMaxWidth(),label={ Text("标准答案") },minLines=2)
        OutlinedTextField(steps,{ steps=it },Modifier.fillMaxWidth(),label={ Text("解答过程") },minLines=3)
        Field("学科",subject) { subject=it }
        Field("知识点，用逗号分隔",tags) { tags=it }
        if (w.username.isNotEmpty()) Row(verticalAlignment=Alignment.CenterVertically) {
            Checkbox(upload,{upload=it})
            Text("同时上传至绑定账号的答案库")
        }
        Button(enabled=question.isNotBlank() && answer.isNotBlank() && !w.busy,onClick={
            w.addAnswer(Entry(question.trim(),answer.trim(),steps.trim(),
                tags.split('，',',','、').map { it.trim() }.filter { it.isNotBlank() }.distinct(),
                subject.trim().ifBlank { "未分类" }),upload)
        }) { Text("保存标准答案") }
    }
}

@Composable
fun ImportBook(w:Workspace,files:Files) {
    Sheet {
        Field("卷次名称",w.paperName) { w.paperName=it }
        Hint("选择 PDF、DOCX 或 TXT 后，将逐页或分段发送到启用的模型。请核对识别结果再入库。只有题号的答案也能按卷次查找。")
        if (w.busy) OutlinedButton(onClick=w::cancelImport) { Text("停止识别") }
        else OutlinedButton(onClick=files.book,enabled=w.paperName.isNotBlank()) { Text("选择并识别答案册") }
        if (w.importProgress.isNotEmpty()) Hint(w.importProgress)
        if (w.drafts.isNotEmpty() && !w.busy) Button(onClick=w::commitBook) { Text("确认入库 ${w.drafts.size} 条") }
    }
    var limit by remember { mutableIntStateOf(12) }
    w.drafts.take(limit).forEachIndexed { index,item ->
        Sheet(lens=false) {
            Heading(item.number?.let { "第 $it 题" } ?: "第 ${index+1} 条")
            if (item.question.isNotBlank()) Text(item.question)
            AnswerText(item.answer)
            if (item.solution.isNotBlank()) Hint(item.solution)
            TextButton(enabled=!w.busy,onClick={ w.drafts=w.drafts.filterIndexed { i,_ -> i!=index } }) { Text("排除本条") }
        }
    }
    if (w.drafts.size>limit) TextButton(onClick={ limit+=12 }) { Text("查看下一组") }
}

private fun Row.score():Float {
    val right=long("correct_count")
    return right.toFloat()/(right+long("wrong_count")).coerceAtLeast(1)
}

@Composable
fun MasteryChart(w:Workspace) {
    val assessed=w.mastery.filter { it.long("wrong_count")+it.long("correct_count")>0 }
    val axes=assessed.take(6)
    val ink=colors.primary
    Sheet(lens=false) {
        Heading("掌握度")
        Hint("共 ${w.mastery.size} 个知识点 · 已反馈 ${assessed.size} 个 · 待巩固 ${assessed.count { it.score()<.5f }} 个")
        if (axes.size>=3) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Canvas(Modifier.weight(1f).aspectRatio(1f)) {
                    val radius=size.minDimension*.46f
                    fun point(i:Int,r:Float):Offset {
                        val angle=(2*PI*i/axes.size-PI/2).toFloat()
                        return center+Offset(cos(angle),sin(angle))*radius*r
                    }
                    fun polygon(f:(Int)->Float)=Path().apply {
                        for (i in axes.indices) {
                            val v=point(i,f(i))
                            if (i==0) moveTo(v.x,v.y) else lineTo(v.x,v.y)
                        }
                        close()
                    }
                    for (i in 1..4) drawPath(polygon { i*.25f },ink.copy(alpha=.16f),style=Stroke(1.dp.toPx()))
                    for (i in axes.indices) drawLine(ink.copy(alpha=.25f),center,point(i,1f),1.dp.toPx())
                    val data=polygon { axes[it].score() }
                    drawPath(data,ink.copy(alpha=.18f))
                    drawPath(data,ink,style=Stroke(2.dp.toPx()))
                    for (i in axes.indices) drawCircle(ink,3.dp.toPx(),point(i,axes[i].score()))
                }
                Column(Modifier.weight(1.2f).padding(start=14.dp)) {
                    axes.forEach { row -> Hint(row.str("knowledge_point")+"  "+(row.score()*100).roundToInt()+"%") }
                    Hint("由上方起，顺时针排列")
                }
            }
        }
        if (w.mastery.any { it.str("subject")=="未分类" }) {
            var confirm by remember { mutableStateOf(false) }
            OutlinedButton(enabled=!w.busy && !w.running,onClick={confirm=true}) { Text("AI 整理学科") }
            if (confirm) Confirm("按学科整理？","将未分类知识点名称发送给当前解题模型，并根据结果更新学科归属。",{ confirm=false }) { w.organize() }
        }
    }
}

@Composable
fun Topic(w:Workspace,row:Row) {
    val name=row.str("knowledge_point")
    var edit by remember(name) { mutableStateOf(false) }
    val weak=row.long("wrong_count")>row.long("correct_count")
    LinkRow(if (weak) Icons.Default.Warning else Icons.Default.Star,name,
        row.str("subject")+" · 正确 ${row.long("correct_count")} · 错误 ${row.long("wrong_count")}") { w.go(Page.History,name) }
    LinearProgressIndicator(progress={ row.score() },modifier=Modifier.fillMaxWidth(),color=if (weak) colors.error else colors.primary)
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        TextButton(onClick={ w.go(Page.History,name) }) { Text("相关错题") }
        TextButton(onClick={ w.variant(name) },enabled=!w.running && !w.busy) { Text("举一反三") }
        TextButton(onClick={ edit=true }) { Text("调整学科") }
    }
    if (edit) {
        var value by remember { mutableStateOf(row.str("subject")) }
        AlertDialog(onDismissRequest={edit=false},title={Text(name)},text={Field("学科",value){value=it}},
            dismissButton={TextButton(onClick={edit=false}){Text("取消")}},
            confirmButton={TextButton(enabled=value.isNotBlank() && value.length<=40,onClick={edit=false;w.moveTopic(row,value)}){Text("保存")}})
    }
}
