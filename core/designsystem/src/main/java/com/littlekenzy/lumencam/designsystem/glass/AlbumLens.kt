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
 * The surrounding liquidGlass draws the full pill. The selected segment samples
 * the very same photo layer independently, before any labels or icons are drawn.
 * Moving the segment only changes its crop, never the size of the controls.
 */
@Composable
fun Modifier.albumDockLens(inset: Dp, active: () -> Boolean, position: () -> Float): Modifier {
    val source = LocalPhotoLayer.current ?: return this
    val slice = rememberGraphicsLayer()
    val tune = glassTune()
    val bend = tune.ratio(Dial.BEND).coerceIn(0f,2f)
    val edge = tune[Dial.EDGE].dp
    val light = tune.ratio(Dial.SHINE).coerceIn(0f,1.5f)
    val origin = remember { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { origin.value = it.positionInRoot() }
        .drawWithCache {
            val pad = inset.roundToPx().toFloat()
            val step = (size.width-2*pad).coerceAtLeast(3f)/3f
            val pixels = IntSize(step.roundToInt(),(size.height-2*pad).roundToInt().coerceAtLeast(1))
            val extent = Size(pixels.width.toFloat(),pixels.height.toFloat())
            val radius = CornerRadius(extent.minDimension/2)
            val outline = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero,extent),radius)) }
            val border = Brush.linearGradient(listOf(Color.White.copy(.72f),Color.White.copy(.12f),
                Color.White.copy(.44f)),Offset.Zero,Offset(extent.width,extent.height))
            val gleam = Brush.verticalGradient(listOf(Color.White.copy(.24f),Color.White.copy(.095f),
                Color.White.copy(.16f)),0f,extent.height)
            // Cache both effects. Neither dragging nor scrolling compiles a new shader.
            val resting = if (Build.VERSION.SDK_INT >= 33 && bend > 0f)
                dockEffect(extent,bend,edge.toPx()) else null
            val pressed = if (Build.VERSION.SDK_INT >= 33 && bend > 0f)
                dockEffect(extent,bend*1.55f,edge.toPx()) else null
            onDrawBehind {
                if (bend == 0f) return@onDrawBehind
                val delta = source.origin.value - origin.value
                val held = active()
                val effect = if (held) pressed else resting
                // No RuntimeShader on older devices. The enclosing pill already
                // clips to its outline, so a local scale is sufficient here.
                if (effect == null) {
                    scale(1f + .035f*bend, pivot=center) {
                        translate(delta.x,delta.y) { drawLayer(source.layer) }
                    }
                }
                val logical = position().coerceIn(0f,2f)
                val x = pad + step * if (layoutDirection == LayoutDirection.Rtl) 2f-logical else logical
                slice.renderEffect = effect
                slice.record(size=pixels) {
                    val magnification = if (effect == null) 1f + (if (held) .14f else .085f)*bend else 1f
                    scale(scale=magnification,pivot=center) {
                        translate(delta.x-x,delta.y-pad) { drawLayer(source.layer) }
                    }
                }
                translate(x,pad) {
                    clipPath(outline) {
                        drawLayer(slice)
                        val shine = (light * if (held) 1f else .65f).coerceAtMost(1f)
                        drawRect(gleam,size=extent,alpha=shine)
                        drawPath(outline,border,alpha=shine,style=Stroke(1.8.dp.toPx()))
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
