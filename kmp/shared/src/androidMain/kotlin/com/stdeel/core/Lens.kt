package com.stdeel.core

import android.app.ActivityManager
import android.os.Build
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

@Composable
internal actual fun allowGlassEffects(): Boolean {
    if (Build.VERSION.SDK_INT < 33) return false
    val context = LocalContext.current
    return context.getSystemService(ActivityManager::class.java)?.isLowRamDevice != true &&
        context.getSystemService(PowerManager::class.java)?.isPowerSaveMode != true
}
