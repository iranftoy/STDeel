package com.stdeel.core

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.blur

@Composable
internal actual fun Modifier.optics(radius: Dp, moving: Boolean, focal: () -> Float): Modifier =
    if (moving) this.then(Modifier.desktopBlur()) else this

@Composable private fun Modifier.desktopBlur() = this.blur(6.dp)
