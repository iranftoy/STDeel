package com.stdeel.core

import android.content.Context
import android.graphics.RuntimeShader
import android.os.Build
import android.os.PowerManager
import android.app.ActivityManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import android.graphics.RenderEffect

// Refract only the outer bevel. The center is a single lookup, and all text
// is drawn outside this layer so streaming output never enters the shader.
private const val lens = """
uniform shader scene;
uniform float2 bounds;
uniform float radius;
uniform float edge;
half4 main(float2 xy) {
    float2 d = xy - bounds * 0.5;
    float2 q = abs(d) - bounds * 0.5 + radius;
    float2 v = max(q, float2(0.0));
    float dist = radius - length(v) - min(max(q.x,q.y),0.0);
    if (dist >= edge) return scene.eval(xy);
    float2 n = sign(d) * (length(v) > 0.01 ? normalize(v) :
        (q.x > q.y ? float2(1.0,0.0) : float2(0.0,1.0)));
    float t = clamp(1.0-dist/edge,0.0,1.0);
    float2 delta = n * edge * (0.92*t*t);
    half4 sampleColor = scene.eval(xy-delta);
    sampleColor.r = scene.eval(xy-delta*1.13).r;
    sampleColor.b = scene.eval(xy-delta*0.87).b;
    float light = dot(n, float2(-0.55,-0.835));
    float shine = pow(abs(light),5.0) * smoothstep(0.52,1.0,t);
    return half4(sampleColor.rgb*(1.0-0.15*t) + half3(shine*0.68),sampleColor.a);
}
"""

@Composable
internal actual fun Modifier.optics(radius: Dp): Modifier {
    val context = LocalContext.current
    if (Build.VERSION.SDK_INT < 33 || context.getSystemService(ActivityManager::class.java).isLowRamDevice ||
        context.getSystemService(PowerManager::class.java).isPowerSaveMode) return this
    return withLens(radius)
}

@RequiresApi(33)
@Composable
private fun Modifier.withLens(radius: Dp): Modifier {
    val shader = remember { runCatching { RuntimeShader(lens) }.getOrNull() } ?: return this
    return graphicsLayer {
        if (size.minDimension > 0) {
            val r = minOf(radius.toPx(),size.minDimension/2)
            shader.setFloatUniform("bounds",size.width,size.height)
            shader.setFloatUniform("radius",r)
            shader.setFloatUniform("edge",r*.79f)
            renderEffect = RenderEffect.createRuntimeShaderEffect(shader,"scene").asComposeRenderEffect()
        }
    }
}
