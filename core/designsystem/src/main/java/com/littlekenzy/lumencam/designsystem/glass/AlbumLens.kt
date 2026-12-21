package com.littlekenzy.lumencam.designsystem.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.*
import com.littlekenzy.lumencam.domain.model.Dial
import kotlin.math.roundToInt

/**
 * During a hold or drag, record the photo, icons and text together before
 * adding the moving glass. Keep the optical slice local to one
 * segment. The drag offset is read at draw time, never from a translated view's
 * last layout pass. No bitmap readback, recursive sampling or duplicate hit areas.
 */
@Composable
fun Modifier.albumDockLens(inset: Dp, active: () -> Boolean, position: () -> Float): Modifier {
    val strip = rememberGraphicsLayer()
    val slice = rememberGraphicsLayer()
    val tune = glassTune()
    val bend = tune.ratio(Dial.BEND).coerceIn(0f,2f)
    val edge = tune[Dial.EDGE].dp
    val light = tune.ratio(Dial.SHINE).coerceIn(0f,1.5f)
    val source = LocalPhotoLayer.current
    val origin = remember { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { if (source != null) origin.value = it.positionInRoot() }
        .drawWithCache {
            val pad = inset.toPx()
            val step = (size.width-2*pad).coerceAtLeast(3f)/3f
            val pixels = IntSize(step.roundToInt(),(size.height-2*pad).roundToInt().coerceAtLeast(1))
            val extent = Size(pixels.width.toFloat(),pixels.height.toFloat())
            val radius = CornerRadius(extent.minDimension/2)
            val outline = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero,extent),radius)) }
            val border = Brush.linearGradient(listOf(Color.White.copy(.72f),Color.White.copy(.12f),
                Color.White.copy(.44f)),Offset.Zero,Offset(extent.width,extent.height))
            val gleam = Brush.verticalGradient(listOf(Color.White.copy(.24f),Color.White.copy(.095f),
                Color.White.copy(.16f)),0f,extent.height)
            val effect = if (Build.VERSION.SDK_INT >= 33) {
                dockEffect(extent,bend,edge.toPx())
            } else null
            slice.renderEffect = effect
            onDrawWithContent {
                // Idle, tapping and snapping all draw the real controls. Never
                // resample glyphs, including on the pre-33 magnifier path.
                if (!active() || bend == 0f) {
                    drawContent()
                    return@onDrawWithContent
                }
                strip.record {
                    drawRect(Color.Black)
                    if (source != null) {
                        val delta = source.origin.value-origin.value
                        translate(delta.x,delta.y) { drawLayer(source.layer) }
                    }
                    this@onDrawWithContent.drawContent()
                }
                drawLayer(strip)
                val logical = position().coerceIn(0f,2f)
                val x = pad + step * if (layoutDirection == LayoutDirection.Rtl) 2f-logical else logical
                slice.record(size=pixels) {
                    val magnification = if (effect == null) 1f + .085f*bend else 1f
                    scale(scale=magnification,pivot=center) {
                        translate(-x,-pad) { drawLayer(strip) }
                    }
                }
                translate(x,pad) {
                    clipPath(outline) {
                        drawLayer(slice)
                        drawRect(gleam,size=extent)
                        drawPath(outline,border,alpha=(light*.9f).coerceAtMost(1f),style=Stroke(1.8.dp.toPx()))
                    }
                }
            }
        }
}

@RequiresApi(33)
private fun dockEffect(extent: Size, bend: Float, edge: Float): androidx.compose.ui.graphics.RenderEffect? =
    runCatching {
        val shader = RuntimeShader(DOCK_LENS)
        shader.setFloatUniform("halfSize",extent.width*.5f,extent.height*.5f)
        shader.setFloatUniform("bend",bend)
        shader.setFloatUniform("bevel",edge.coerceAtMost(extent.minDimension*.34f))
        RenderEffect.createRuntimeShaderEffect(shader,"strip").asComposeRenderEffect()
    }.getOrNull()

// Normal of a capsule, with a gentle central magnifier and a stronger lip.
// Only one sample per pixel: no second blur or RGB split on small type.
private const val DOCK_LENS = """
uniform shader strip;
uniform float2 halfSize;
uniform float bevel;
uniform float bend;
half4 main(float2 p) {
    float2 v = p - halfSize;
    float r = min(halfSize.x,halfSize.y);
    float2 axis = max(halfSize - r, float2(0.0));
    float2 radial = v - clamp(v,-axis,axis);
    float len = length(radial);
    float rim = 1.0 - smoothstep(0.0,max(1.0,bevel),max(0.0,r-len));
    float2 q = halfSize + v/(1.0 + 0.085*bend);
    q -= (radial/max(0.01,len))*(bevel*0.48*bend*rim*rim);
    return strip.eval(clamp(q,float2(0.5),halfSize*2.0-0.5));
}
"""
