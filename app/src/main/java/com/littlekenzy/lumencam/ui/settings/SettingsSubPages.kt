package com.littlekenzy.lumencam.ui.settings

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import com.littlekenzy.lumencam.BuildConfig
import com.littlekenzy.lumencam.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import com.littlekenzy.lumencam.designsystem.glass.liquidGlass
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.safeDrawing
import com.littlekenzy.lumencam.data.log.AppLog
import com.littlekenzy.lumencam.designsystem.components.GlassChip
import com.littlekenzy.lumencam.designsystem.components.GlassIconButton
import com.littlekenzy.lumencam.designsystem.theme.ChengyingUi
import com.littlekenzy.lumencam.domain.model.DeviceProfile
import com.littlekenzy.lumencam.domain.model.DeviceTier
import com.littlekenzy.lumencam.feature.eraser.data.ModelCatalog
import com.littlekenzy.lumencam.feature.eraser.data.ModelDownloadState

/** 子页面通用骨架：圆形玻璃返回键 + 居中白色标题 + 黑底滚动内容。 */
@Composable
private fun SubPageScaffold(
    title: String,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(top = insets.calculateTopPadding(), bottom = insets.calculateBottomPadding()),
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack, overGpuGlass = false, tint = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.weight(1f))
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(40.dp))
            }
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            content()
            Spacer(Modifier.padding(bottom = 24.dp))
        }
    }
}

/**
 * 图5：故障报错日志。环形缓冲的应用内日志，支持清空、按级别筛选。
 */
