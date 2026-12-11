package com.lucida.camera

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * `DualAlbum.java`（Java）需要用到 [AlbumNavBar]（`@Composable` 函数），但 Java 没法直接调用 Composable 函数——
 * Kotlin 编译器会给每个 `@Composable` 函数悄悄塞一个 `Composer` 参数，这个参数只有 Kotlin 编译器自己知道怎么填，
 * Java 这边拼不出合法的调用。所以这里加一层普通的（非 Composable）静态方法，Java 只调 [attach]，
 * `ComposeHost.attach(...) { AlbumNavBar(...) }` 这个 trailing lambda 仍然是在 Kotlin 源码里写的，编译器才能正确处理。
 *
 * 系统手势条的高度是异步到达的（`View.OnApplyWindowInsetsListener` 回调晚于第一次布局），所以底部内边距用
 * `MutableState` 存：Java 随时调用 [AlbumNavHandle.setBottomInsetPx]，Compose 这边会自动跟着重新布局。
 */
class AlbumNavHandle internal constructor(private val overlay: ComposeOverlay, private val insetDp: MutableState<Dp>) {
    /** 导航栏的根 View（ComposeView）。Java 侧设置摆放位置时用它（overlay 本身是 private，Java 拿不到）。 */
    val overlayView: View get() = overlay.view

    /** [px] 是 `WindowInsets.getSystemWindowInsetBottom()` 的像素值；[density] 是 `DisplayMetrics.density` */
    fun setBottomInsetPx(px: Int, density: Float) {
        insetDp.value = (px / density).dp
    }

    fun dispose() {
        overlay.dispose()
    }
}

object AlbumNavHost {
    @JvmStatic
    fun attach(context: Context, parent: ViewGroup, deleteEnabled: Boolean, onAction: AlbumActionListener): AlbumNavHandle {
        val insetDp = mutableStateOf(0.dp)
        val overlay = ComposeHost.attach(context, parent) {
            val inset by insetDp
            AlbumNavBar(deleteEnabled = deleteEnabled, onAction = onAction, bottomInset = inset)
        }
        return AlbumNavHandle(overlay, insetDp)
    }
}
