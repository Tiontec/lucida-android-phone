package com.littlekenzy.lumencam.ui.settings

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
    scroll: Boolean = true,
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
                .then(if(scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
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
    SubPageScaffold(scroll=false, title = "故障报错日志", onBack = onBack) {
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
            val shown = remember(entries,filterAll) { (if (filterAll) entries else entries.filter { it.level == AppLog.Level.ERROR }).asReversed() }
            if (shown.isEmpty()) {
                Text(
                    "暂无日志。应用发生错误时会记录在这里。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                LazyColumn(Modifier.fillMaxWidth()) { items(shown) { e ->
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
                            Text(remember(e) { e.formatTime() }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        val context = LocalContext.current
        val records = remember {
            org.json.JSONArray(context.assets.open("release_history.json").bufferedReader().use { it.readText() })
        }
        var history by remember { mutableStateOf(false) }
        var expanded by remember { mutableStateOf(-1) }
        SettingsGroupHeader("本次更新")
        SettingsGroupCard {
            Text(records.getJSONArray(0).getString(1),modifier=Modifier.padding(12.dp))
            SettingsRow("历史版本 · ${records.length()-1} 条记录",if (history) "收起" else "展开",onClick={history=!history})
        }
        if (history) SettingsGroupCard {
            for (i in 1 until records.length()) {
                val row=records.getJSONArray(i)
                SettingsRow(row.getString(0),if (expanded==i) "收起" else "查看更新内容",onClick={expanded=if(expanded==i) -1 else i})
                if (expanded==i) Text(row.getString(1),modifier=Modifier.padding(12.dp))
            }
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
    SubPageScaffold(title = "关于澄影相机", onBack = onBack) { AboutContent() }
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
        val context = LocalContext.current
        var show by remember { mutableStateOf(false) }
        val report=remember(profile) {
            val manager=context.getSystemService(android.hardware.camera2.CameraManager::class.java)
            val concurrent=if(android.os.Build.VERSION.SDK_INT>=30) runCatching {
                manager?.concurrentCameraIds?.joinToString("、"){it.joinToString(" + ")}?.ifBlank { "未报告可并发组合" }
            }.getOrNull() else null
            buildList<String> {
                add("多摄同时工作 · ${concurrent ?: "系统未提供检测结果"}")
                profile?.lenses?.forEach { lens ->
                    val c=profile.capabilities[lens.cameraId]
                    val side=if(lens.facing.name=="BACK") "后置" else "前置"
                    add("$side ${lens.label}× · ID ${lens.cameraId}\n等效 ${lens.equivalentFocalMm.toInt()} mm · 变焦 ${c?.zoomRange?.lower}–${c?.zoomRange?.upper}× · ${c?.maxAeFps} fps · RAW ${if(c?.rawSize!=null) "支持" else "未报告"}")
                }
            }
        }
        SettingsGroupCard {
            SettingsRow("摄像头检测",if(show) "收起" else "查看镜头和多摄同时工作能力",onClick={show=!show})
            if(show) {
                report.forEach { SettingsRow(it) }
                SettingsRow("复制检测结果",onClick={
                    context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                        android.content.ClipData.newPlainText("澄影",report.joinToString("\n")))
                    android.widget.Toast.makeText(context,"已复制检测结果",android.widget.Toast.LENGTH_SHORT).show()
                })
            }
        }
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