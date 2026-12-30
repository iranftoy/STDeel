package com.stdeel.core

import androidx.compose.animation.core.*
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.*
import kotlin.math.*

private val backdrop = staticCompositionLocalOf<GraphicsLayer?> { null }
@Composable internal fun glassEnabled() = backdrop.current != null
@Composable internal expect fun Modifier.optics(radius: Dp, moving: Boolean, focal: () -> Float): Modifier

// The wallpaper and the live page are separate display lists. The dock reads
// the page but is never part of that recording, including during a back swipe.
private fun Modifier.capture(layer: GraphicsLayer) = drawWithContent {
    layer.record { this@drawWithContent.drawContent() }
    drawLayer(layer)
}

@Composable
internal fun GlassRoot(enabled: Boolean, dark: Boolean, dock: Boolean,
                       navigation: @Composable () -> Unit, content: @Composable () -> Unit) {
    val wallpaper = if (enabled) rememberGraphicsLayer() else null
    val page = if (enabled) rememberGraphicsLayer() else null
    val base = colors.background
    val ink = if (dark) .54f else .93f
    Box(Modifier.fillMaxSize().then(if (page != null) Modifier.capture(page) else Modifier), contentAlignment=Alignment.TopCenter) {
        if (wallpaper != null) Box(Modifier.fillMaxSize().capture(wallpaper).drawWithCache {
            val w=size.width
            val h=size.height
            val wash = Brush.linearGradient(if (dark)
                listOf(Color(0xff101525),Color(0xff142c44),Color(0xff0b1427))
                else listOf(Color(0xffdbedff),Color(0xffedf5fa),Color(0xfff0e9ff)))
            // Large overlapping curved folds give a stationary spatial reference
            // for the lens when the content is dragged over it.
            fun fold(x: Float, y: Float, dx: Float, dy: Float, angle: Float, from: Color, to: Color) =
                Triple(angle,Rect(Offset(w*x,h*y),Size(w*dx,h*dy)),
                    Brush.linearGradient(listOf(from.copy(alpha=ink),to.copy(alpha=ink*.72f),to.copy(alpha=0f)),
                        Offset(w*x,h*y),Offset(w*(x+dx*.56f),h*(y+dy*.76f))))
            val folds = listOf(
                fold(.05f,-.27f,1.65f,.75f,38f,Color(0xff357bc9),Color(0xff3accde)),
                fold(-.94f,.09f,1.65f,.86f,-38f,Color(0xff7088f4),Color(0xffa6bcff)),
                fold(.30f,.39f,1.37f,.81f,38f,Color(0xff6354d9),Color(0xff72c4ff)),
                fold(-.16f,.67f,1.80f,.78f,-23f,Color(0xff177ed9),Color(0xff35cece))
            )
            val sweep = Path().apply {
                moveTo(-.1f*w, .64f*h)
                cubicTo(.22f*w, .33f*h, .85f*w, .50f*h, 1.1f*w, .18f*h)
                lineTo(1.1f*w, .32f*h)
                cubicTo(.90f*w, .56f*h, .16f*w, .38f*h, -.1f*w, .80f*h)
                close()
            }
            val silk = Brush.linearGradient(listOf(Color(0xff3bb8ef).copy(alpha=ink*.10f),
                Color(0xff536be9).copy(alpha=ink*.45f), Color(0xff90ecfa).copy(alpha=ink*.8f)),
                Offset(.08f*w,.68f*h), Offset(w,.26f*h))
            onDrawBehind {
                drawRect(base)
                drawRect(wash)
                folds.forEach { (a,b,paint) -> rotate(a,b.center) {
                    drawOval(paint,b.topLeft,b.size)
                } }
                drawPath(sweep,silk)
            }
        })
        CompositionLocalProvider(backdrop provides wallpaper, LocalContentColor provides colors.onSurface, content=content)
    }
    if (page == null) return
    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(),contentAlignment=Alignment.BottomCenter) {
        CompositionLocalProvider(backdrop provides page) {
            AnimatedVisibility(visible=dock,
                enter=fadeIn(tween(160,90))+slideInVertically(tween(255)) { it/2 },
                exit=fadeOut(tween(140))+slideOutVertically(tween(190)) { it/2 }) {
                Box(Modifier.widthIn(max=600.dp)) { navigation() }
            }
        }
    }
}

