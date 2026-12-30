package com.stdeel.core

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.*

// QPlayer's compact recommendation layout, using study covers drawn locally.
@Composable
internal fun Home(w: Workspace, files: Files) {
    val choose=files.camera ?: files.pick
    val enabled=!w.running && !w.busy
    val dark=colors.background.luminance()<.45f
    val hero=if (dark) listOf(Color(0xff555973),Color(0xff25262f))
        else listOf(Color(0xffd9deff),Color(0xffe9eaf7))
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(18.dp,4.dp,18.dp,if(glassEnabled()) 104.dp else 24.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp)) {
        item {
            Text("拍照识题 · AI 解题 · 多模型自动切换",fontSize=14.sp,color=colors.onSurfaceVariant)
        }
        item {
            Box(Modifier.fillMaxWidth().pressCard(20.dp,enabled,choose).background(Brush.linearGradient(hero))) {
                CoverStack(Modifier.align(Alignment.CenterEnd).padding(end=18.dp).fillMaxWidth(.43f).height(124.dp))
                Column(Modifier.fillMaxWidth(.58f).padding(start=20.dp,top=23.dp,bottom=20.dp)) {
                    Text(if(files.camera!=null) "拍照识题" else "选择图片文件",fontSize=24.sp,fontWeight=FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text("支持一图多题",fontSize=13.sp,color=colors.onSurface.copy(.76f))
                    Spacer(Modifier.height(26.dp))
                    Row(Modifier.clip(CircleShape).background(colors.primary).padding(horizontal=19.dp,vertical=12.dp),
                        horizontalArrangement=Arrangement.spacedBy(7.dp),verticalAlignment=Alignment.CenterVertically) {
                        Symbol(if(files.camera==null) "photo" else "camera",colors.onPrimary,side=19.dp)
                        Text(if(files.camera==null) "选择图片" else "拍照",fontSize=15.sp,fontWeight=FontWeight.SemiBold,color=colors.onPrimary)
                    }
                }
            }
        }
        if(w.running || w.solveError.isNotEmpty() || w.results.isNotEmpty()) item {
            Sheet {
                val title=when {
                    w.running -> if (w.answer.isBlank()) "正在识别题目…" else "正在解答…"
                    w.solveError.isNotEmpty() -> "解题未完成"
                    else -> "共识别 ${w.results.size} 道题"
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title,fontWeight=FontWeight.Bold)
                        Hint(w.solveError.ifBlank { w.solvingModel })
                    }
                    TextButton(onClick={ w.go(Page.Answer) }) { Text(if(w.running) "查看进度" else "查看") }
                }
                if(w.running) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        item {
            Spacer(Modifier.height(10.dp))
            Text("学习工具",fontWeight=FontWeight.Bold,fontSize=20.sp)
        }
        item {
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                ToolCover(Modifier.weight(1f),true,enabled,files.pick)
                ToolCover(Modifier.weight(1f),false,true) { w.go(Page.History) }
            }
        }
    }
}

@Composable
private fun Modifier.pressCard(corner:Dp,enabled:Boolean,action:()->Unit): Modifier {
    val source=remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale=animateFloatAsState(if(pressed) .966f else 1f,spring(.74f,530f))
    return graphicsLayer { scaleX=scale.value; scaleY=scale.value; alpha=if(enabled) 1f else .64f }
        .clip(RoundedCornerShape(corner)).clickable(source,null,enabled=enabled,onClick=action)
}

@Composable
private fun ToolCover(modifier:Modifier,album:Boolean,enabled:Boolean,onClick:()->Unit) {
    Box(modifier.heightIn(max=245.dp).aspectRatio(1f).pressCard(16.dp,enabled,onClick)) {
        Canvas(Modifier.matchParentSize()) {
            scale(size.width/200f,size.height/200f,Offset.Zero) {
                if (album) mountains() else tower()
                drawRect(Brush.verticalGradient(listOf(Color.Transparent,Color(0x700d1229)),105f,204f),size=Size(200f,200f))
            }
        }
        Box(Modifier.padding(14.dp)) { Symbol(if(album) "photo" else "history",Color.White,side=24.dp) }
        Text(if(album) "从相册选择" else "历史记录",Modifier.align(Alignment.BottomStart).padding(15.dp),
            color=Color.White,fontSize=19.sp,lineHeight=22.sp,fontWeight=FontWeight.Bold)
    }
}

