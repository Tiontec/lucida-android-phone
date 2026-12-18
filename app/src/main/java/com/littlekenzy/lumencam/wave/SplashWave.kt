package com.littlekenzy.lumencam.wave

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas as NativeCanvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import com.littlekenzy.lumencam.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** Draw in the same window as the controls. Never put a second Surface above Compose. */
@Composable
fun SplashWaveOverlay(onFinish: () -> Unit, enabled: Boolean = true, waveMode: String = "live") {
    val finish by rememberUpdatedState(onFinish)
    val host = LocalView.current
    val context = LocalContext.current
    val active = enabled && waveMode != "none" &&
        (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())
    val start = remember { SystemClock.uptimeMillis() }
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active) {
        if (active) {
            // Also end if the frame clock is paused (permission prompt / app background).
            withTimeoutOrNull((WaveTiming.DEADLINE - (SystemClock.uptimeMillis() - start)).coerceAtLeast(1)) {
                while (phase.floatValue < 1f) {
                    withFrameNanos { phase.floatValue = WaveTiming.progress(SystemClock.uptimeMillis() - start) }
                }
            }
        }
        phase.floatValue = 1f
        finish()
        host.postInvalidateOnAnimation()
    }
    if (!active) return

    var sample by remember { mutableStateOf<Preview?>(null) }
    LaunchedEffect(waveMode) {
        sample = null
        if (waveMode != "refract") return@LaunchedEffect
        delay((225L - (SystemClock.uptimeMillis() - start)).coerceAtLeast(0))
        val remaining = WaveTiming.LAST_SAMPLE - (SystemClock.uptimeMillis() - start)
        if (remaining > 0) sample = withTimeoutOrNull(remaining) { capturePreview(host) }
    }
    val painter = remember(context) { Crest(ContextCompat.getDrawable(context, R.drawable.launch_brand)) }
    Canvas(Modifier.fillMaxSize()) {
        val t = phase.floatValue
        if (t < 1f) painter.draw(drawContext.canvas.nativeCanvas, size.width, size.height, density, t, sample)
    }
}

private class Preview(val bitmap: Bitmap, val x: Int, val y: Int, val width: Int, val height: Int)

private suspend fun capturePreview(host: View): Preview? {
    val surface = host.rootView.findViewWithTag<View>("lucida.camera.preview") as? SurfaceView ?: return null
    val w = surface.width
    val h = surface.height
    if (w <= 0 || h <= 0 || !surface.holder.surface.isValid) return null
    val scale = minOf(1f, 720f / maxOf(w, h))
    val frame = Bitmap.createBitmap((w * scale).roundToInt().coerceAtLeast(1),
        (h * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val pos = IntArray(2)
    val origin = IntArray(2)
    surface.getLocationInWindow(pos)
    host.getLocationInWindow(origin)
    return suspendCancellableCoroutine { pending ->
        try {
            PixelCopy.request(surface, frame, { result ->
                if (result == PixelCopy.SUCCESS && pending.isActive && surface.isAttachedToWindow &&
                    surface.width == w && surface.height == h && frame.hasContent()) {
                    pending.resume(Preview(frame, pos[0] - origin[0], pos[1] - origin[1], w, h))
                } else {
                    frame.recycle()
                    if (pending.isActive) pending.resume(null)
                }
            }, Handler(Looper.getMainLooper()))
        } catch (_: IllegalArgumentException) {
            frame.recycle()
            pending.resume(null)
        }
    }
}

private fun Bitmap.hasContent(): Boolean {
    for (y in 1..4) for (x in 1..4) {
        val c = getPixel(width * x / 5, height * y / 5)
        if (((c shr 16) and 255) + ((c shr 8) and 255) + (c and 255) > 60) return true
    }
    return false
}

/** Only the narrow, curved crest samples the camera. The revealed controls always stay live. */
private class Crest(private val brand: Drawable?) {
    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val mesh = FloatArray(2 * 17 * 41)
    private val edge = FloatArray(33)

    fun draw(c: NativeCanvas, w: Float, h: Float, dp: Float, t: Float, scene: Preview?) {
        if (w <= 0 || h <= 0) return
        val band = minOf(68f * dp, .16f * h)
        val y = h + band * .45f - (h + band * 1.95f) * t
        val amplitude = band * .36f * sin(PI * t).toFloat()
        for (i in 0..32) {
            val x = i / 32f
            edge[i] = y + amplitude * (sin(PI * (2.0 * x - 1.45 * t)) * .55 - sin(PI * x)).toFloat()
        }
        path.rewind()
        path.moveTo(0f, edge[0])
        for (i in 1..32) path.lineTo(w * i / 32f, edge[i])
        val opacity = WaveTiming.sampleAlpha(t)
        if (scene != null && opacity > 0f) {
            path.lineTo(w, edge[32] + band)
            for (i in 31 downTo 0) path.lineTo(w * i / 32f, edge[i] + band)
            path.close()
            c.save()
            c.clipPath(path)
            var k = 0
            for (row in 0..40) for (col in 0..16) {
                val px = scene.x + col * scene.width / 16f
                val py = scene.y + row * scene.height / 40f
                val distance = ((py - edge[(32 * px / w).roundToInt().coerceIn(0, 32)]) / band).coerceIn(0f, 1f)
                val bend = sin(PI * distance).toFloat() * band
                mesh[k++] = px + bend * .055f * (col - 8) / 8f
                mesh[k++] = py + bend * .25f
            }
            paint.style = Paint.Style.FILL
            paint.alpha = (210 * opacity).roundToInt()
            c.drawBitmapMesh(scene.bitmap, 16, 40, mesh, 0, null, 0, paint)
            c.restore()
        }
        path.rewind()
        path.moveTo(0f, 0f)
        for (i in 0..32) path.lineTo(w * i / 32f, edge[i])
        path.lineTo(w, 0f)
        path.close()
        c.save()
        c.clipPath(path)
        c.drawColor(0xff0b0e1c.toInt())
        val bw = minOf(w, dp * 300f, h * 480f / 580f)
        val bh = bw * 580f / 480f
        val top = ((h - bh) / 2 - t * band * .45f).roundToInt()
        brand?.setBounds(((w - bw) / 2).roundToInt(), top, ((w + bw) / 2).roundToInt(), top + bh.roundToInt())
        brand?.draw(c)
        c.restore()
        path.rewind()
        path.moveTo(0f, edge[0])
        for (i in 1..32) path.lineTo(w * i / 32f, edge[i])
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = band * .38f
        paint.color = 0x223c9cff
        c.drawPath(path, paint)
        paint.strokeWidth = band * .11f
        paint.color = 0x446fbcff
        c.drawPath(path, paint)
        paint.strokeWidth = dp * 1.35f
        paint.color = 0xe6ecfaff.toInt()
        c.drawPath(path, paint)
    }
}
