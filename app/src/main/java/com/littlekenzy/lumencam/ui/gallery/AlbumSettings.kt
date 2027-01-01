package com.littlekenzy.lumencam.ui.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littlekenzy.lumencam.BuildConfig
import com.littlekenzy.lumencam.designsystem.components.GlassIconButton
import com.littlekenzy.lumencam.designsystem.glass.liquidGlass
import com.littlekenzy.lumencam.designsystem.theme.LumenTheme
import com.littlekenzy.lumencam.ui.permissions.Permissions
import com.littlekenzy.lumencam.ui.settings.EraserModelRows
import com.littlekenzy.lumencam.ui.settings.SettingsViewModel

private enum class AlbumPage(val title: String) {
    Home("澄影相册"), Display("浏览、实况与玻璃材质"), Models("消除与扩图模型")
}

@Composable
internal fun AlbumSettingsButton(display: AlbumDisplay, save: (AlbumDisplay) -> Unit) {
    var page by rememberSaveable { mutableStateOf<AlbumPage?>(null) }
    val context = LocalContext.current
    GlassIconButton(Icons.Rounded.Settings, "相册设置", { page = AlbumPage.Home },
        tint = Color.White, size = 42.dp, overGpuGlass = false)
    val selected = page ?: return
    fun close() { page = if (selected == AlbumPage.Home) null else AlbumPage.Home }
    Dialog(onDismissRequest = ::close) {
        // A dialog has a separate window. Never draw the activity's shared photo
        // layer in its coordinate space. Ask the system compositor for blur.
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            val window = (LocalView.current.parent as? DialogWindowProvider)?.window
            val blur = with(androidx.compose.ui.platform.LocalDensity.current) { 26.dp.roundToPx() }
            DisposableEffect(window, display.glass, blur) {
                window?.setBackgroundBlurRadius(if (display.glass) blur else 0)
                onDispose { window?.setBackgroundBlurRadius(0) }
            }
        }
        LumenTheme(darkTheme = true) {
            val shape = RoundedCornerShape(32.dp)
            Column(
                Modifier.fillMaxWidth().clip(shape).background(Color(0xDE17181D))
                    .liquidGlass(shape, refractBackdrop = false).verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(selected.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        if (selected == AlbumPage.Home) {
                            Text("版本 ${BuildConfig.VERSION_NAME}", color = Color.White.copy(.7f), fontSize = 14.sp)
                        }
                    }
                    TextButton(onClick = ::close) {
                        Text(if (selected == AlbumPage.Home) "完成" else "返回", color = Color(0xFFFFCF45))
                    }
                }
                key(selected) {
                    when (selected) {
                        AlbumPage.Home -> {
                            AlbumOption("浏览、实况与玻璃材质") { page = AlbumPage.Display }
                            AlbumOption("消除与扩图模型") { page = AlbumPage.Models }
                            AlbumOption("系统照片访问权限") {
                                page = null
                                Permissions.openAppSettings(context)
                            }
                        }
                        AlbumPage.Display -> {
                            AlbumSwitch("显示 HDR", display.hdr) { save(display.copy(hdr = it)) }
                            Text("支持的屏幕可显示 Ultra HDR 照片（Android 14 起）和 HDR 视频。普通照片保持原样，关闭只影响浏览。", color = Color.White.copy(.8f), fontSize = 13.sp)
                            AlbumSwitch("翻页自动预览实况", display.autoPreview) { save(display.copy(autoPreview = it)) }
                            Text("开启减少动态效果时暂停自动预览，仍可长按播放。", color = Color.White.copy(.8f), fontSize = 13.sp)
                            AlbumSwitch("玻璃折射下方照片", display.glass) { save(display.copy(glass = it)) }
                        }
                        AlbumPage.Models -> {
                            val vm: SettingsViewModel = hiltViewModel()
                            val states by vm.modelStates.collectAsStateWithLifecycle()
                            Text("智能填充模型供消除和扩图共用。", color = Color.White)
                            EraserModelRows(vm, states)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumOption(label: String, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Color.White.copy(.14f))
        .clickable(onClick = onClick).padding(16.dp), contentAlignment = Alignment.Center) {
        Text(label, fontWeight = FontWeight.Medium, color = Color.White)
    }
}

@Composable
private fun AlbumSwitch(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color.White.copy(.12f))
        .toggleable(value = checked, role = Role.Switch, onValueChange = change)
        .padding(start = 14.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = Color.White)
        Switch(checked, onCheckedChange = null)
    }
}
