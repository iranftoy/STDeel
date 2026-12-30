// Adapted from QPlayer shell/BottomNav.kt (Apache-2.0) for Compose Material 3.
// Glass interaction from miuix v0.9.4's IosLiquidGlassNavigationBar.
// Copyright 2026, compose-miuix-ui contributors. See third-party/qplayer.
package com.stdeel.core

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.abs

private val backdrop = staticCompositionLocalOf<androidx.compose.ui.graphics.layer.GraphicsLayer?> { null }
@Composable internal fun glassEnabled() = backdrop.current != null
@Composable internal expect fun Modifier.optics(radius: Dp, moving: Boolean, focal: () -> Float): Modifier

@Composable
internal fun GlassRoot(enabled: Boolean, dock: Boolean, navigation: @Composable () -> Unit, content: @Composable () -> Unit) {
    val page = if (enabled) rememberGraphicsLayer() else null
    val background = colors.background
    CompositionLocalProvider(backdrop provides page) {
        val capture = if (page == null) Modifier else Modifier.drawWithContent {
            page.record { drawRect(background); this@drawWithContent.drawContent() }
            drawLayer(page)
        }
        Box(Modifier.fillMaxSize().then(capture)) { content() }
        if (page != null) Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(),contentAlignment=Alignment.BottomCenter) {
            AnimatedVisibility(visible=dock,
                enter=fadeIn(tween(160,90))+slideInVertically(tween(255)) { it/2 },
                exit=fadeOut(tween(140))+slideOutVertically(tween(190)) { it/2 }) {
                Box(Modifier.widthIn(max=600.dp).padding(bottom=8.dp)) { navigation() }
            }
        }
    }
}

@Composable
internal fun PageHeader(w:Workspace, screen:Page) {
    val root=screen in tabs
    val title=when(screen) {
        Page.Home -> "思谛"
        Page.Knowledge -> "知识点统计"
        Page.Library -> "标准答案库"
        else -> screen.title
    }
    Row(Modifier.fillMaxWidth().height(if(root) 72.dp else 60.dp)
        .padding(start=if(root) 20.dp else 6.dp,end=10.dp),verticalAlignment=Alignment.CenterVertically) {
        if (!root) IconButton(onClick=w::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack,"返回") }
        Text(title,Modifier.weight(1f),fontSize=if(root) 28.sp else 20.sp,fontWeight=FontWeight.Bold)
        if (screen==Page.Home) IconButton(onClick={ w.go(Page.Models) }) {
            Symbol("models",colors.onSurface,"模型配置")
        }
        if (screen==Page.Answer || screen==Page.Home) IconButton(onClick={ w.go(Page.History) }) {
            Symbol("history",colors.onSurface,"历史记录")
        }
        if (screen==Page.Settings) IconButton(onClick={ w.go(Page.Logs) }) { Icon(Icons.Default.Info,"故障记录") }
    }
}

@Composable
internal fun Symbol(id:String, tint:Color, label:String?=null, side:Dp=23.dp) {
    Canvas(Modifier.size(side).then(if(label==null) Modifier else Modifier.semantics { contentDescription=label })) {
        val u=size.width/24
        fun p(x:Number,y:Number)=Offset(x.toFloat()*u,y.toFloat()*u)
        val stroke=Stroke(2*u,cap=StrokeCap.Round,join=StrokeJoin.Round)
        fun line(x:Number,y:Number,a:Number,b:Number)=drawLine(tint,p(x,y),p(a,b),2*u,StrokeCap.Round)
        fun rect(x:Number,y:Number,w:Number,h:Number,r:Number)=drawRoundRect(tint,p(x,y),Size(w.toFloat()*u,h.toFloat()*u),CornerRadius(r.toFloat()*u),style=stroke)
        when(id) {
            "history" -> {
                drawArc(tint,218f,305f,false,p(3,3),Size(18*u,18*u),style=stroke)
                line(2,4,2,9); line(2,9,7,9); line(12,7,12,12); line(12,12,15.5,14.5)
            }
            "models" -> for ((y,x) in listOf(6 to 8,12 to 16,18 to 10)) {
                line(3,y,x-2,y); line(x+2,y,21,y); drawCircle(tint,2*u,p(x,y),style=stroke)
            }
            "chart" -> { rect(3,3,18,18,5); line(8,12,8,16); line(12,8,12,16); line(16,10,16,16) }
            "books" -> { rect(3,4,5,16,1.5); rect(8,4,5,16,1.5); rotate(-13f,p(17,12)) { rect(15,5,5,15,1.5) } }
            "camera" -> {
                rect(2,6,20,15,4); drawCircle(tint,4*u,center+Offset(0f,1.5f*u),style=stroke)
                line(8,6,10,3); line(10,3,14,3); line(14,3,16,6)
            }
            "photo" -> {
                rect(3,3,18,18,4); drawCircle(tint,2*u,p(15,8))
                line(4,16,9,11); line(9,11,17,20); line(15,17,20,12)
            }
        }
    }
}

