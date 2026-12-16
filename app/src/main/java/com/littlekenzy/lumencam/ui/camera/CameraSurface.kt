package com.littlekenzy.lumencam.ui.camera

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.littlekenzy.lumencam.rendering.pipeline.CameraRenderer

/**
 * Compose-interop host for the GPU viewfinder. A SurfaceView (not TextureView) is used:
 * it composites in the hardware overlay path, so the GL output never goes through an
 * extra GPU copy inside the View hierarchy – important for 60 fps on mid-range devices.
 */
@Composable
fun CameraSurface(renderer: CameraRenderer, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            SurfaceView(ctx).apply {
                tag = "lucida.camera.preview"
                // 预览 Surface 回归默认层级（不 setZOrderOnTop）：
                // 之前为"框外半透明"开了 onTop+TRANSLUCENT，实机上预览 GL 层与 UI 层
                // 竞争窗口层级，导致整个拍摄界面只剩顶部文字、功能全部不可点（用户实测）。
                // 框外视觉改为不透明深色（原版行为），由 composite shader 内的 ambientBlur 呈现。
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) = Unit

                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                        renderer.attachWindow(holder.surface, width, height)
                    }

                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        renderer.detachWindow()
                    }
                })
            }
        },
    )
}
