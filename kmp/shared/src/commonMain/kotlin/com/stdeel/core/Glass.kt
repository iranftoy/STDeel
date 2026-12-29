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


import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.roundToInt

// A single backdrop, outside navigation. Only its display list is reused by lenses.
private val backdrop = staticCompositionLocalOf<GraphicsLayer?> { null }
@Composable internal expect fun Modifier.optics(radius: Dp): Modifier

@Composable
internal fun GlassRoot(enabled: Boolean, dark: Boolean, content: @Composable () -> Unit) {
    val layer = if (enabled) rememberGraphicsLayer() else null
    if (layer != null) {
        val base = colors.background
        Canvas(Modifier.fillMaxSize().drawWithContent {
            layer.record { this@drawWithContent.drawContent() }
            drawLayer(layer)
        }) {
            val w = size.width
            val h = size.height
            drawRect(base)
            fun pool(x: Float, y: Float, c: Color, r: Float) {
                val center = Offset(x*w,y*h)
                drawCircle(Brush.radialGradient(listOf(c.copy(alpha=if (dark) .48f else .71f),c.copy(alpha=0f)),
                    center,w*r),w*r,center)
            }
            pool(.95f,.15f,Color(0xff48d5cf),.78f)
            pool(.05f,.28f,Color(0xff7284ff),.85f)
            pool(.94f,.69f,Color(0xffad82fd),.89f)
            pool(.04f,.98f,Color(0xff5bcad7),.79f)
            for (i in 0..3) {
                val y = h*(.1f+i*.29f)
                val curve = Path().apply {
                    moveTo(-.1f*w,y+.16f*h)
                    cubicTo(w*.26f,y-.18f*h,w*.62f,y+.2f*h,w*1.12f,y-.14f*h)
                }
                val light = Color.White.copy(alpha=if (dark) .09f else .28f)
                drawPath(curve,Brush.verticalGradient(listOf(light.copy(alpha=0f),light,Color.Transparent),y-.15f*h,y+.18f*h),style=Stroke(w*.15f))
                drawPath(curve,light,style=Stroke(1.dp.toPx()))
            }
        }
    }
    CompositionLocalProvider(backdrop provides layer,content=content)
}

@Composable
internal fun GlassPane(modifier: Modifier=Modifier, corner: Dp=24.dp, lens: Boolean=true, content: @Composable () -> Unit) {
    val layer = backdrop.current
    val shape = RoundedCornerShape(corner)
    val dark = colors.background.luminance() < .45f
    val tint = colors.surface.copy(alpha=if (dark) .62f else .52f)
    val line = Color.White.copy(alpha=if (dark) .44f else .94f)
    val rim = Brush.linearGradient(listOf(line,Color.White.copy(alpha=.06f),line.copy(alpha=.65f)))
    Box(modifier.shadow(if (lens) 7.dp else 2.dp,shape,ambientColor=Color(0xff414470),spotColor=Color(0xff414470))
        .clip(shape).border(1.dp,rim,shape)) {
        if (layer != null && lens) {
            val position = remember { mutableStateOf(Offset.Zero) }
            Box(Modifier.matchParentSize().onGloballyPositioned { position.value=it.positionInRoot() }
                .optics(corner).drawWithContent {
                    val p = position.value
                    translate(-p.x,-p.y) { drawLayer(layer) }
                })
        }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(tint,tint.copy(alpha=tint.alpha-.15f)))))
        content()
    }
}

@Composable
internal fun GlassNavigation(w: Workspace,tabs: List<Page>,icons: List<ImageVector>) {
    val selected = tabs.indexOf(w.page)
    var drag by remember { mutableStateOf<Float?>(null) }
    val slot = animateFloatAsState(drag ?: selected.toFloat(), spring(.77f,520f))
    val scale = animateFloatAsState(if (drag==null) 1f else 1.12f,spring(.58f,440f))
    val ink = colors.primary
    GlassPane(Modifier.fillMaxWidth().padding(12.dp,6.dp,12.dp,10.dp),36.dp) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(70.dp).padding(6.dp)
            .pointerInput(tabs) {
                fun position(x: Float) = (x/size.width*tabs.size-.5f).coerceIn(0f,tabs.lastIndex.toFloat())
                detectHorizontalDragGestures(onDragStart={ drag=position(it.x) },
                    onDragEnd={ drag?.let { w.go(tabs[it.roundToInt()]) }; drag=null },
                    onDragCancel={ drag=null }) { change,_ -> drag=position(change.position.x) }
            }) {
            val itemWidth = maxWidth/tabs.size
            Box(Modifier.width(itemWidth).fillMaxHeight().graphicsLayer {
                translationX = size.width*slot.value
                scaleX=scale.value
                scaleY=scale.value
            }.background(ink.copy(alpha=.18f),CircleShape).border(1.dp,Color.White.copy(alpha=.65f),CircleShape))
            Row {
                tabs.forEachIndexed { i, page ->
                    val color = if (selected==i) ink else colors.onSurface
                    Column(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).clickable { w.go(page) },
                        Arrangement.Center,Alignment.CenterHorizontally) {
                        Icon(icons[i],null,tint=color,modifier=Modifier.size(22.dp))
                        Text(page.title,fontSize=12.sp,color=color,maxLines=1)
                    }
                }
            }
        }
    }
}

@Composable internal fun glassEnabled() = backdrop.current != null
