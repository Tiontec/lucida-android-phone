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
class ComposeOverlay internal constructor(private val owner: SimpleOwner, val view: ComposeView) {
    fun dispose() {
        owner.stop()
        (view.parent as? ViewGroup)?.removeView(view)
    }
}

object ComposeHost {
    /**
     * 建一个 [ComposeView]，挂好三个 owner，加进 [parent]，并把 [content] 设为它的内容。
     * 调用方（Java）负责把返回值的 [ComposeOverlay.view] 摆到合适的位置（layoutParams），
     * 并在放大页关闭时调用 [ComposeOverlay.dispose]。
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
        parent.addView(view as View)
        return ComposeOverlay(owner, view)
    }
}
