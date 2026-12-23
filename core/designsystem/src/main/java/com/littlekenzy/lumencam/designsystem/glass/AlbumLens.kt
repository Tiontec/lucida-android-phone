package com.littlekenzy.lumencam.designsystem.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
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
 * The pill always refracts the live photo layer. Only a hold or horizontal drag
 * puts a second lens over the finished pill, including its labels and icons.
 * Render that lens last so it never feeds its own output back into the source.
 */
@Composable
fun Modifier.albumDockGlass(shape: Shape, inset: Dp, active: () -> Boolean, position: () -> Float): Modifier {
    val source = LocalPhotoLayer.current
    val strip = rememberGraphicsLayer()
    val slice = rememberGraphicsLayer()
    val tune = glassTune()
    val bend = tune.ratio(Dial.BEND).coerceIn(0f,2f)
    val edge = tune[Dial.EDGE].dp
    val light = tune.ratio(Dial.SHINE).coerceIn(0f,1.5f)
    // On older devices use a clipped magnification of the original page for the
    // base. The moving lens below samples this same result, just as on API 33+.
    val legacyBase = if (Build.VERSION.SDK_INT < 33 && source != null && bend > 0f) {
        val origin = remember { mutableStateOf(Offset.Zero) }
        Modifier.onGloballyPositioned { origin.value = it.positionInRoot() }.drawBehind {
            val delta = source.origin.value - origin.value
            scale(1f + .035f*bend, pivot=center) {
                translate(delta.x,delta.y) { drawLayer(source.layer) }
            }
        }
    } else Modifier
    return drawWithCache {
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
        val effect = if (Build.VERSION.SDK_INT >= 33 && bend > 0f)
            dockEffect(extent,bend,edge.toPx()) else null
        slice.renderEffect = effect
        onDrawWithContent {
            // A moving highlight alone (tap or snap) never activates the lens.
            if (!active() || bend == 0f) {
                drawContent()
                return@onDrawWithContent
            }
            strip.record { this@onDrawWithContent.drawContent() }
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
                    // Cover any original glyphs even with an empty library.
                    if (source == null) drawRect(Color.Black,size=extent)
                    drawLayer(slice)
                    val shine = light.coerceAtMost(1f)
                    drawRect(gleam,size=extent,alpha=shine)
                    drawPath(outline,border,alpha=shine,style=Stroke(1.8.dp.toPx()))
                }
            }
        }
    }.liquidGlass(shape).then(legacyBase)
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
