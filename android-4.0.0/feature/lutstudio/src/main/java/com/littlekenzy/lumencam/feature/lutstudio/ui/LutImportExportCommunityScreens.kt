package com.littlekenzy.lumencam.feature.lutstudio.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.littlekenzy.lumencam.designsystem.components.GlassChip
import com.littlekenzy.lumencam.designsystem.glass.liquidGlass
import com.littlekenzy.lumencam.domain.model.ColorSpaceProfile
import com.littlekenzy.lumencam.feature.lutstudio.domain.ExportLutUseCase
import com.littlekenzy.lumencam.feature.lutstudio.domain.LicenceCategory
import com.littlekenzy.lumencam.feature.lutstudio.domain.LicenceClassifier
import com.littlekenzy.lumencam.feature.lutstudio.domain.LutFormat
import com.littlekenzy.lumencam.feature.lutstudio.domain.LutParseResult
import com.littlekenzy.lumencam.feature.lutstudio.engine.LutEvaluator

/** Importer Screen (Section 3): SAF picker, Paste URL, Watch folder, live thumbnails, repair & dedup. */
@Composable
fun LutImporterContent(
    state: LutStudioUiState,
    vm: LutStudioViewModel,
    onPickFiles: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .liquidGlass(RoundedCornerShape(20.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("导入 LUT", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "支持 .cube、.3dl、HALD 图片、条带式 PNG、.look、.csp、.lmlut 和 ZIP 合集。单个 LUT 最大 50 MB，合集最大 300 MB。也可从其他应用分享，或分屏拖入。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassChip(text = "选择文件 / 压缩包", selected = true, onClick = onPickFiles, overGpuGlass = false)
                    GlassChip(text = "扫描监视文件夹", selected = false, onClick = { vm.scanWatchFolder(false) }, overGpuGlass = false)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = state.importUrlText,
                        onValueChange = vm::setImportUrlText,
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text("粘贴 LUT 下载地址或 GitHub 链接…") },
                        shape = RoundedCornerShape(14.dp),
                    )
                    GlassChip(text = "获取", selected = false, onClick = { vm.importFromUrl(state.importUrlText) }, overGpuGlass = false)
                }
                if (state.importingBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }

        if (state.stagedCandidates.isNotEmpty()) {
            item {
                val readyCount = state.stagedCandidates.count { it.selected && it.result is LutParseResult.Success }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("待导入（${state.stagedCandidates.size}）", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = vm::clearStagedCandidates) { Text("清除") }
                        GlassChip(
                            text = "导入 $readyCount 项",
                            selected = readyCount > 0,
                            onClick = { if (readyCount > 0) vm.confirmImportSelected() },
                            overGpuGlass = false,
                        )
                    }
                }
            }

            items(state.stagedCandidates, key = { it.id }) { c ->
                val ok = c.result as? LutParseResult.Success
                val bad = c.result as? LutParseResult.Malformed
                Column(
                    Modifier
                        .fillMaxWidth()
                        .liquidGlass(RoundedCornerShape(18.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (ok != null) {
                            Checkbox(checked = c.selected, onCheckedChange = { vm.toggleCandidateSelected(c.id) })
                        } else {
                            Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        }
                        if (c.thumbnail != null) {
                            Image(
                                bitmap = c.thumbnail.asImageBitmap(),
                                contentDescription = c.fileName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(64.dp, 44.dp).clip(RoundedCornerShape(8.dp)),
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(ok?.lut?.title ?: c.fileName, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (ok != null) {
                                Text(
                                    "${ok.lut.format.displayName} · ${ok.lut.size}pt · ${c.categoryFolder} · ${(c.overrideInputSpace ?: ok.lut.inputSpace).label}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (c.alreadyInLibrary) {
                                    Text("素材库中已有相同文件", style = MaterialTheme.typography.labelSmall, color = Color(0xFFFFB703))
                                }
                            } else if (bad != null) {
                                Text(bad.explanation(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    if (ok != null) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(ColorSpaceProfile.REC709_SRGB, ColorSpaceProfile.S_LOG3, ColorSpaceProfile.LOG_C, ColorSpaceProfile.V_LOG, ColorSpaceProfile.F_LOG).forEach { sp ->
                                GlassChip(
                                    text = sp.label,
                                    selected = (c.overrideInputSpace ?: ok.lut.inputSpace) == sp,
                                    onClick = { vm.overrideCandidateInputSpace(c.id, sp) },
                                    overGpuGlass = false,
                                )
                            }
                        }
                    } else if (bad?.canRepair == true) {
                        GlassChip(text = "尝试修复无效值和越界数值", selected = true, onClick = { vm.tryRepairCandidate(c) }, overGpuGlass = false)
                    }
                }
            }
        }
    }
}

/** Exporter & Bake Look Screen (Section 4). */
@Composable
fun LutExporterContent(
    state: LutStudioUiState,
    vm: LutStudioViewModel,
) {
    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { uri: Uri? ->
        if (uri != null) vm.runExport(ExportLutUseCase.Destination.SAF_URI, safUri = uri)
    }

    val selectedLut = state.luts.firstOrNull { it.id == state.exportSourceLutId }
    val redistributionBlocked = selectedLut != null &&
        !LicenceClassifier.classify(selectedLut.licence).allowsRedistribution &&
        selectedLut.sourceUrl.isNotBlank()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .liquidGlass(RoundedCornerShape(20.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("导出并合成 3D LUT", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("来源", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GlassChip(
                        text = "将当前调色方案合成为 LUT（${state.builderTemplate.name}）",
                        selected = state.exportSourceLutId == null,
                        onClick = { vm.setExportSourceLutId(null) },
                        overGpuGlass = false,
                    )
                    state.luts.take(12).forEach { item ->
                        GlassChip(
                            text = item.title,
                            selected = state.exportSourceLutId == item.id,
                            onClick = { vm.setExportSourceLutId(item.id) },
                            overGpuGlass = false,
                        )
                    }
                }

                if (redistributionBlocked) {
                    Text(
                        "「${selectedLut!!.title}」的许可协议「${selectedLut.licence}」不允许再次分发，无法导出。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                if (state.exportSourceLutId == null) {
                    Text(
                        "3D LUT 只能保存颜色变化，无法包含颗粒、暗角等空间效果。请选择 .lmlut 格式保留完整调色设置。",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFFB703),
                    )
                }
            }
        }

        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .liquidGlass(RoundedCornerShape(20.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("输出格式与精度", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(LutFormat.CUBE, LutFormat.LUSTRE_3DL, LutFormat.HALD_PNG, LutFormat.STRIP_PNG, LutFormat.LUMEN_PACKAGE).forEach { fmt ->
                        GlassChip(text = fmt.displayName, selected = state.exportFormat == fmt, onClick = { vm.setExportFormat(fmt) }, overGpuGlass = false)
                    }
                }
                if (state.exportFormat == LutFormat.HALD_PNG) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(8, 12).forEach { lvl ->
                            GlassChip(text = "HALD 等级 $lvl（${lvl * lvl}³）", selected = state.exportHaldLevel == lvl, onClick = { vm.setExportHaldLevel(lvl) }, overGpuGlass = false)
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(17, 33, 65).forEach { pts ->
                            GlassChip(text = "${pts}³ 个采样点", selected = state.exportCubeSize == pts, onClick = { vm.setExportCubeSize(pts) }, overGpuGlass = false)
                        }
                    }
                }
                Text("目标输入色彩空间", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(ColorSpaceProfile.REC709_SRGB, ColorSpaceProfile.S_LOG3, ColorSpaceProfile.LOG_C, ColorSpaceProfile.V_LOG).forEach { sp ->
                        GlassChip(text = sp.label, selected = state.exportInputSpace == sp, onClick = { vm.setExportInputSpace(sp) }, overGpuGlass = false)
                    }
                }
                OutlinedTextField(value = state.exportAuthor, onValueChange = vm::setExportAuthor, label = { Text("作者") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = state.exportDescription, onValueChange = vm::setExportDescription, label = { Text("描述") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("CC0-1.0", "MIT", "CC-BY-4.0", "CC-BY-SA-4.0").forEach { lic ->
                        GlassChip(text = lic, selected = state.exportLicence == lic, onClick = { vm.setExportLicence(lic) }, overGpuGlass = false)
                    }
                }
                if (state.exportingBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassChip(
                        text = "保存到 Pictures/LumenCam/LUTs/Exports",
                        selected = !redistributionBlocked,
                        onClick = { if (!redistributionBlocked) vm.runExport(ExportLutUseCase.Destination.PUBLIC_FOLDER) },
                        overGpuGlass = false,
                    )
                    GlassChip(
                        text = "保存到文件…",
                        selected = false,
                        onClick = {
                            if (!redistributionBlocked) {
                                val base = (selectedLut?.title ?: state.builderTemplate.name).replace(Regex("[^A-Za-z0-9._-]"), "_")
                                safLauncher.launch("$base.${state.exportFormat.extension}")
                            }
                        },
                        overGpuGlass = false,
                    )
                    GlassChip(
                        text = "分享",
                        selected = false,
                        onClick = { if (!redistributionBlocked) vm.runExport(ExportLutUseCase.Destination.SHARE_FILE) },
                        overGpuGlass = false,
                    )
                }
            }
        }
    }
}

/** Community Browser Screen (Section 8): Curated GitHub packs, live search, tree browser & licence confirmation. */
@Composable
fun CommunityBrowserContent(
    state: LutStudioUiState,
    vm: LutStudioViewModel,
) {
    val opened = state.openedRepo
    if (opened != null) {
        // Repository Tree Browser
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .liquidGlass(RoundedCornerShape(20.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = vm::closeOpenedRepo) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回社区")
                        }
                        Column(Modifier.weight(1f)) {
                            Text(opened.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("${opened.fullName} · ★ ${opened.stars}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { vm.openReportRepositoryUrl(opened) }) {
                            Icon(Icons.Rounded.Flag, contentDescription = "举报仓库")
                        }
                    }
                    LicenceBadgeChip(opened.licence, opened.licenceCategory)
                    if (opened.description.isNotBlank()) {
                        Text(opened.description, style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassChip(
                            text = "下载完整合集 (.zip)",
                            selected = true,
                            onClick = { vm.requestDownloadFullRepoPack(opened) },
                            overGpuGlass = false,
                        )
                    }
                    if (state.communityBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    state.communityError?.let { err ->
                        Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            state.downloadProgressLabel?.let { label ->
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .liquidGlass(RoundedCornerShape(16.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.labelMedium)
                            LinearProgressIndicator(progress = { state.downloadProgressFraction }, modifier = Modifier.fillMaxWidth())
                        }
                        IconButton(onClick = vm::cancelActiveDownload) {
                            Icon(Icons.Rounded.Close, contentDescription = "取消下载")
                        }
                    }
                }
            }

            items(state.openedRepoFiles, key = { it.path }) { file ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .liquidGlass(RoundedCornerShape(16.dp))
                        .clickable { vm.requestDownloadCommunityFile(opened, file) }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(file.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${file.folder.ifBlank { "root" }} · ${file.sizeBytes / 1024} KB · .${file.extension}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.Rounded.CloudDownload, contentDescription = "下载 LUT", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    } else {
        // Community Home: Curated Verified Packs + GitHub Search + Paste URL
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .liquidGlass(RoundedCornerShape(20.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("社区 LUT（GitHub）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "浏览精选公开仓库或实时搜索。仅请求 GitHub 公开接口，不上传个人资料。可在设置的「LUT 创意工坊」中关闭。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!state.communityEnabled) {
                        Text("社区 LUT 已在设置中关闭。", color = Color(0xFFFFB703), style = MaterialTheme.typography.labelMedium)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = state.communitySearchQuery,
                            onValueChange = vm::setCommunitySearchQuery,
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            placeholder = { Text("搜索 GitHub 上的 LUT，例如胶片、富士、柯达…") },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            shape = RoundedCornerShape(14.dp),
                        )
                        GlassChip(text = "搜索", selected = true, onClick = vm::searchCommunityGitHub, overGpuGlass = false)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = state.communityPasteUrl,
                            onValueChange = vm::setCommunityPasteUrl,
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            placeholder = { Text("粘贴 GitHub 仓库或 .cube 文件链接…") },
                            shape = RoundedCornerShape(14.dp),
                        )
                        GlassChip(text = "打开", selected = false, onClick = { vm.importFromUrl(state.communityPasteUrl) }, overGpuGlass = false)
                    }
                    if (state.rateLimitInfo.isLimited) {
                        Text(
                            "GitHub 请求次数已用尽（${state.rateLimitInfo.remaining}/${state.rateLimitInfo.limit}），可在设置中添加个人访问令牌。",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFFFB703),
                        )
                    }
                    if (state.communityBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    state.communityError?.let { err ->
                        Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            items(state.communityRepos, key = { it.id }) { r ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .liquidGlass(RoundedCornerShape(18.dp))
                        .clickable { vm.openCommunityRepo(r) }
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(r.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${r.fullName} · ${if (r.lutCount > 0) "${r.lutCount} 个 LUT" else r.formats.joinToString("/")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Star, contentDescription = null, tint = Color(0xFFFFD166), modifier = Modifier.size(16.dp))
                            Text("${r.stars}", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    if (r.description.isNotBlank()) {
                        Text(r.description, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LicenceBadgeChip(r.licence, r.licenceCategory)
                        if (r.isCurated) {
                            Text(
                                "精选",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    // Mandatory Licence Confirmation Gate for Unknown / Non-Commercial LUTs (Section 8)
    state.pendingLicenceConfirmRepo?.let { confirmRepo ->
        AlertDialog(
            onDismissRequest = vm::dismissLicenceDialog,
            title = { Text("确认 LUT 许可协议") },
            text = {
                Text(
                    "仓库「${confirmRepo.fullName}」采用「${confirmRepo.licence}」许可协议（${confirmRepo.licenceCategory.badge}）。\n\n" +
                        "商用前请先核对作者的授权条款。澄影相机会限制再次分发或导出这些 LUT。",
                )
            },
            confirmButton = {
                TextButton(onClick = vm::confirmPendingLicenceDownload) { Text("已了解，继续下载") }
            },
            dismissButton = {
                TextButton(onClick = vm::dismissLicenceDialog) { Text("取消") }
            },
        )
    }
}

@Composable
private fun LicenceBadgeChip(rawLicence: String, category: LicenceCategory) {
    val bg = when (category) {
        LicenceCategory.FREE_TO_USE -> Color(0xFF2EC4B6)
        LicenceCategory.SHARE_ALIKE -> Color(0xFF3A86FF)
        LicenceCategory.NON_COMMERCIAL -> Color(0xFFFF9F1C)
        LicenceCategory.UNKNOWN -> Color(0xFFEF476F)
    }
    Text(
        text = "${category.badge} ($rawLicence)",
        style = MaterialTheme.typography.labelSmall,
        color = bg,
        modifier = Modifier
            .background(bg.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

private fun LutParseResult.Malformed.explanation(): String {
    val detail = reason.lowercase()
    val message = when {
        reason.any { it in '一'..'龥' } -> reason
        "50 mb" in detail -> "单个 LUT 文件不能超过 50 MB。"
        "300 mb" in detail -> "合集大小不能超过 300 MB。"
        "extension" in detail -> "不支持此文件格式，请选择 LUT 文件或 ZIP 合集。"
        "dimensions" in detail -> "图片尺寸不符合 HALD 或条带式 LUT 的要求。"
        "truncated" in detail || "incomplete" in detail -> "数据不完整，请重新下载或导出文件。"
        "nan" in detail || "out-of-range" in detail -> "颜色数值无效或超出范围。"
        "rgb" in detail || "triplet" in detail -> "颜色数据格式有误，每组应包含红、绿、蓝三个数值。"
        "size" in detail || "header" in detail -> "请检查 LUT 文件头和采样点数量。"
        "decode" in detail -> "无法读取图片，请检查文件是否损坏。"
        "zip" in detail -> "无法解压合集，请检查压缩包和文件路径。"
        else -> "无法导入文件，请检查文件格式、内容和读取权限。"
    }
    return (lineNumber?.let { "第 ${it} 行：" } ?: "") + message
}
