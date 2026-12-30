// Root transition adapted from QPlayer shell/PageMotion.kt (Apache-2.0).
// STDeel keeps interactive back and the shared backdrop outside the zoom.
package com.stdeel.core

import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.*
import kotlin.math.abs
import androidx.compose.foundation.background
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal data class Route(val screen: Page, val depth: Int)
internal enum class Direction { Forward, Back, Tab }

internal fun direction(from: Route, to: Route): Direction = when {
    from.screen in tabs && to.screen in tabs -> Direction.Tab
    to.depth < from.depth || to.screen in tabs -> Direction.Back
    else -> Direction.Forward
}

// Animate the exposed width of the parent. Clipping that layer avoids seeing
// two sets of text through the glass. The wallpaper stays in the root.
@Composable
internal fun PageTransition(w: Workspace, backProgress: Float, content: @Composable (Page) -> Unit) {
    val current=Route(w.page,w.stack.size)
    val parent=w.stack.lastOrNull()?.let { Route(it,w.stack.lastIndex) }
    var lower by remember { mutableStateOf<Route?>(null) }
    var upper by remember { mutableStateOf(current) }
    var outgoing by remember { mutableStateOf<Route?>(null) }
    var exit by remember { mutableFloatStateOf(0f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var exposure by remember { mutableFloatStateOf(0f) }
    val saved=rememberSaveableStateHolder()
    val focus=LocalFocusManager.current
    LaunchedEffect(current) { focus.clearFocus() }

    LaunchedEffect(current,backProgress) {
        outgoing=null
        zoom=1f
        if (backProgress>0f && parent!=null) {
            lower=parent
            upper=current
            exposure=backProgress.coerceIn(0f,1f)
            return@LaunchedEffect
        }
        if (current!=upper && current!=lower) {
            val visible=if (exposure>.5f) lower ?: upper else upper
            when (direction(visible,current)) {
                Direction.Tab -> {
                    lower=null
                    exposure=0f
                    outgoing=visible
                    upper=current
                    exit=1f
                    zoom=0f
                    // Compose both pages before fading out. Overlap the end of
                    // the exit with entry so a slow first layout never reveals a blank root.
                    withFrameNanos { }
                    coroutineScope {
                        launch {
                            animate(1f,0f,animationSpec=tween(187,easing=CubicBezierEasing(.32f,0f,.67f,0f))) { value,_ -> exit=value }
                            outgoing=null
                        }
                        animate(0f,1f,animationSpec=tween(260,delayMillis=94,easing=CubicBezierEasing(.33f,1f,.68f,1f))) { value,_ -> zoom=value }
                    }
                    return@LaunchedEffect
                }
                Direction.Forward -> { lower=visible; upper=current; exposure=1f }
                Direction.Back -> { lower=current; upper=visible; exposure=0f }
            }
        }
        if (lower==null) return@LaunchedEffect
        val end=if (current==lower) 1f else 0f
        val distance=abs(end-exposure)
        if (distance>.001f) {
            // Wait for both pages to be measured. Expensive first composition
            // must not consume the entire first entrance animation.
            withFrameNanos { }
            animate(exposure,end,animationSpec=tween((120+215*distance).toInt(),
                easing=if(distance<.95f) LinearOutSlowInEasing else FastOutSlowInEasing)) { value,_ ->
                exposure=value
            }
        }
        lower=null
        upper=current
        exposure=0f
    }

    Box(Modifier.fillMaxSize().clipToBounds()) {
        for (route in listOfNotNull(outgoing,lower,upper).distinctBy { it.screen }) key(route.screen) {
            val behind=route==lower
            val leaving=route==outgoing
            val layer=if (behind) Modifier.drawWithContent {
                val edge=size.width*exposure
                clipRect(right=edge) { this@drawWithContent.drawContent() }
                val shade=20.dp.toPx()
                drawRect(Brush.horizontalGradient(listOf(Color.Transparent,Color.Black.copy(alpha=.12f)),
                    edge-shade,edge),Offset(edge-shade,0f),Size(shade,size.height))
            } else Modifier
            val inactive=if (route==current) Modifier else Modifier.clearAndSetSemantics { }.pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            }
            Box(Modifier.fillMaxSize().then(layer).then(inactive).graphicsLayer {
                translationX=if (behind) size.width*(exposure-1f)*.23f else size.width*exposure
                val amount=if (leaving) exit else zoom
                alpha=if (behind) .7f+.3f*exposure else amount
                scaleX=.94f+.06f*amount
                scaleY=scaleX
            }.then(if(outgoing!=null) Modifier.background(colors.background) else Modifier)) {
                saved.SaveableStateProvider(route.screen.name) { content(route.screen) }
            }
        }
    }
}