@Composable
private fun TabIcon(page:Page, ink:Color) {
    when(page) {
        Page.Home -> Icon(Icons.Default.Home, null,Modifier.size(23.dp), tint=ink)
        Page.Knowledge -> Symbol("chart",ink)
        Page.Library -> Symbol("books",ink)
        else -> Icon(Icons.Default.Settings,null,Modifier.size(22.dp),tint=ink)
    }
}

@Composable
internal fun Sidebar(w:Workspace) {
    NavigationRail(containerColor=colors.background,windowInsets=WindowInsets(0)) {
        Spacer(Modifier.height(16.dp))
        for (tab in tabs) NavigationRailItem(selected=w.page==tab,onClick={w.go(tab)},
            icon={ TabIcon(tab,if (tab==w.page) colors.primary else colors.onSurface) },label={Text(tab.title)})
    }
    VerticalDivider(color=colors.onSurface.copy(alpha=.09f))
}

@Composable
private fun TabRow(w:Workspace,selected:Int, motion:GlassTabMotion?=null) {
    Row(Modifier.fillMaxSize().padding(4.dp).selectableGroup()) {
        tabs.forEachIndexed { i,tab ->
            val ink=if (selected==i) colors.primary else colors.onSurface
            Column(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).selectable(
                selected==i,role=Role.Tab,onClick={ motion?.activate(i); w.go(tab) }).graphicsLayer {
                    if (motion!=null) {
                        scaleX=1f+.20f*motion.progress*(1f-abs(motion.slot-i)).coerceAtLeast(0f)
                        scaleY=scaleX
                    }
                },Arrangement.spacedBy(2.dp,Alignment.CenterVertically),Alignment.CenterHorizontally) {
                TabIcon(tab,ink)
                Text(tab.title,fontSize=11.sp,lineHeight=15.sp,color=ink,maxLines=1,
                    fontWeight=if(selected==i) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

@Composable
internal fun MaterialTabs(w:Workspace) {
    Box(Modifier.fillMaxWidth().height(65.dp).background(colors.background)) {
        HorizontalDivider(color=colors.onSurface.copy(alpha=.09f))
        TabRow(w,tabs.indexOf(w.page))
    }
}

@Composable
internal fun GlassNavigation(w: Workspace) {
    val page = backdrop.current ?: return
    val index = tabs.indexOf(w.page)
    var last by remember { mutableIntStateOf(index.coerceAtLeast(0)) }
    SideEffect { if(index>=0) last=index }
    val selected=if(index<0) last else index
    val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
    val scope=rememberCoroutineScope()
    val motion=remember(scope) { GlassTabMotion(scope,selected,tabs.lastIndex) }
    LaunchedEffect(selected) { motion.sync(selected) }
    val dark=colors.background.luminance()<.45f
    val tint=colors.surface
    val ink=colors.onSurface
    val origin=remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal=24.dp).height(64.dp)
        .glassTabGestures(motion,tabs.size,rtl) { w.go(tabs[it]) }) {
        val width = (maxWidth - 8.dp)/tabs.size
        Box(Modifier.matchParentSize().graphicsLayer {
            translationX=motion.panelOffset(size.width,4.dp.toPx())
            scaleX=motion.panelScale(size.width,8.dp.toPx()); scaleY=scaleX
        }.shadow(10.dp,CircleShape,ambientColor=Color.Black.copy(.16f),spotColor=Color.Black.copy(.17f))
            .clip(CircleShape).border(.8.dp,Brush.verticalGradient(listOf(Color.White.copy(if(dark) .22f else .88f),
                Color.Transparent,ink.copy(.08f))),CircleShape)) {
            Box(Modifier.matchParentSize().onGloballyPositioned { origin.value=it.positionInRoot() }
                .optics(32.dp,true) { (motion.slot+.5f)/tabs.size }
                .drawWithContent { val p=origin.value; translate(-p.x,-p.y) { drawLayer(page) } })
            Box(Modifier.matchParentSize().background(tint.copy(if(dark) .45f else .53f)))
        }
        val selection=ink.copy(alpha=if(dark) .12f else .065f)
        Box(Modifier.align(Alignment.CenterStart).padding(start=4.dp).width(width).height(56.dp)
            .graphicsLayer {
                translationX=motion.slot*size.width*(if(rtl) -1 else 1)+motion.panelOffset(size.width*tabs.size,4.dp.toPx())
                scaleX=motion.scaleX; scaleY=motion.scaleY
            }.clip(CircleShape).background(selection).drawWithContent {
                drawContent()
                val light=motion.brightness
                if (light>0f) {
                    drawRect(Color.White,alpha=.16f*light)
                    drawRoundRect(Color.White,alpha=.72f*light,cornerRadius=CornerRadius(size.height/2),style=Stroke(2.dp.toPx()))
                }
            })
        TabRow(w,selected,motion)
    }
}
