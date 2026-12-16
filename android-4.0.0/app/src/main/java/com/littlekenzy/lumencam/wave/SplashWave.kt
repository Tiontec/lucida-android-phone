package com.littlekenzy.lumencam.wave

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.littlekenzy.lumencam.R

import android.view.PixelCopy
import android.view.SurfaceView
import androidx.compose.runtime.rememberUpdatedState
import androidx.core.view.doOnLayout

@Composable
fun SplashWaveOverlay(
    onFinish: () -> Unit,
    enabled: Boolean = true,
    waveMode: String = "live",

) {
    val context = LocalContext.current
    // 设置里的波浪模式："live"（快速冷启动，默认）/ "refract"（截图折射）/ "none"（无波浪直接进）
    val mode = waveMode.ifBlank { "live" }
    if (!enabled || mode == "none") {
        LaunchedEffect(Unit) { onFinish() }
        return
    }
    if (!WaveTransitionView.supported(context)) {
        LaunchedEffect(Unit) { onFinish() }
        return
    }
    val currentMode = rememberUpdatedState(mode)
    val finish = rememberUpdatedState(onFinish)
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            val root = FrameLayout(ctx)
            val splash = FrameLayout(ctx).apply { setBackgroundColor(0xFF0B0E1C.toInt()) }
            val logo = ImageView(ctx).apply {
                setImageResource(R.drawable.launch_brand)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            splash.addView(
                logo,
                FrameLayout.LayoutParams((300 * ctx.resources.displayMetrics.density).toInt(), (360 * ctx.resources.displayMetrics.density).toInt(), Gravity.CENTER),
            )
            root.addView(splash, FrameLayout.LayoutParams(-1, -1))

            root.doOnLayout {
                val w = root.width
                val h = root.height
                val density = ctx.resources.displayMetrics.density
                var complete = false
                var started = false
                val done = Runnable {
                    if (!complete && root.isAttachedToWindow) {
                        complete = true
                        finish.value()
                    }
                }
                fun start(scene: Bitmap?) {
                    if (started || complete || !root.isAttachedToWindow) {
                        scene?.recycle()
                        return
                    }
                    started = true
                    val cover = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    splash.draw(Canvas(cover))
                    val wave = WaveTransitionView(ctx, cover, scene, w / density, true, done, Runnable {
                        splash.postOnAnimation { splash.visibility = View.INVISIBLE }
                    })
                    root.addView(wave, FrameLayout.LayoutParams(-1, -1))
                    root.postDelayed(done, (WaveMath.forwardDuration() * 1000).toLong() + 1100L)
                }
                fun capture(attempt: Int) {
                    if (started || complete || !root.isAttachedToWindow) return
                    if (currentMode.value != "refract") return start(null)
                    val preview = root.rootView.findViewWithTag<SurfaceView>("lucida.camera.preview")
                    fun retry() {
                        if (attempt < 7) root.postDelayed({ capture(attempt + 1) }, 65L)
                        else start(null)
                    }
                    if (preview == null || !preview.holder.surface.isValid) return retry()
                    val frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    try {
                        PixelCopy.request(preview, frame, { result ->
                            if (result == PixelCopy.SUCCESS) start(frame)
                            else { frame.recycle(); retry() }
                        }, android.os.Handler(android.os.Looper.getMainLooper()))
                    } catch (_: IllegalArgumentException) {
                        frame.recycle()
                        retry()
                    }
                }
                root.postDelayed({ capture(0) }, 330L)
                root.postDelayed({ if (!started) start(null) }, 1050L)
            }
            root
        },
    )
}
