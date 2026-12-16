package com.littlekenzy.lumencam.ui.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littlekenzy.lumencam.designsystem.components.GlassChip
import com.littlekenzy.lumencam.designsystem.components.GlassIconButton
import com.littlekenzy.lumencam.designsystem.glass.liquidGlass
import com.littlekenzy.lumencam.designsystem.theme.ChengyingUi
import com.littlekenzy.lumencam.domain.model.AspectRatioMode
import com.littlekenzy.lumencam.domain.model.CleanShotDuration
import com.littlekenzy.lumencam.domain.model.DeviceTier
import com.littlekenzy.lumencam.domain.model.FlashMode
import com.littlekenzy.lumencam.domain.model.ProcessingQuality
import com.littlekenzy.lumencam.domain.model.StabilizationMode
import com.littlekenzy.lumencam.domain.model.SuperResZoomMode
import com.littlekenzy.lumencam.domain.model.ThemeMode
import com.littlekenzy.lumencam.domain.model.TimerMode
import com.littlekenzy.lumencam.domain.model.VideoResolution
import com.littlekenzy.lumencam.feature.eraser.data.ModelDownloadState
import com.littlekenzy.lumencam.util.ShutterSoundEngine
import kotlin.math.roundToInt

/**
 * 澄影风格设置主页（对照 iOS 3.10.0 截图 图2–图7）：
 * 黑底滚动列表、圆形玻璃返回键、居中白色标题、黄色分组标题 + 细金线、
 * 深色玻璃卡片（24pt 圆角）、白主标题/灰副标题、黄色开关。
 * 液态相机的全部原有设置项按截图分组归位，功能不缺失。
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    checkingUpdate: Boolean = false,
    onCheckUpdate: () -> Unit = {},
    onOpenLutStudio: () -> Unit = {},
    vm: SettingsViewModel = hiltViewModel(),
) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val modelStates by vm.modelStates.collectAsStateWithLifecycle()
    val ltvPresets by vm.ltvPresets.collectAsStateWithLifecycle()
    val ltvCacheBytes by vm.ltvCacheBytes.collectAsStateWithLifecycle()
    val lutCacheBytes by vm.lutCacheBytes.collectAsStateWithLifecycle()
    val hasGitHubToken by vm.hasGitHubToken.collectAsStateWithLifecycle()
    var showCloudConsent by remember { mutableStateOf(false) }
    var showGitHubTokenDialog by remember { mutableStateOf(false) }
    var showLogPage by remember { mutableStateOf(false) }
    var showUpdatePage by remember { mutableStateOf(false) }
    var showAboutPage by remember { mutableStateOf(false) }
    var showDevicePage by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val previewSound = remember { ShutterSoundEngine(context) }
    DisposableEffect(Unit) { onDispose { previewSound.release() } }
    LaunchedEffect(Unit) { vm.loadProfile() }
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        vm.update { it.copy(geotag = r.values.any { granted -> granted }) }
    }
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val onSurface = MaterialTheme.colorScheme.onSurface

    // —— 子页面（图5 故障日志 / 图6 版本更新 / 图7 关于 / 设备与检测）——
    if (showLogPage) {
        FaultLogPage(onBack = { showLogPage = false })
        return
    }
    if (showUpdatePage) {
        val updateVm: com.littlekenzy.lumencam.update.UpdateViewModel = hiltViewModel()
        val manualStatus by updateVm.manualStatus.collectAsStateWithLifecycle()
        val checkingUpdate = manualStatus is com.littlekenzy.lumencam.update.ManualCheckResult.Checking
        UpdatePage(
            checkingUpdate = checkingUpdate,
            onCheckUpdate = { updateVm.checkManually() },
            hasGitHubToken = hasGitHubToken,
            onManageToken = { showGitHubTokenDialog = true },
            onBack = { showUpdatePage = false },
        )
        return
    }
    if (showAboutPage) {
        AboutPage(onBack = { showAboutPage = false })
        return
    }
    if (showDevicePage) {
        DeviceCheckPage(
            profile = profile,
            tierScore = vm.tierScore,
            currentOverride = s.tierOverride,
            onTierOverride = { t -> vm.update { it.copy(tierOverride = t) } },
            onBack = { showDevicePage = false },
        )
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(top = insets.calculateTopPadding() + 4.dp, bottom = insets.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        // 顶部：圆形玻璃返回键 + 居中白色标题
        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack, overGpuGlass = false, tint = onSurface)
                Spacer(Modifier.weight(1f))
                Text("设置", style = MaterialTheme.typography.titleMedium, color = onSurface)
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(40.dp))
            }
        }

        Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // ============ 波浪动画（需求4：用户要求可配置）============
            SettingsGroupHeader("波浪动画")
            SettingsGroupCard {
                SettingsToggleRow(
                    title = "开屏波浪动画",
                    subtitle = "打开澄影相机时先显示图标与文字，再用波浪过渡到拍摄界面；关闭时快速打开",
                    checked = s.splashWave,
                    onChange = { v -> vm.update { it.copy(splashWave = v) } },
                )
                SettingsRow(
                    title = "波浪模式",
                    subtitle = "快速冷启动：波浪推走开屏，下面是实时拍摄画面（默认）；截图折射：用启动时的取景画面模拟水波折射",
                )
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SegChip("快速冷启动", s.waveMode == "live") { vm.update { it.copy(waveMode = "live") } }
                    SegChip("截图折射", s.waveMode == "refract") { vm.update { it.copy(waveMode = "refract") } }
                    SegChip("关闭", s.waveMode == "none") { vm.update { it.copy(waveMode = "none") } }
                }
            }

            // ============ 界面与外观 ============
            SettingsGroupHeader("界面与外观")
            SettingsGroupCard {
                SettingsRow(
                    title = "界面风格",
                    subtitle = "主题：跟随系统 / 浅色 / 深色",
                    leading = Icons.Rounded.Contrast,
                )
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SegChip("跟随系统", s.themeMode == ThemeMode.SYSTEM, onClick = { vm.update { it.copy(themeMode = ThemeMode.SYSTEM) }; Unit })
                    SegChip("浅色", s.themeMode == ThemeMode.LIGHT, onClick = { vm.update { it.copy(themeMode = ThemeMode.LIGHT) }; Unit })
                    SegChip("深色", s.themeMode == ThemeMode.DARK, onClick = { vm.update { it.copy(themeMode = ThemeMode.DARK) }; Unit })
                }
                SettingsRow(
                    title = "液态玻璃透明度",
                    subtitle = "玻璃面板的通透程度：越透明越能透出背后的画面",
                    leading = Icons.Rounded.Extension,
                )
                Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SegChip("低", s.glassOpacity < 0.5f, onClick = { vm.update { it.copy(glassOpacity = 0.35f) }; Unit })
                    SegChip("中", s.glassOpacity >= 0.5f && s.glassOpacity < 0.85f, onClick = { vm.update { it.copy(glassOpacity = 0.62f) }; Unit })
                    SegChip("高", s.glassOpacity >= 0.85f, onClick = { vm.update { it.copy(glassOpacity = 1.0f) }; Unit })
                }
                androidx.compose.material3.Slider(
                    value = s.glassOpacity,
                    onValueChange = { v -> vm.update { it.copy(glassOpacity = v.coerceIn(0f, 1f)) } },
                    valueRange = 0f..1f,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
                SettingsRow(
                    title = "玻璃质感（折射强度）",
                    subtitle = "调节边缘弯折和反光。原版参数为透明度 62%、折射强度 45%。",
                    leading = Icons.Rounded.Extension,
                )
                androidx.compose.material3.Slider(
                    value = s.glassReflectivity,
                    onValueChange = { v -> vm.update { it.copy(glassReflectivity = v.coerceIn(0.15f, 0.85f)) } },
                    valueRange = 0.15f..0.85f,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
                GlassChip(
                    text = "恢复原版玻璃",
                    selected = false,
                    onClick = { vm.update { it.copy(glassOpacity = 0.62f, glassReflectivity = 0.45f) } },
                    overGpuGlass = false,
                )
            }
            SettingsGroupCard {
                SettingsToggleRow(
                    title = "按键拍照",
                    subtitle = "用音量键代替快门拍照",
                    checked = s.volumeKeyShutter,
                    onChange = { v -> vm.update { it.copy(volumeKeyShutter = v) } },
                )
                SettingsToggleRow(
                    title = "提示音与震动",
                    subtitle = "快门声、倒计时与操作反馈",
                    checked = s.haptics,
                    onChange = { v -> vm.update { it.copy(haptics = v) } },
                )
            }
            SettingsGroupCard {
                SettingsRow(
                    title = "快门声音样式",
                    subtitle = when (s.shutterSoundStyle) {
                        com.littlekenzy.lumencam.domain.model.ShutterSoundStyle.CLASSIC -> "经典"
                        com.littlekenzy.lumencam.domain.model.ShutterSoundStyle.SOFT -> "柔和"
                        com.littlekenzy.lumencam.domain.model.ShutterSoundStyle.CRISP -> "清脆"
                        com.littlekenzy.lumencam.domain.model.ShutterSoundStyle.SYSTEM -> "系统"
                    },
                    leading = Icons.Rounded.PhotoCamera,
                )
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.littlekenzy.lumencam.domain.model.ShutterSoundStyle.entries.forEach { st ->
                        SegChip(
                            when (st) {
                                com.littlekenzy.lumencam.domain.model.ShutterSoundStyle.CLASSIC -> "经典"
                                com.littlekenzy.lumencam.domain.model.ShutterSoundStyle.SOFT -> "柔和"
                                com.littlekenzy.lumencam.domain.model.ShutterSoundStyle.CRISP -> "清脆"
                                com.littlekenzy.lumencam.domain.model.ShutterSoundStyle.SYSTEM -> "系统"
                            },
                            s.shutterSoundStyle == st,
                            onClick = { vm.update { it.copy(shutterSound = true, shutterSoundStyle = st) }; Unit },
                        )
                    }
                }
                SettingsToggleRow(
                    title = "快门声",
                    subtitle = "拍照时播放快门音（音量 ${"%.0f".format(s.shutterVolume * 100)}%）",
                    checked = s.shutterSound,
                    onChange = { v ->
                        if (v) previewSound.playShutter(s.shutterSoundStyle, s.shutterVolume)
                        vm.update { it.copy(shutterSound = v) }
                    },
                )
            }

            // ============ 取景与拍摄 ============
            SettingsGroupHeader("取景与拍摄")
            SettingsGroupCard {
                SettingsRow(
                    title = "画幅比例",
                    subtitle = "取景、拍照、录像、实况的成品都按这个比例。全屏时用整块传感器",
                    leading = Icons.Rounded.Crop,
                )
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AspectRatioMode.entries.forEach { r ->
                        SegChip(r.label, s.aspectRatio == r, onClick = { vm.update { it.copy(aspectRatio = r) }; Unit })
                    }
                }
                SettingsToggleRow(
                    title = "取景网格线",
                    subtitle = "在取景框里画三分线，方便构图",
                    checked = s.showGrid,
                    onChange = { v -> vm.update { it.copy(showGrid = v) } },
                )
                SettingsToggleRow(
                    title = "性能面板",
                    subtitle = "在取景框显示实测帧率等信息",
                    checked = s.showPerformanceHud,
                    onChange = { v -> vm.update { it.copy(showPerformanceHud = v) } },
                )
                SettingsToggleRow(
                    title = "水平仪",
                    subtitle = "取景框中间显示水平线，歪在 0.8° 内变黄",
                    checked = s.showLevel,
                    onChange = { v -> vm.update { it.copy(showLevel = v) } },
                )
            }
            SettingsGroupCard {
                SettingsRow(
                    title = "闪光灯",
                    subtitle = "拍照补光；自动 = 暗处才闪；拍实况时不起作用",
                    leading = Icons.Rounded.PhotoCamera,
                )
                Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SegChip("关", s.flashMode == FlashMode.OFF, onClick = { vm.update { it.copy(flashMode = FlashMode.OFF) }; Unit })
                    SegChip("自动", s.flashMode == FlashMode.AUTO, onClick = { vm.update { it.copy(flashMode = FlashMode.AUTO) }; Unit })
                    SegChip("开", s.flashMode == FlashMode.ON || s.flashMode == FlashMode.TORCH, onClick = { vm.update { it.copy(flashMode = FlashMode.ON) }; Unit })
                }
                SettingsRow(
                    title = "倒计时拍摄",
                    subtitle = "点快门后倒数，数到 0 自动拍；倒数中再点一下快门取消",
                    leading = Icons.Rounded.Timer,
                )
                Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SegChip("关", s.timerMode == TimerMode.OFF, onClick = { vm.update { it.copy(timerMode = TimerMode.OFF) }; Unit })
                    SegChip("3 秒", s.timerMode == TimerMode.THREE, onClick = { vm.update { it.copy(timerMode = TimerMode.THREE) }; Unit })
                    SegChip("10 秒", s.timerMode == TimerMode.TEN, onClick = { vm.update { it.copy(timerMode = TimerMode.TEN) }; Unit })
                }
                SettingsToggleRow(
                    title = "倒计时震动",
                    subtitle = "倒计时每秒轻震一下",
                    checked = s.haptics,
                    onChange = { v -> vm.update { it.copy(haptics = v) } },
                )
            }

            // ============ 照片 ============
            SettingsGroupHeader("照片")
            SettingsGroupCard {
                SettingsToggleRow(
                    title = "实况照片",
                    subtitle = "拍照时同时录制前后 1.5 秒动态",
                    checked = s.livePhoto,
                    onChange = { v -> vm.update { it.copy(livePhoto = v) } },
                )
                SettingsRow(
                    title = "超分辨率变焦",
                    subtitle = "变焦超过光学倍数时用多帧合成提升清晰度",
                    leading = Icons.Rounded.Speed,
                )
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SuperResZoomMode.entries.forEach { mode ->
                        SegChip(mode.label, s.superResZoomMode == mode, onClick = { vm.update { it.copy(superResZoomMode = mode) }; Unit })
                    }
                }
                SettingsToggleRow(
                    title = "前置镜像",
                    subtitle = "前置拍照时镜像翻转画面",
                    checked = s.mirrorFrontPhotos,
                    onChange = { v -> vm.update { it.copy(mirrorFrontPhotos = v) } },
                )
                SettingsRow(
                    title = "照片质量",
                    subtitle = "JPEG 质量 ${s.jpegQuality}%",
                    leading = Icons.Rounded.Tune,
                )
                androidx.compose.material3.Slider(
                    value = s.jpegQuality.toFloat(),
                    onValueChange = { v -> vm.update { it.copy(jpegQuality = v.roundToInt().coerceIn(50, 100)) } },
                    valueRange = 50f..100f,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
                SettingsToggleRow(
                    title = "位置信息",
                    subtitle = "照片写入 GPS 坐标",
                    checked = s.geotag,
                    onChange = { v ->
                        if (v) locationLauncher.launch(arrayOf("android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION"))
                        vm.update { it.copy(geotag = v) }
                    },
                )
                SettingsToggleRow(
                    title = "RAW",
                    subtitle = "同时保存 DNG 原始文件",
                    checked = s.saveRawWithJpeg,
                    onChange = { v -> vm.update { it.copy(saveRawWithJpeg = v) } },
                )
                SettingsToggleRow(
                    title = "专业模式用 Camera2",
                    subtitle = "启用 Camera2 API（实验性）",
                    checked = s.preferCamera2,
                    onChange = { v -> vm.update { it.copy(preferCamera2 = v) } },
                )
            }

            // ============ 视频 ============
            SettingsGroupHeader("视频")
            SettingsGroupCard {
                SettingsRow(
                    title = "分辨率",
                    subtitle = s.videoResolution.label,
                    leading = Icons.Rounded.Videocam,
                )
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VideoResolution.entries.forEach { r ->
                        SegChip(r.label, s.videoResolution == r, onClick = { vm.update { it.copy(videoResolution = r) }; Unit })
                    }
                }
                SettingsRow(
                    title = "帧率",
                    subtitle = "${s.videoFps} fps",
                    leading = Icons.Rounded.Speed,
                )
                Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(24, 30, 60).forEach { fps ->
                        SegChip("${fps} fps", s.videoFps == fps, onClick = { vm.update { it.copy(videoFps = fps) }; Unit }) }
                    }
                }
                SettingsRow(
                    title = "防抖",
                    subtitle = stabilizationTitle(s.stabilization.name),
                    leading = Icons.Rounded.Straighten,
                )
                Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StabilizationMode.entries.forEach { mode ->
                        SegChip(stabilizationTitle(mode.name), s.stabilization == mode, onClick = { vm.update { it.copy(stabilization = mode) }; Unit })
                    }
                }
            }

            // ============ 调色盘 ============
            SettingsGroupHeader("调色盘")
            SettingsGroupCard {
                SettingsRow(
                    title = "LUT 创意工坊",
                    subtitle = "管理与导入 LUT 预设",
                    leading = Icons.Rounded.Palette,
                    onClick = onOpenLutStudio,
                    trailing = { GlassChip("前往", false, onOpenLutStudio) },
                )
            }

            // ============ 变焦与镜头 ============
            SettingsGroupHeader("变焦与镜头")
            SettingsGroupCard {
                SettingsToggleRow(
                    title = "变焦倍率扩充",
                    subtitle = "启用数码变焦到 100×（含超分合成）",
                    checked = s.force100xZoom,
                    onChange = { v -> vm.update { it.copy(force100xZoom = v) } },
                )
                SettingsToggleRow(
                    title = "超分辨率变焦",
                    subtitle = "数码变焦区间启用多帧合成",
                    checked = s.superResZoomMode != SuperResZoomMode.OFF,
                    onChange = { v -> vm.update { it.copy(superResZoomMode = if (v) SuperResZoomMode.AUTO else SuperResZoomMode.OFF) } },
                )
            }

            // ============ 拍摄处理 ============
            SettingsGroupHeader("拍摄处理")
            SettingsGroupCard {
                // 魔法橡皮擦模型行
                val usedMb = vm.totalModelBytes() / (1024f * 1024f)
                Text(
                    "魔法橡皮擦模型（已存 %.1f MB）".format(usedMb),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                com.littlekenzy.lumencam.feature.eraser.data.ModelCatalog.ALL.forEach { spec ->
                    val st = modelStates[spec.id] ?: ModelDownloadState.NotDownloaded
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(spec.displayName, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                                val sizeLabel = when (st) {
                                    is ModelDownloadState.Ready -> "已安装 %.1f MB · ${spec.licence}".format(st.sizeBytes / 1_048_576f)
                                    is ModelDownloadState.Downloading -> "下载中 ${(st.progress * 100).toInt()}%…"
                                    is ModelDownloadState.Error -> st.message
                                    ModelDownloadState.NotDownloaded -> "%.1f MB · ${spec.inputResolution} · ${spec.licence}".format(spec.approxSizeBytes / 1_048_576f)
                                }
                                Text(sizeLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            when (st) {
                                is ModelDownloadState.Ready -> GlassChip("删除", false, { vm.deleteModel(spec) }, overGpuGlass = false)
                                is ModelDownloadState.Downloading -> GlassChip("${(st.progress * 100).toInt()}%", true, { }, overGpuGlass = false)
                                else -> GlassChip("下载", true, { vm.downloadModel(spec) }, overGpuGlass = false)
                            }
                        }
                        if (st is ModelDownloadState.Downloading) {
                            LinearProgressIndicator(progress = { st.progress }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
            SettingsGroupCard {
                SettingsToggleRow(
                    title = "干净拍摄",
                    subtitle = "多帧合成去除路人杂物",
                    checked = s.cleanShotDuration == CleanShotDuration.SMART,
                    onChange = { v -> vm.update { it.copy(cleanShotDuration = if (v) CleanShotDuration.SMART else CleanShotDuration.SEC_3) } },
                )
                SettingsToggleRow(
                    title = "实况转视频",
                    subtitle = "把实况照片导出为短视频",
                    checked = true,
                    onChange = {  },
                )
            }

            // ============ 取景与控件 ============
            SettingsGroupHeader("取景与控件")
            SettingsGroupCard {
                SettingsToggleRow(
                    title = "取景网格线",
                    subtitle = "在取景框里画三分线，方便构图",
                    checked = s.showGrid,
                    onChange = { v -> vm.update { it.copy(showGrid = v) } },
                )
                SettingsToggleRow(
                    title = "水平仪",
                    subtitle = "取景框中间显示水平线，歪在 0.8° 内变黄",
                    checked = s.showLevel,
                    onChange = { v -> vm.update { it.copy(showLevel = v) } },
                )
                SettingsToggleRow(
                    title = "性能面板",
                    subtitle = "在取景框显示实测帧率等信息",
                    checked = s.showPerformanceHud,
                    onChange = { v -> vm.update { it.copy(showPerformanceHud = v) } },
                )
            }

            // ============ 设备与检测 ============
            SettingsGroupHeader("设备与检测")
            SettingsGroupCard {
                SettingsRow(title = "画质档位", subtitle = "按设备性能自动分配渲染质量；可手动覆盖")
                Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "当前评分 ${vm.tierScore}/100",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ChengyingUi.Accent,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                profile?.specs?.let { sp ->
                    SettingsRow(title = "处理器", subtitle = "${sp.cpuCores} 核 · 最高 ${(sp.maxCpuFreqMhz / 1000.0).toInt()} GHz")
                    SettingsRow(title = "内存", subtitle = "%.1f GB".format(sp.totalRamMb / 1024f))
                    SettingsRow(title = "相机 HAL", subtitle = "硬件支持等级 ${sp.bestHardwareLevel}")
                    SettingsRow(title = "图形接口", subtitle = "OpenGL ES ${sp.glesVersionMajor}")
                } ?: Text("正在读取设备信息…", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            }

            // ============ 关于 ============
            SettingsGroupHeader("关于")
            SettingsGroupCard {
                SettingsRow(
                    title = "故障报错日志",
                    subtitle = "查看应用内错误日志",
                    trailing = { GlassChip("打开", false, { showLogPage = true }) },
                )
                SettingsRow(
                    title = "版本更新",
                    subtitle = "检查是否有新版本",
                    trailing = { GlassChip("检查", false, { showUpdatePage = true }) },
                )
                SettingsRow(
                    title = "关于澄影",
                    subtitle = "应用介绍、分享、开源致谢",
                    trailing = { GlassChip("打开", false, { showAboutPage = true }) },
                )
            }
        }

    // Dialogs inside composable
    if (showCloudConsent) {
        CloudConsentDialog(
            onAccept = { vm.update { it.copy(cloudConsentAccepted = true) }; showCloudConsent = false },
            onDecline = { showCloudConsent = false },
        )
    }
    if (showGitHubTokenDialog) {
        GitHubTokenDialog(vm, { showGitHubTokenDialog = false })
    }
}

@Composable
internal fun SegChip(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .liquidGlass(RoundedCornerShape(20.dp))
            .background(if (selected) ChengyingUi.Accent.copy(alpha = 0.15f) else Color.Transparent)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) ChengyingUi.Accent else Color.White.copy(alpha = 0.7f),
        )
    }
}
private fun stabilizationTitle(value: String) = when (value) {
    "GYRO_EIS" -> "陀螺仪防抖"
    "STANDARD" -> "标准防抖"
    else -> "关闭"
}