@Composable
fun FaultLogPage(onBack: () -> Unit) {
    val entries by AppLog.entries.collectAsStateWithLifecycle()
    var filterAll by remember { mutableStateOf(true) }
    SubPageScaffold(title = "故障报错日志", onBack = onBack) {
        SettingsGroupCard {
            SettingsToggleRow(
                title = "记录日志",
                subtitle = "关闭后不再记录新的日志",
                checked = AppLog.recording,
                onChange = { AppLog.recording = it },
            )
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlassChip("全部", filterAll, { filterAll = true }, overGpuGlass = false)
                GlassChip("错误", !filterAll, { filterAll = false }, overGpuGlass = false)
                GlassChip("清空", false, { AppLog.clear() }, overGpuGlass = false)
            }
        }
        SettingsGroupCard {
            val shown = if (filterAll) entries else entries.filter { it.level == AppLog.Level.ERROR }
            if (shown.isEmpty()) {
                Text(
                    "暂无日志。应用发生错误时会记录在这里。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                shown.asReversed().forEach { e ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                e.levelLabel(),
                                style = MaterialTheme.typography.labelMedium,
                                color = when (e.level) {
                                    AppLog.Level.ERROR -> ChengyingUi.RecordRed
                                    AppLog.Level.WARN -> ChengyingUi.Accent
                                    AppLog.Level.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            Text(e.formatTime(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(e.tag, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            e.message,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 图6：版本更新。手动检查 + 显示当前版本。
 */
@Composable
fun UpdatePage(
    checkingUpdate: Boolean,
    onCheckUpdate: () -> Unit,
    hasGitHubToken: Boolean,
    onManageToken: () -> Unit,
    onBack: () -> Unit,
) {
    SubPageScaffold(title = "版本更新", onBack = onBack) {
        SettingsGroupCard {
            SettingsRow(
                title = "当前版本",
                subtitle = "澄影相机 v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            )
            SettingsRow(
                title = "检查更新",
                subtitle = if (checkingUpdate) "正在检查更新…" else "从 Tiontec/lucida-android-phone 检查正式版更新",
                trailing = { GlassChip(if (checkingUpdate) "检查中…" else "检查", false, { if (!checkingUpdate) onCheckUpdate() }, overGpuGlass = false) },
                onClick = { if (!checkingUpdate) onCheckUpdate() },
            )
        }
        SettingsGroupCard {
            SettingsRow(
                title = "GitHub 访问令牌",
                subtitle = if (hasGitHubToken) "已配置 · 提升 LUT 社区下载限额" else "可选 · 仅提高社区 LUT 拉取速率限制",
                trailing = { GlassChip("管理", false, onManageToken, overGpuGlass = false) },
                onClick = onManageToken,
            )
        }
    }
}

/**
 * 图7：关于澄影。
 */
@Composable
fun AboutPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val releases = "https://github.com/Tiontec/lucida-android-phone/releases/latest"
    SubPageScaffold(title = "关于澄影相机", onBack = onBack) {
        Column(
            Modifier.fillMaxWidth().aboutGlass().padding(vertical = 22.dp, horizontal = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(painterResource(id = R.drawable.about_logo), "澄影相机图标", Modifier.size(80.dp))
            Text("澄影相机", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                color = Color.White, modifier = Modifier.padding(top = 10.dp))
            Text("Android  ${BuildConfig.VERSION_NAME}  ·  构建 ${BuildConfig.VERSION_CODE}",
                style = MaterialTheme.typography.bodyMedium, color = Color(0xffd8e4f5))
            Spacer(Modifier.height(12.dp))
            GlassChip("查看发行版和源码", false, {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(releases))) }
                    .onFailure { android.widget.Toast.makeText(context, "无法打开浏览器，可通过分享获取链接", android.widget.Toast.LENGTH_SHORT).show() }
            }, overGpuGlass = false)
        }
        AboutSection("本版更新", context.getString(R.string.installed_changes))
        AboutSection("拍摄与取景", "点击取景器左上角切换画质、帧率、照片格式和画幅。实况照片会保留快门前后的画面。在支持的设备上还可用前后双摄同时拍摄。")
        AboutSection("360° 全景", "在多功能面板中打开全景，选择圆圈定位、圆圈加定格或空间分格。导出 .sphere 文件可与 iOS 澄影交换作品。卸载应用前请单独导出全景原片。")
        AboutSection("相册与编辑", "双指开合调整相册列数，轻点照片下方的信息按钮查看参数。魔法橡皮擦可以移除路人、填补背景或移动主体。实况转视频支持裁剪、调色、配乐和导出。")
        AboutSection("调色与外观", "在创意工坊导入 .cube 调色文件、管理预设与分享风格。在设置里可调整液态玻璃的透明度、边缘折射与开屏波浪模式。")
        AboutSection("开源致谢", "基于 LumenCam 开发。感谢液态玻璃着色器作者 ektogamat 和 Compose、CameraX、MediaPipe 等开源项目。")
        GlassChip("分享澄影相机", false, {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, "澄影相机 Android ${BuildConfig.VERSION_NAME}\n$releases")
            }
            context.startActivity(Intent.createChooser(send, "分享澄影相机"))
        }, overGpuGlass = false)
    }
}

private fun Modifier.aboutGlass() = liquidGlass(RoundedCornerShape(24.dp))
    .background(Brush.linearGradient(listOf(Color(0xd5324157), Color(0xe1141926))))

@Composable
private fun AboutSection(title: String, body: String) {
    Column(Modifier.fillMaxWidth().aboutGlass().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color(0xffffd463))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = Color(0xffeef3fc))
    }
}

/**
 * 设备与检测子页：画质档位说明 + 硬件规格。
 */
@Composable
fun DeviceCheckPage(
    profile: DeviceProfile?,
    tierScore: Int,
    currentOverride: DeviceTier?,
    onTierOverride: (DeviceTier?) -> Unit,
    onBack: () -> Unit,
) {
    SubPageScaffold(title = "设备与检测", onBack = onBack) {
        SettingsGroupCard {
            SettingsRow(title = "画质档位", subtitle = "所有档位都保留取景玻璃折射。可按设备性能选择画质。")
            Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SegChip("自动", selected = currentOverride == null, onClick = { onTierOverride(null) })
                SegChip("低", selected = currentOverride == DeviceTier.LOW, onClick = { onTierOverride(DeviceTier.LOW) })
                SegChip("中", selected = currentOverride == DeviceTier.MID, onClick = { onTierOverride(DeviceTier.MID) })
                SegChip("高", selected = currentOverride == DeviceTier.HIGH, onClick = { onTierOverride(DeviceTier.HIGH) })
            }
            Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "当前评分 $tierScore/100",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ChengyingUi.Accent,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }
        SettingsGroupCard {
            profile?.specs?.let { sp ->
                SettingsRow(title = "处理器", subtitle = "${sp.cpuCores} 核 · 最高 ${(sp.maxCpuFreqMhz / 1000.0).toInt()} GHz")
                SettingsRow(title = "内存", subtitle = "%.1f GB".format(sp.totalRamMb / 1024f))
                SettingsRow(title = "相机 HAL", subtitle = "硬件支持等级 ${sp.bestHardwareLevel}")
                SettingsRow(title = "图形接口", subtitle = "OpenGL ES ${sp.glesVersionMajor}")
            } ?: Text("正在读取设备信息…", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        }
    }
}

/** 魔法橡皮擦 AI 模型下载/删除行（液态相机原有功能，汉化后迁入新分组）。 */
@Composable
internal fun EraserModelRows(
    vm: SettingsViewModel,
    modelStates: Map<String, ModelDownloadState>,
) {
    val usedMb = vm.totalModelBytes() / (1024f * 1024f)
    Text(
        "本机 AI 模型（已存 %.1f MB）".format(usedMb),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    ModelCatalog.ALL.forEach { spec ->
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

/** 云端增强知情确认框（保留原功能）。 */
@Composable
fun CloudConsentDialog(onAccept: () -> Unit, onDecline: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDecline,
        title = { Text("开启云端增强？") },
        text = {
            Text("开启后，部分擦除任务会上传到服务器处理（默认全部在本机完成）。上传仅在你主动使用时发生，可随时关闭。")
        },
        confirmButton = { TextButton(onClick = onAccept) { Text("开启") } },
        dismissButton = { TextButton(onClick = onDecline) { Text("暂不") } },
    )
}

/** GitHub 令牌管理框（保留原功能，汉化）。 */
@Composable
fun GitHubTokenDialog(vm: SettingsViewModel, onDismiss: () -> Unit) {
    var tokenDraft by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("个人 GitHub 令牌") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "可选：把社区 LUT 的 GitHub 速率上限从每小时 60 次提升到 5000 次。令牌用 Android EncryptedSharedPreferences（AES-256-GCM）保存在本机，只会发给 api.github.com。",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = tokenDraft,
                    onValueChange = { tokenDraft = it },
                    singleLine = true,
                    label = { Text("ghp_…（留空清除）") },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                vm.saveGitHubToken(tokenDraft)
                onDismiss()
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}