@Composable
internal fun GlassPane(modifier: Modifier=Modifier, corner: Dp=24.dp, lens: Boolean=true,
                       dock: Boolean=false, focal: () -> Float = { .35f }, content: @Composable () -> Unit) {
    val layer=backdrop.current
    val shape=RoundedCornerShape(corner)
    val dark=colors.background.luminance()<.45f
    val tint=colors.surface
    val white = Color.White.copy(alpha=if (dark) .38f else .84f)
    val rim=remember(white) { Brush.linearGradient(listOf(white,Color.Transparent,Color.White.copy(alpha=.14f),white)) }
    val strength=when { dark -> .60f; !lens -> .55f; else -> .34f }
    val glaze=remember(tint,dock) { Brush.verticalGradient(listOf(
        tint.copy(alpha=if (dock) strength+.04f else strength+.09f),
        tint.copy(alpha=if (dock) strength-.08f else strength-.06f))) }
    Box(modifier.shadow(if (dock) 14.dp else 3.dp,shape,ambientColor=Color(0xff213552),
        spotColor=Color(0xff162949)).clip(shape).border(.7.dp,rim,shape)) {
        if (lens && layer!=null) {
            val origin=remember { mutableStateOf(Offset.Zero) }
            Box(Modifier.matchParentSize().onGloballyPositioned { origin.value=it.positionInRoot() }
                .optics(corner,dock,focal).drawWithContent {
                    val p=origin.value
                    translate(-p.x,-p.y) { drawLayer(layer) }
                })
        }
        Box(Modifier.matchParentSize().background(glaze))
        content()
    }
}

@Composable
internal fun GlassNavigation(w: Workspace,tabs: List<Page>,icons: List<ImageVector>) {
    val index=tabs.indexOf(w.page)
    var last by remember { mutableIntStateOf(index.coerceAtLeast(0)) }
    SideEffect { if (index>=0) last=index }
    val selected=if (index<0) last else index
    var drag by remember { mutableStateOf<Float?>(null) }
    val slot=animateFloatAsState(drag ?: selected.toFloat(),spring(.74f,510f))
    val scale=animateFloatAsState(if (drag==null) 1f else 1.13f,spring(.60f,460f))
    val ink=colors.primary
    val dark=colors.background.luminance()<.45f
    GlassPane(Modifier.fillMaxWidth().padding(15.dp,6.dp,15.dp,10.dp),35.dp,
        dock=true,focal={ (slot.value+.5f)/tabs.size }) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(68.dp).padding(5.dp)
            .pointerInput(tabs) {
                fun position(x: Float)=(x/size.width*tabs.size-.5f).coerceIn(0f,tabs.lastIndex.toFloat())
                detectHorizontalDragGestures(onDragStart={ drag=position(it.x) },
                    onDragEnd={ drag?.let { w.go(tabs[it.roundToInt()]) }; drag=null },
                    onDragCancel={ drag=null }) { change,_ -> drag=position(change.position.x) }
            }) {
            val itemWidth=maxWidth/tabs.size
            val tint = if (dark) Color.White.copy(alpha=.15f) else Color.White.copy(alpha=.62f)
            Box(Modifier.width(itemWidth).fillMaxHeight().graphicsLayer {
                translationX=size.width*slot.value
                scaleX=scale.value
                scaleY=1f+(scale.value-1)*.62f
            }.clip(CircleShape).background(Brush.verticalGradient(listOf(tint,ink.copy(alpha=.15f))))
                .border(.8.dp,Brush.linearGradient(listOf(Color.White.copy(alpha=.86f),Color.Transparent,tint)),CircleShape))
            Row {
                tabs.forEachIndexed { i,page ->
                    val color=if (selected==i) ink else colors.onSurface
                    Column(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).clickable { w.go(page) }
                        .graphicsLayer {
                            val zoom=(1f-abs(slot.value-i)).coerceIn(0f,1f)
                            scaleX=1f+zoom*.08f
                            scaleY=scaleX
                        },Arrangement.Center,Alignment.CenterHorizontally) {
                        Icon(icons[i],null,tint=color,modifier=Modifier.size(21.dp))
                        Text(page.title,fontSize=12.sp,color=color,maxLines=1)
                    }
                }
            }
        }
    }
}
