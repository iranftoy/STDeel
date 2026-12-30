// Glass interaction adapted from miuix v0.9.4's IosLiquidGlassNavigationBar.
// Copyright 2026, compose-miuix-ui contributors. SPDX-License-Identifier: Apache-2.0

// Adapted from QPlayer 39a7e46 shell/BottomNav.kt for STDeel routes,
// tabs, Material colors and the window insets handled by GlassRoot.
package com.stdeel.core

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.innerShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.highlight.BloomStroke
import top.yukonga.miuix.kmp.blur.highlight.Highlight
import top.yukonga.miuix.kmp.blur.highlight.LightPosition
import top.yukonga.miuix.kmp.blur.highlight.LightSource
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

private val SelectionGlow = Highlight(
    width = 1.dp,
    style = BloomStroke(
        color = Color.White.copy(alpha = 0.12f),
        innerBlurRadius = 2.dp,
        primaryLight = LightSource(LightPosition(0.5f, -0.3f, -0.05f), Color.White, 1f),
        secondaryLight = LightSource(LightPosition(0.5f, 0.8f, -0.5f), Color.White, 0.4f),
        dualPeak = true,
    ),
)

/**
 * The liquid glass bottom bar (`LiquidGlassNavigation.qml`): a 64 dp capsule
 * inset 24 dp at the sides, with the SukiSU-Nova / miuix example's damped indicator.
 */
@Composable
internal fun LiquidGlassNavigation(
    currentIndex: Int,
    backdrop: Backdrop?,
    onNavigate: (Int) -> Unit,
) {
    val items = tabs
    val dark = colors.background.luminance() < .45f
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val navigate by rememberUpdatedState(onNavigate)
    val scope = rememberCoroutineScope()
    val selectedIndex = currentIndex.coerceIn(items.indices)
    val motion = remember(scope, items.size) { GlassTabMotion(scope, selectedIndex, items.lastIndex) }
    LaunchedEffect(motion, selectedIndex) { motion.sync(selectedIndex) }
    val activate: (Int) -> Unit = { index ->
        motion.activate(index)
        navigate(index)
    }
    val panelLayer: GraphicsLayerScope.() -> Unit = {
        translationX = motion.panelOffset(size.width, 4.dp.toPx())
        val factor = motion.panelScale(size.width, 16.dp.toPx())
        scaleX = factor
        scaleY = factor
    }
    val glass = backdrop
    Box(Modifier.fillMaxWidth().height(64.dp)) {
        BoxWithConstraints(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).height(64.dp)
                .glassTabGestures(motion, items.size, rtl) { navigate(it) },
        ) {
            val tabWidth = ((maxWidth - 8.dp) / items.size).coerceAtLeast(0.dp)
            val indicatorLayer: GraphicsLayerScope.() -> Unit = {
                val shift = motion.slot * tabWidth.toPx() * if (rtl) -1f else 1f
                translationX = shift + motion.panelOffset(size.width * items.size + 8.dp.toPx(), 4.dp.toPx())
                scaleX = motion.scaleX
                scaleY = motion.scaleY
            }
            val indicator = Modifier.align(Alignment.CenterStart).padding(start = 4.dp)
                .width(tabWidth).height(56.dp)
            val selectionFill = colors.onSurface.copy(alpha = if (dark) 0.12f else 0.06f)
            if (glass == null) {
                Box(Modifier.fillMaxSize().graphicsLayer(panelLayer).playbackGlass(null, CircleShape))
                Box(indicator.graphicsLayer(indicatorLayer).background(selectionFill, CircleShape))
            }
            GlassTabsRow(
                items, selectedIndex, activate, colors.onSurface,
                modifier = if (glass != null) {
                    Modifier.playbackGlass(glass, CircleShape, panelLayer)
                        .glassPressLight(motion, tabWidth, rtl)
                } else Modifier.graphicsLayer(panelLayer),
                selectedTint = if (glass == null) colors.primary else colors.onSurface,
            )
            if (glass != null && tabWidth > 0.dp) {
                // Refract the accent-colored tabs, not an independent second selection indicator.
                val accentLayer = rememberLayerBackdrop()
                val selectionBackdrop = remember(glass, accentLayer) { TabBackdrop(glass, accentLayer) }
                GlassTabsRow(
                    items, selectedIndex, null, colors.primary,
                    modifier = Modifier.clearAndSetSemantics {}.alpha(0f).layerBackdrop(accentLayer)
                        .playbackGlass(glass, CircleShape, panelLayer)
                        .glassPressLight(motion, tabWidth, rtl),
                    motion = motion,
                )
                Box(
                    indicator.drawBackdrop(
                        backdrop = selectionBackdrop,
                        shape = { CircleShape },
                        effects = {
                            val press = motion.progress
                            capsuleLens(10.dp.toPx() * press, 14.dp.toPx() * press, depth = true, dispersion = 0.5f)
                        },
                        highlight = {
                            motion.progress.takeIf { it > 0f }?.let { SelectionGlow.copy(alpha = it) }
                        },
                        layerBlock = indicatorLayer,
                        onDrawSurface = {
                            val press = motion.progress
                            drawRect(selectionFill, alpha = 1f - press)
                            drawRect(Color.Black, alpha = 0.03f * press)
                        },
                    ).innerShadow(CircleShape) {
                        radius = 8.dp.toPx() * motion.progress
                        color = Color.Black.copy(alpha = 0.15f)
                        alpha = motion.progress
                    },
                )
            }
        }
    }
}

