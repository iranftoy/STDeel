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

import android.graphics.Shader
import androidx.compose.ui.unit.dp

// The incident ray meets a circular edge with a varying surface normal.
// Apply Snell's law with n = 1.5. Only the bezel needs separate R/B taps.
private const val lens = """
uniform shader scene;
uniform float2 bounds;
uniform float radius;
uniform float edge;
uniform float focus;
uniform float dock;
half4 main(float2 xy) {
    float2 p = xy - bounds * .5;
    float2 q = abs(p) - bounds * .5 + radius;
    float2 c = max(q, float2(0.0));
    float l = length(c);
    float depth = radius - l - min(max(q.x,q.y),0.0);
    float2 n = sign(p) * (l>.001 ? c/l : (q.x>q.y ? float2(1.,0.) : float2(0.,1.)));
    float s = clamp(1.0-depth/edge,0.0,.998);
    float ci = sqrt(1.0-s*s);
    float st = s/1.5;
    float ct = sqrt(1.0-st*st);
    float slope = (s*ct-st*ci)/(ci*ct+s*st);
    float2 ray = xy;
    if (dock>.5) {
        float2 center = float2(focus*bounds.x,bounds.y*.5);
        float2 delta = xy-center;
        float r = length(delta)/(bounds.y*.64);
        ray -= delta*(1.-smoothstep(.14,1.,r))*.35;
    }
    if (s<=0.) return scene.eval(ray);
    float2 travel = n*edge*slope*(1.16+0.47*dock);
    half4 color = scene.eval(ray-travel);
    color.r = scene.eval(ray-travel*1.045).r;
    color.b = scene.eval(ray-travel*.955).b;
    float2 lamp = normalize(float2(focus-.74,-.66)-p/bounds);
    float reflection = pow(abs(dot(n,lamp)),8.)*pow(s,7.);
    float caustic = pow(s,5.)*pow(1.-s,2.)*42.;
    return half4(color.rgb*(1.-.15*s)+half3(reflection*.46+caustic*.18),color.a);
}
"""

@Composable
internal actual fun Modifier.optics(radius: Dp, moving: Boolean, focal: () -> Float): Modifier {
    val context=LocalContext.current
    val reduced=remember(context) {
        context.getSystemService(ActivityManager::class.java).isLowRamDevice ||
            context.getSystemService(PowerManager::class.java).isPowerSaveMode
    }
    if (Build.VERSION.SDK_INT < 31 || reduced) return this
    return applyOptics(radius,moving,focal)
}

@RequiresApi(31)
@Composable
private fun Modifier.applyOptics(radius: Dp, moving: Boolean, focal: () -> Float): Modifier {
    val density=androidx.compose.ui.platform.LocalDensity.current
    val blur=remember(moving,density) {
        val width=with(density) { if (moving) 6.dp.toPx() else 2.5.dp.toPx() }
        RenderEffect.createBlurEffect(width,width,Shader.TileMode.CLAMP)
    }
    if (Build.VERSION.SDK_INT < 33) return graphicsLayer { renderEffect=blur.asComposeRenderEffect() }
    return withLens(radius,moving,focal,blur)
}

@RequiresApi(33)
@Composable
private fun Modifier.withLens(radius: Dp, moving: Boolean, focal: () -> Float, blur: RenderEffect): Modifier {
    val shader=remember { runCatching { RuntimeShader(lens) }.getOrNull() }
        ?: return graphicsLayer { renderEffect=blur.asComposeRenderEffect() }
    return graphicsLayer {
        if (size.minDimension > 0) {
            val r=minOf(radius.toPx(),size.minDimension/2)
            shader.setFloatUniform("bounds",size.width,size.height)
            shader.setFloatUniform("radius",r)
            shader.setFloatUniform("edge",r*if (moving) .64f else .61f)
            shader.setFloatUniform("focus",focal())
            shader.setFloatUniform("dock",if (moving) 1f else 0f)
            val refraction=RenderEffect.createRuntimeShaderEffect(shader,"scene")
            renderEffect=RenderEffect.createChainEffect(refraction,blur).asComposeRenderEffect()
        }
    }
}