private fun DrawScope.land(color:Long,vararg points:Int) {
    val path=Path().apply {
        moveTo(points[0].toFloat(),points[1].toFloat())
        for(i in 2 until points.size step 2) lineTo(points[i].toFloat(),points[i+1].toFloat())
        close()
    }
    drawPath(path,Color(color))
}

private fun DrawScope.mountains() {
    drawRect(Brush.verticalGradient(listOf(Color(0xff238ba6),Color(0xffa9e4d7),Color(0xfff4efbf)),0f,112f),size=Size(200f,200f))
    drawCircle(Color(0x45ffefc3),38f,Offset(140f,58f))
    drawCircle(Color(0xfffff0c3),26f,Offset(140f,58f))
    land(0xff81bbbc,0,96,61,60,85,79,124,51,160,89,200,65,200,130,0,130)
    land(0xffe6f4e4,92,74,124,51,146,74,125,63,117,73,115,64)
    land(0xff328e9a,0,80,36,91,72,58,101,97,124,89,165,109,200,78,200,135,0,135)
    land(0xffdeeee1,49,79,72,58,88,80,74,71,70,81,66,72)
    drawRect(Brush.verticalGradient(listOf(Color(0xff8edfcc),Color(0xff18648c)),117f,200f),Offset(0f,117f),Size(200f,83f))
    for(i in 0..12) {
        val x=139f+sin(i*4.0).toFloat()*11
        val y=120f+3.6f*i
        drawLine(Color(0x99ffefb5),Offset(x-12+i*.6f,y),Offset(x+8,y),1.45f,StrokeCap.Round)
    }
    land(0xff195b77,0,74,28,93,63,102,96,125,0,133)
    land(0xff103c55,0,115,61,135,26,149,147,179,200,164,200,200,0,200)
    land(0xff144662,200,80,158,107,137,116,200,129)
    for(i in 0..14) {
        val x=i*5
        val base=122+x/4
        val h=(11+abs(sin(i*1.8))*32-i).toInt()
        land(0xff103c55,x-7,base,x,base-h,x+7,base)
    }
    for(i in 0..2) {
        val x=69f+14*i
        val y=39f-7*(i%2)
        drawPath(Path().apply { moveTo(x-6,y-3); quadraticTo(x-1,y-2,x,y+1); quadraticTo(x+1,y-3,x+6,y-4) },
            Color(0xff21546a),style=Stroke(1.6f,cap=StrokeCap.Round))
    }
}

private fun DrawScope.tower() {
    drawRect(Brush.verticalGradient(listOf(Color(0xffbc4857),Color(0xfffa9368),Color(0xffffd198)),0f,147f),size=Size(200f,200f))
    drawCircle(Color(0xffffdca3),39f,Offset(73f,98f))
    for(i in 0..4) {
        val x=i*45f
        drawRoundRect(Color(0x48ffeecb),Offset(x-14,76f-i*9),Size(51f,4f),CornerRadius(2f))
    }
    land(0xffc95e53,0,130,30,105,61,131,87,120,132,143,200,104,200,200,0,200)
    land(0xff773150,0,200,0,131,23,114,48,131,48,148,88,130,106,132,200,147,200,200)
    land(0xffed8153,108,83,156,83,156,200,108,200)
    land(0xff923b48,156,83,180,79,180,200,156,200)
    land(0xff653046,102,86,119,54,150,54,162,86)
    land(0xff482945,150,54,169,54,186,86,162,86)
    land(0xff592c45,120,54,135,22,150,54)
    drawLine(Color(0xff54253e),Offset(135f,14f),Offset(135f,32f),2f)
    drawCircle(Color(0xffffe5ae),3.5f,Offset(135f,14f))
    drawCircle(Color(0xff964141),20f,Offset(132f,108f))
    drawCircle(Color(0xffffe7b2),17f,Offset(132f,108f))
    for(i in 0..11) rotate(30f*i,Offset(132f,108f)) {
        drawLine(Color(0xff883643),Offset(132f,93f),Offset(132f,96f),1.6f)
    }
    drawLine(Color(0xff682b43),Offset(132f,108f),Offset(132f,97f),2.4f,StrokeCap.Round)
    drawLine(Color(0xff682b43),Offset(132f,108f),Offset(140f,112f),2.4f,StrokeCap.Round)
    drawRect(Color(0xffffac67),Offset(105f,128f),Size(55f,5f))
    for (x in listOf(114f,129f,144f,164f)) drawRoundRect(Color(0xff682e49),Offset(x,140f),Size(7f,26f),CornerRadius(4f))
    for(i in 0..6) drawCircle(Color(0xff452a45),20f,Offset(i*36f,176f+sin(4.0*i).toFloat()*16))
    drawRect(Color(0xff452a45),Offset(0f,181f),Size(200f,19f))
}