@Composable
private fun GlassTabsRow(
    items: List<Page>,
    currentIndex: Int,
    activate: ((Int) -> Unit)?,
    tint: Color,
    modifier: Modifier,
    selectedTint: Color = tint,
    motion: GlassTabMotion? = null,
) {
    Row(modifier.fillMaxSize().padding(4.dp).selectableGroup()) {
        items.forEachIndexed { index, item ->
            val selected = index == currentIndex
            val color = if (selected) selectedTint else tint
            val tab = if (activate != null) {
                Modifier.semantics(mergeDescendants = true) {
                    this.selected = selected
                    role = Role.Tab
                    onClick { activate(index); true }
                }.onKeyEvent { event ->
                    when (event.key) {
                        Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                            if (event.type == KeyEventType.KeyUp) activate(index)
                            true
                        }
                        else -> false
                    }
                }.focusable()
            } else Modifier
            Column(
                modifier = tab.weight(1f).fillMaxHeight().padding(horizontal = 2.dp).then(
                    if (motion == null) Modifier else Modifier.graphicsLayer {
                        val factor = 1f + 0.2f * motion.progress
                        scaleX = factor
                        scaleY = factor
                    },
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            ) {
                TabIcon(item,color)
                Text(
                    text = item.title, color = color, fontSize = 11.sp, lineHeight = 15.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun Modifier.glassPressLight(
    motion: GlassTabMotion,
    tabWidth: Dp,
    rtl: Boolean,
): Modifier =
    clip(CircleShape).drawWithCache {
        val radius = (size.minDimension * 1.2f).coerceAtLeast(1f)
        val spot = Color.White.copy(alpha = 0.12f)
        val brush = Brush.radialGradient(
            0f to spot, 0.5f to spot, 1f to Color.Transparent, center = Offset.Zero, radius = radius,
        )
        val tabWidthPx = tabWidth.toPx()
        val inset = 4.dp.toPx()
        onDrawWithContent {
            val light = motion.brightness
            if (light > 0f) {
                val center = inset + (motion.slot + 0.5f) * tabWidthPx
                drawRect(Color.White, alpha = 0.06f * light, blendMode = BlendMode.Plus)
                translate(if (rtl) size.width - center else center, size.height * 0.5f) {
                    drawCircle(brush, radius, Offset.Zero, alpha = light, blendMode = BlendMode.Plus)
                }
            }
            drawContent()
        }
    }

// The page remains available wherever the enlarged indicator extends past the bar.
private class TabBackdrop(private val page: Backdrop, private val accent: Backdrop) : Backdrop {
    override val isCoordinatesDependent: Boolean = page.isCoordinatesDependent || accent.isCoordinatesDependent
    override val offsetResidualX: Float get() = page.offsetResidualX
    override val offsetResidualY: Float get() = page.offsetResidualY

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
        downscaleFactor: Int,
    ) {
        with(page) { drawBackdrop(density, coordinates, layerBlock, downscaleFactor) }
        with(accent) { drawBackdrop(density, coordinates, layerBlock, downscaleFactor) }
    }
}
