package com.littlekenzy.lumencam.designsystem.glass

import com.littlekenzy.lumencam.domain.model.Dial
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import com.littlekenzy.lumencam.designsystem.theme.LocalGlassOpacity
import com.littlekenzy.lumencam.designsystem.theme.LocalGlassReflectivity
import com.littlekenzy.lumencam.designsystem.theme.LocalGlassStyle

internal class PhotoLayer(val layer: GraphicsLayer) {
    val origin = mutableStateOf(Offset.Zero)
}

internal val LocalPhotoLayer = compositionLocalOf<PhotoLayer?> { null }

/**
 * Record only the image grid / page into a shareable display list. No window
 * screenshots, readbacks or recursive capture of the chrome. A separate video
 * SurfaceView cannot be sampled this way, so it uses the standard Lumen sheen.
 */
@Composable
fun PhotoGlassHost(
    enabled: Boolean,
    background: Color,
    photos: @Composable (Modifier) -> Unit,
    recordForDock: Boolean = false,
    controls: @Composable () -> Unit,
) {
    val source = if (enabled && (recordForDock || Build.VERSION.SDK_INT >= 33)) {
        val layer = rememberGraphicsLayer()
        remember(layer) { PhotoLayer(layer) }
    } else null
    val recording = if (source == null) Modifier else Modifier
        .onGloballyPositioned { source.origin.value = it.positionInRoot() }
        .drawWithContent {
            source.layer.record {
                drawRect(background)
                this@drawWithContent.drawContent()
            }
            drawLayer(source.layer)
        }
    photos(recording)
    CompositionLocalProvider(LocalPhotoLayer provides source, content = controls)
}

/** Reuse the underlying display list, filtering just this lens-sized slice. */
@RequiresApi(33)
@Composable
internal fun Modifier.refractPhoto(source: PhotoLayer, shape: Shape): Modifier {
    val slice = rememberGraphicsLayer()
    val origin = remember { mutableStateOf(Offset.Zero) }
    val shader = remember { runCatching { RuntimeShader(PHOTO_LENS) }.getOrNull() }
    val style = LocalGlassStyle.current
    val t = LocalScheme.current.forZone(LocalZone.current)
    val clarity = t?.ratio(Dial.CLEAR) ?: LocalGlassOpacity.current
    val strength = LocalGlassReflectivity.current
    if (shader == null) return drawBehind {
        drawRect(style.fill.copy(alpha = (style.fill.alpha * (1.62f - clarity)).coerceIn(0f, 1f)))
    }
    return onGloballyPositioned { origin.value = it.positionInRoot() }
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val radius = (outline as? Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f
            shader.setFloatUniform("box", size.width, size.height, radius, density)
            shader.setFloatUniform("optics", clarity, if(t==null) strength else 0.45f)
            shader.setFloatUniform("lens", t?.ratio(Dial.BEND) ?: 1f, (t?.get(Dial.SPLIT) ?: 25)/25f, t?.ratio(Dial.BLUR) ?: 0f, (t?.get(Dial.EDGE) ?: 12).toFloat())
            shader.setFloatUniform("grade", t?.ratio(Dial.SAT) ?: 1f, t?.ratio(Dial.LIGHT) ?: 1f, t?.ratio(Dial.CONTRAST) ?: 1f, t?.ratio(Dial.SHINE) ?: 1f)
            shader.setFloatUniform("tint", style.tint.red, style.tint.green, style.tint.blue, style.tintAmount)
            slice.renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "photo").asComposeRenderEffect()
            onDrawBehind {
                val delta = source.origin.value - origin.value
                slice.record {
                    translate(delta.x, delta.y) { drawLayer(source.layer) }
                }
                drawLayer(slice)
            }
        }
}

// Same 120-unit bevel, 39-unit bend and RGB split as composite.frag. The
// sampled layer excludes text and icons, which remain at display resolution.
private const val PHOTO_LENS = """
uniform shader photo;
uniform float4 box;
uniform float2 optics;
uniform float4 lens;
uniform float4 grade;
uniform float4 tint;

float distanceToLens(float2 p) {
    float2 q = abs(p) - box.xy * 0.5 + box.z;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - box.z;
}

half4 main(float2 p) {
    float2 c = box.xy * 0.5;
    float2 local = p - c;
    float unitPx = clamp(box.y, box.w * 28.0, box.w * 72.0) / 120.0;
    float scale = mix(0.62, 1.48, clamp((optics.y - 0.15) / 0.70, 0.0, 1.0));
    float d = distanceToLens(local);
    float e = 1.25 * unitPx;
    float2 grad = float2(distanceToLens(local + float2(e, 0.0)),
                         distanceToLens(local + float2(0.0, e))) - d;
    float2 dir = grad / max(length(grad), 0.0001);
    float bevel = mix(46.0, 62.0, scale * 0.62) * unitPx;
    float t = pow(clamp(-d / bevel, 0.00001, 1.0), 1.0 / 1.4);
    float h = sqrt(max(1.0 - (1.0-t)*(1.0-t), 0.0));
    float edge = 1.0 - smoothstep(0.0, bevel * 0.35, -d);
    if (lens.w != 12.0) edge = 1.0 - smoothstep(0.0,max(0.001,lens.w * box.w),-d);
    float2 q = c + local / (1.0 + 0.065 * lens.x * scale * h);
    float2 bend = -dir * (39.0 * lens.x * scale * unitPx * pow(max(edge, 0.00001), 1.6));
    float2 split = bend * 0.042 * lens.y * scale;
    float2 pos = clamp(q + bend, float2(0.5), box.xy - 0.5);
    float3 rgb = float3(photo.eval(clamp(pos + split, float2(0.5), box.xy - 0.5)).r,
                        photo.eval(pos).g,
                        photo.eval(clamp(pos - split, float2(0.5), box.xy - 0.5)).b);
    float3 soft = float3(0.0);
    for (int i = 0; i < 4; i++) {
        float2 off = float2(i < 2 ? -1.0 : 1.0, (i == 0 || i == 2) ? -1.0 : 1.0);
        soft += float3(photo.eval(clamp(pos + off * box.w * 2.0, float2(0.5), box.xy - 0.5)).rgb);
    }
    float clarity = optics.x - 0.62;
    rgb = mix(rgb, soft * 0.25, mix(mix(0.09, 0.28, pow(max(edge, 0.00001), 1.3)) - clarity * 0.18,1.0,lens.z));
    float luma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
    rgb = max(mix(float3(luma), rgb, 1.26 * grade.x), 0.0);
    float amt = tint.a * mix(0.92, 0.62, (optics.y - 0.15) / 0.70) * (1.0 - clarity);
    rgb = ((mix(rgb, tint.rgb, amt)-0.5)*grade.z+0.5)*grade.y;
    float key = abs(dir.x + dir.y);
    float lip = max(-d, 0.0) / (1.22 * box.w * sqrt(max(1.0, key)));
    float shine = grade.w * (0.36 + 0.24 * scale) * pow(min(1.0, key), 1.5) * (1.0 - pow(clamp(lip, 0.00001, 1.0), 1.5));
    return half4(half3(clamp(mix(rgb, float3(1.0), shine), 0.0, 1.0)), 1.0);
}
"""
