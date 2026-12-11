package com.lucida.camera

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * 3.9.0：相册放大页的导航栏用 Compose 写（[AlbumNavBar]），但宿主的 `DualCameraActivity` 是普通的 `android.app.Activity`，
 * 不是 `ComponentActivity`——`ComposeView` 运行需要的 Lifecycle / ViewModelStore / SavedStateRegistry 三个 owner，
 * `ComponentActivity` 本来会自动提供，这里要自己挂一份。这个类只管「让 Compose 能跑起来」，不碰相机、相册原有的任何逻辑。
 *
 * 用法：每次调用 [attach] 建一个新的（放大页每次打开都是新的覆盖层，跟着它的生命周期走），放大页关闭时调用 [ComposeOverlay.dispose]。
 */
// 3.9.0 修复：原来是 private class——ComposeOverlay 的 internal 构造器把它的类型暴露在签名里，
// Kotlin 不允许 internal API 暴露 file-private 类型（第一次 CI 报错），提升为 internal 即可。
internal class SimpleOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore = ViewModelStore()
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    fun start() {
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun stop() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
    }
}

/** [ComposeHost.attach] 返回的句柄：持有这个覆盖层自己的 owner，`dispose()` 结束生命周期并从父布局里移除自己 */
class ComposeOverlay internal constructor(private val owner: SimpleOwner, private var root: View, val view: ComposeView) {
    fun dispose() {
        owner.stop()
        // 窗口根上的 owner 是为了 Recomposer 沿父链找得到而挂的（见 attach），关闭放大页时摘掉，
        // 免得窗口上留着一个已经 DESTROYED 的 owner。
        root.setViewTreeLifecycleOwner(null)
        root.setViewTreeViewModelStoreOwner(null)
        root.setViewTreeSavedStateRegistryOwner(null)
        (view.parent as? ViewGroup)?.removeView(view)
    }
}

object ComposeHost {
    /**
     * 建一个 [ComposeView]，挂好三个 owner，加进 [parent]，并把 [content] 设为它的内容。
     * 调用方（Java）负责把返回值的 [ComposeOverlay.view] 摆到合适的位置（layoutParams），
     * 并在放大页关闭时调用 [ComposeOverlay.dispose]。
     *
     * **调用时序（3.9.1 修复闪退后成为硬性要求）：[parent] 必须已经挂进窗口树**（本工程里就是先
     * `addView(v)` 把放大页覆盖层挂上、再调本方法）。原因：ComposeView 一挂进窗口就会同步创建组合，
     * 并沿父链向上（从 content 容器的直接子 View 一路到 DecorView，`androidx.lifecycle` 的
     * `findViewTreeLifecycleOwner` 只向上找）取 LifecycleOwner 来创建 Recomposer——挂在 ComposeView
     * 自己身上它永远看不到，直接抛 `IllegalStateException("ViewTreeLifecycleOwner not found")` 闪退。
     * 所以除了挂在 ComposeView 上（给 `LocalLifecycleOwner` / savedstate 用，从自己就能拿到），还要把
     * owner 再挂到窗口根 View 上（此时 [parent.rootView] 才是真正的 DecorView；挂早了 parent 还没
     * 挂进窗口，rootView 是 parent 自己，一样找不到）。Compose 的 Recomposer 在 owner ON_DESTROY
     * （dispose）后会自动清掉自己占的坑，下次打开会重新创建，串行打开多张照片没问题。
     */
    @JvmStatic
    fun attach(context: Context, parent: ViewGroup, content: @Composable () -> Unit): ComposeOverlay {
        val owner = SimpleOwner()
        owner.start()
        val view = ComposeView(context)
        view.setViewTreeLifecycleOwner(owner)
        view.setViewTreeViewModelStoreOwner(owner)
        view.setViewTreeSavedStateRegistryOwner(owner)
        view.setContent(content)
        val root = parent.rootView
        root.setViewTreeLifecycleOwner(owner)
        root.setViewTreeViewModelStoreOwner(owner)
        root.setViewTreeSavedStateRegistryOwner(owner)
        parent.addView(view as View)
        return ComposeOverlay(owner, root, view)
    }
}