@Composable
private fun CoverStack(modifier:Modifier) {
    Canvas(modifier) {
        val width=minOf(size.width/1.58f,size.height*.84f)
        val u=width/100f
        translate(size.width-width*1.58f,(size.height-width)/2) {
            scale(u,u,Offset.Zero) {
                for(i in 0..2) {
                    val s=72f+14f*i
                    val x=i*29f
                    val top=(100-s)/2
                    drawRoundRect(Color(0x22000000),Offset(x-3,top+2),Size(s,s),CornerRadius(13f))
                    drawRoundRect(listOf(Color(0xff519b9f),Color(0xfff5a363),Color(0xff5559ad))[i],
                        Offset(x,top),Size(s,s),CornerRadius(12f))
                    for (j in 1..4) drawCircle(Color(0x40ffffff),j*6f,Offset(x+27,50f),style=Stroke(1.25f))
                }
                translate(58f,0f) {
                    drawRoundRect(Brush.linearGradient(listOf(Color(0xff8287e4),Color(0xff353584)),Offset.Zero,Offset(96f,98f)),
                        size=Size(100f,100f),cornerRadius=CornerRadius(12f))
                    for(i in 1..9) {
                        drawLine(Color(0x27ffffff),Offset(i*10f,6f),Offset(i*10f,94f))
                        drawLine(Color(0x27ffffff),Offset(6f,i*10f),Offset(94f,i*10f))
                    }
                    drawCircle(Color(0xfff8b45d),17f,Offset(32f,39f))
                    drawCircle(Color(0xffffd491),11f,Offset(29f,35f))
                    land(0xfffffaf0,14,45,33,42,49,50,66,42,86,45,82,74,63,73,49,80,35,73,18,74)
                    land(0xffccccfc,49,50,66,42,86,45,82,74,63,73,49,80)
                    for (i in 0..2) {
                        drawLine(Color(0xff9295dc),Offset(23f,51f+6*i),Offset(42f,55f+6*i),1.8f)
                        drawLine(Color(0xff777bc5),Offset(56f,55f+6*i),Offset(76f,51f+6*i),1.8f)
                    }
                    land(0xffff9459,68,47,76,46,74,64,71,60,67,64)
                    land(0xffffedba,67,12,70,23,80,26,70,29,67,39,64,29,54,26,64,23)
                }
            }
        }
    }
}

@Composable
internal fun AnswerPage(w:Workspace,files:Files) {
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        if (w.running || w.solveError.isNotBlank()) {
            w.photo?.let { photo ->
                item {
                    Image(photo.bitmap,"原题",Modifier.fillMaxWidth().heightIn(max=210.dp).clip(radius)
                        .clickable(enabled=!w.running) { files.crop(photo) })
                }
            }
            item {
                Sheet {
                    if (w.running) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Heading(if(w.answer.isBlank()) "正在识别题目…" else "正在解答…")
                        Hint(w.solvingModel)
                        TextButton(onClick=w::stop) { Text("停止解题") }
                    } else {
                        Text(w.solveError,color=colors.error)
                        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            Button(onClick={ w.go(Page.Models) }) { Text("模型配置") }
                            OutlinedButton(onClick=w::retrySolve) { Text("重试") }
                            w.photo?.let { TextButton(onClick={ files.crop(it) }) { Text("裁切") } }
                        }
                    }
                    if(w.answer.isNotBlank()) SelectionContainer { AnswerText(w.answer,w.running) }
                }
            }
        } else {
            itemsIndexed(w.results,key={ _,row -> row.long("id") }) { i,row ->
                Sheet {
                    Hint("第 ${i+1} 题  ·  "+row.str("subject"))
                    AnswerText(row.str("question_text"))
                    if (row.tags().isNotEmpty()) Hint(row.tags().joinToString("  ·  "))
                    HorizontalDivider(color=colors.onSurface.copy(.08f))
                    Heading(if(row.long("matched")==1L) "标准答案" else "答案")
                    SelectionContainer { AnswerText(row.str("answer")) }
                    if(row.str("solution").isNotEmpty()) {
                        Heading("解答过程")
                        SelectionContainer { AnswerText(row.str("solution")) }
                    }
                    Actions(w,row)
                }
            }
        }
    }
}
