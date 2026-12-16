package com.littlekenzy.lumencam.feature.lutstudio.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.littlekenzy.lumencam.designsystem.components.GlassChip
import com.littlekenzy.lumencam.designsystem.glass.GlassSlider
import com.littlekenzy.lumencam.designsystem.glass.GlassSwitch
import com.littlekenzy.lumencam.designsystem.glass.liquidGlass
import com.littlekenzy.lumencam.domain.model.AspectRatioMode
import com.littlekenzy.lumencam.domain.model.ColorSpaceProfile
import com.littlekenzy.lumencam.domain.model.HdrLutMode
import com.littlekenzy.lumencam.domain.model.VideoResolution
import com.littlekenzy.lumencam.feature.lutstudio.domain.ColourStyleStarter
import com.littlekenzy.lumencam.feature.lutstudio.domain.FilmGrainSize
import com.littlekenzy.lumencam.feature.lutstudio.domain.LetterboxPreset
import com.littlekenzy.lumencam.feature.lutstudio.domain.LookBuilderTab
import com.littlekenzy.lumencam.feature.lutstudio.domain.ScopeMode
import com.littlekenzy.lumencam.feature.lutstudio.domain.TemplateApplyScope
import com.littlekenzy.lumencam.feature.lutstudio.engine.LutThumbnailAndScopes
import kotlin.math.roundToInt

/**
 * Full Look Builder (Section 6):
 *  - Live graded preview with Split View wipe, Hold-to-Compare, A/B Template Compare, and Scopes
 *  - 4 Liquid Glass tabs: Colour, Quality, HDR, Cinematic
 *  - Save as Template (name, category, tags, apply-on-launch, scope) & Bake to 3D LUT
 */
@Composable
fun LookBuilderContent(
    state: LutStudioUiState,
    vm: LutStudioViewModel,
    onAppliedToCamera: () -> Unit,
) {
    val tpl = state.builderTemplate
    var showSaveDialog by remember { mutableStateOf(false) }

    val refImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        if (uri != null) vm.matchReferenceImageUri(uri)
    }

    Column(Modifier.fillMaxSize()) {
        // Live Preview Viewport with Split-View, Hold-to-Compare & Scopes
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF101218))
                .pointerInput(state.splitViewEnabled) {
                    if (state.splitViewEnabled) {
                        detectHorizontalDragGestures { change, _ ->
                            val ratio = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0.05f, 0.95f)
                            vm.setSplitViewRatio(ratio)
                        }
                    } else {
                        detectTapGestures(
                            onPress = {
                                vm.setHoldOriginal(true)
                                tryAwaitRelease()
                                vm.setHoldOriginal(false)
                            },
                        )
                    }
                },
        ) {
            val gradedBmp = state.previewBitmap
            val rawBmp = state.rawPreviewBitmap
            val displayBmp = if (state.holdOriginal) rawBmp else gradedBmp

            if (displayBmp != null) {
                Image(
                    bitmap = displayBmp.asImageBitmap(),
                    contentDescription = "风格构建预览",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (state.splitViewEnabled && rawBmp != null && gradedBmp != null && !state.holdOriginal) {
                // Draw raw image clipped on left of split ratio + crisp wipe line
                Canvas(Modifier.fillMaxSize()) {
                    val splitX = size.width * state.splitViewRatio
                    drawLine(Color.White, Offset(splitX, 0f), Offset(splitX, size.height), strokeWidth = 2.5f)
                }
            }

            // Cinema Letterbox preview bars
            if (tpl.letterbox != LetterboxPreset.OFF) {
                val barFrac = when (tpl.letterbox) {
                    LetterboxPreset.CINEMASCOPE_239 -> 0.13f
                    LetterboxPreset.ANAMORPHIC_235 -> 0.12f
                    LetterboxPreset.WIDESCREEN_185 -> 0.04f
                    LetterboxPreset.OFF -> 0f
                }
                Box(Modifier.fillMaxWidth().height((180 * barFrac).dp).background(Color.Black).align(Alignment.TopCenter))
                Box(Modifier.fillMaxWidth().height((180 * barFrac).dp).background(Color.Black).align(Alignment.BottomCenter))
            }

            // Scopes Overlay (Histogram, Waveform, Vectorscope, False Colour indicator)
            if (state.scopeMode != ScopeMode.NONE && state.scopeTelemetry != null) {
                ScopeOverlayWidget(
                    mode = state.scopeMode,
                    telemetry = state.scopeTelemetry,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(width = 128.dp, height = 64.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.62f)),
                )
            }

            // Top-left live status badge
            Text(
                text = when {
                    state.holdOriginal -> "原图"
                    state.showingTemplateB -> "B · ${state.compareTemplateB?.name.orEmpty()}"
                    else -> "A · ${tpl.name}"
                },
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }

        // Quick compare / scopes / apply toolbar
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            GlassChip(text = "实时应用", selected = true, onClick = { vm.applyTemplateToCamera(tpl, onAppliedToCamera) }, overGpuGlass = false)
            GlassChip(text = "保存模板", selected = false, onClick = { showSaveDialog = true }, overGpuGlass = false)
            GlassChip(text = "烘焙 LUT", selected = false, onClick = { vm.setExportSourceLutId(null); vm.setDestination(StudioDestination.EXPORTER) }, overGpuGlass = false)
            GlassChip(text = if (state.splitViewEnabled) "分屏已开" else "分屏视图", selected = state.splitViewEnabled, onClick = vm::toggleSplitView, overGpuGlass = false)
            GlassChip(
                text = if (state.compareTemplateB != null) (if (state.showingTemplateB) "显示 A" else "显示 B") else "设置 A/B",
                selected = state.showingTemplateB,
                onClick = {
                    if (state.compareTemplateB == null) vm.setCompareTemplateB(state.templates.firstOrNull { it.id != tpl.id })
                    else vm.toggleABCompare()
                },
                overGpuGlass = false,
            )
            ScopeMode.entries.forEach { m ->
                GlassChip(text = "示波器：${m.label}", selected = state.scopeMode == m, onClick = { vm.setScopeMode(m) }, overGpuGlass = false)
            }
        }

        // 4 Look Builder Tabs: Colour | Quality | HDR | Cinematic
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LookBuilderTab.entries.forEach { tab ->
                Box(Modifier.weight(1f)) {
                    GlassChip(
                        text = tab.label,
                        selected = state.builderTab == tab,
                        onClick = { vm.setBuilderTab(tab) },
                        overGpuGlass = false,
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (state.builderTab) {
                LookBuilderTab.COLOUR -> {
                    item {
                        BuilderCard("色彩预设与参考图匹配") {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ColourStyleStarter.entries.forEach { starter ->
                                    GlassChip(text = starter.label, selected = false, onClick = { vm.applyStyleStarter(starter) }, overGpuGlass = false)
                                }
                            }
                            GlassChip(
                                text = "从参考图匹配色彩",
                                selected = false,
                                onClick = { refImagePicker.launch("image/*") },
                                overGpuGlass = false,
                            )
                        }
                    }
                    item {
                        BuilderCard("叠加 LUT（${tpl.lutStack.size}/3）") {
                            if (tpl.lutStack.isEmpty()) {
                                Text("在素材库点「+」添加已导入的 LUT。最多叠加 3 个，渲染时会合并成一个 3D LUT。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                tpl.lutStack.forEachIndexed { idx, entry ->
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                        Text("${idx + 1}. ${entry.title}", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                        Text("${(entry.intensity * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall)
                                        IconButton(onClick = {
                                            vm.updateBuilderTemplate { it.copy(lutStack = it.lutStack.filterIndexed { i, _ -> i != idx }) }
                                        }) { Icon(Icons.Rounded.Delete, contentDescription = "移除图层") }
                                    }
                                    GlassSlider(
                                        value = entry.intensity,
                                        onValueChange = { v ->
                                            vm.updateBuilderTemplate {
                                                it.copy(lutStack = it.lutStack.mapIndexed { i, e -> if (i == idx) e.copy(intensity = v) else e })
                                            }
                                        },
                                    )
                                }
                            }
                            SliderRow("总 LUT 强度", tpl.lutIntensity, 0f..1f, "${(tpl.lutIntensity * 100).roundToInt()}%") { v ->
                                vm.updateBuilderTemplate { it.copy(lutIntensity = v) }
                            }
                            Text("工作输入色彩空间", style = MaterialTheme.typography.labelMedium)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(ColorSpaceProfile.REC709_SRGB, ColorSpaceProfile.S_LOG3, ColorSpaceProfile.LOG_C, ColorSpaceProfile.V_LOG, ColorSpaceProfile.F_LOG, ColorSpaceProfile.ACESCCT).forEach { sp ->
                                    GlassChip(text = sp.label, selected = tpl.inputSpace == sp, onClick = { vm.updateBuilderTemplate { it.copy(inputSpace = sp) } }, overGpuGlass = false)
                                }
                            }
                        }
                    }
                    item {
                        val a = tpl.adjustments
                        BuilderCard("影调、白平衡与分区调色") {
                            SliderRow("曝光", a.exposure, -2f..2f, "%+.2f EV".format(a.exposure)) { v -> vm.updateBuilderTemplate { it.copy(adjustments = a.copy(exposure = v)) } }
                            SliderRow("对比度", a.contrast, -1f..1f, "%+.0f".format(a.contrast * 100)) { v -> vm.updateBuilderTemplate { it.copy(adjustments = a.copy(contrast = v)) } }
                            SliderRow("高光", a.highlights, -1f..1f, "%+.0f".format(a.highlights * 100)) { v -> vm.updateBuilderTemplate { it.copy(adjustments = a.copy(highlights = v)) } }
                            SliderRow("阴影", a.shadows, -1f..1f, "%+.0f".format(a.shadows * 100)) { v -> vm.updateBuilderTemplate { it.copy(adjustments = a.copy(shadows = v)) } }
                            SliderRow("色温", a.warmth, -1f..1f, "%+.0f".format(a.warmth * 100)) { v -> vm.updateBuilderTemplate { it.copy(adjustments = a.copy(warmth = v)) } }
                            SliderRow("色调", a.tint, -1f..1f, "%+.0f".format(a.tint * 100)) { v -> vm.updateBuilderTemplate { it.copy(adjustments = a.copy(tint = v)) } }
                            SliderRow("自然饱和度", a.vibrance, -1f..1f, "%+.0f".format(a.vibrance * 100)) { v -> vm.updateBuilderTemplate { it.copy(adjustments = a.copy(vibrance = v)) } }
                            SliderRow("饱和度", a.saturation, -1f..1f, "%+.0f".format(a.saturation * 100)) { v -> vm.updateBuilderTemplate { it.copy(adjustments = a.copy(saturation = v)) } }
                            SliderRow("阴影色调（青绿 ↔ 琥珀）", a.shadowTint, -1f..1f, "%+.0f".format(a.shadowTint * 100)) { v -> vm.updateBuilderTemplate { it.copy(adjustments = a.copy(shadowTint = v)) } }
                            SliderRow("高光色调（银白 ↔ 金黄）", a.highlightTint, -1f..1f, "%+.0f".format(a.highlightTint * 100)) { v -> vm.updateBuilderTemplate { it.copy(adjustments = a.copy(highlightTint = v)) } }
                            SliderRow("哑光褪色", a.fade, 0f..1f, "${(a.fade * 100).roundToInt()}%") { v -> vm.updateBuilderTemplate { it.copy(adjustments = a.copy(fade = v)) } }
                            SliderRow("肤色保护", tpl.skinToneProtect, 0f..1f, "${(tpl.skinToneProtect * 100).roundToInt()}%") { v -> vm.updateBuilderTemplate { it.copy(skinToneProtect = v) } }
                        }
                    }
                    item {
                        val hueLabels = listOf("红色", "橙色", "黄色", "绿色", "青色", "蓝色", "紫色", "洋红")
                        BuilderCard("分色饱和度（八色）") {
                            hueLabels.forEachIndexed { idx, label ->
                                val cur = tpl.hueSatWeights.getOrElse(idx) { 0f }
                                SliderRow(label, cur, -1f..1f, "%+.0f".format(cur * 100)) { v ->
                                    vm.updateBuilderTemplate { t ->
                                        val list = t.hueSatWeights.toMutableList().also { while (it.size < 8) it.add(0f); it[idx] = v }
                                        t.copy(hueSatWeights = list)
                                    }
                                }
                            }
                        }
                    }
                }

                LookBuilderTab.QUALITY -> {
                    item {
                        BuilderCard("照片拍摄画质") {
                            ChipRow("照片格式", listOf("JPEG", "HEIF", "RAW_DNG", "RAW_PLUS_JPEG"), tpl.photoFormat) { v ->
                                vm.updateBuilderTemplate { it.copy(photoFormat = v) }
                            }
                            SliderRow("JPEG / HEIF 画质", tpl.photoQuality.toFloat(), 70f..100f, "${tpl.photoQuality}%") { v ->
                                vm.updateBuilderTemplate { it.copy(photoQuality = v.roundToInt()) }
                            }
                            ChipRow("分辨率", listOf("FULL", "12MP", "48MP"), tpl.photoResolution) { v ->
                                vm.updateBuilderTemplate { it.copy(photoResolution = v) }
                            }
                            SwitchRow("实况照片", tpl.livePhoto) { v -> vm.updateBuilderTemplate { it.copy(livePhoto = v) } }
                        }
                    }
                    item {
                        BuilderCard("视频画质、帧率与编码") {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                VideoResolution.entries.forEach { res ->
                                    GlassChip(text = res.label, selected = tpl.videoResolution == res, onClick = { vm.updateBuilderTemplate { it.copy(videoResolution = res) } }, overGpuGlass = false)
                                }
                            }
                            ChipRow("帧率（帧/秒）", listOf("24", "25", "30", "48", "50", "60"), tpl.videoFps.toString()) { v ->
                                vm.updateBuilderTemplate { it.copy(videoFps = v.toInt()) }
                            }
                            ChipRow("编码格式", listOf("H264", "HEVC"), tpl.videoCodec) { v ->
                                vm.updateBuilderTemplate { it.copy(videoCodec = v) }
                            }
                            ChipRow("位深", listOf("8", "10"), tpl.bitDepth.toString()) { v ->
                                vm.updateBuilderTemplate { it.copy(bitDepth = v.toInt()) }
                            }
                            ChipRow("码率", listOf("STANDARD", "HIGH", "MASTER"), tpl.videoBitratePreset) { v ->
                                vm.updateBuilderTemplate { it.copy(videoBitratePreset = v) }
                            }
                            ChipRow("防抖", listOf("OFF", "STANDARD", "GYRO_EIS"), tpl.stabilization) { v ->
                                vm.updateBuilderTemplate { it.copy(stabilization = v) }
                            }
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                AspectRatioMode.entries.forEach { ar ->
                                    GlassChip(text = ar.label, selected = tpl.aspectRatio == ar, onClick = { vm.updateBuilderTemplate { it.copy(aspectRatio = ar) } }, overGpuGlass = false)
                                }
                            }
                            ChipRow("降噪", listOf("OFF", "LOW", "BALANCED", "HIGH"), tpl.noiseReduction) { v ->
                                vm.updateBuilderTemplate { it.copy(noiseReduction = v) }
                            }
                            SliderRow("锐化", tpl.sharpness, 0f..1f, "${(tpl.sharpness * 100).roundToInt()}%") { v ->
                                vm.updateBuilderTemplate { it.copy(sharpness = v) }
                            }
                        }
                    }
                }

                LookBuilderTab.HDR -> {
                    item {
                        BuilderCard("HDR 拍摄与色调映射") {
                            ChipRow("照片 HDR", listOf("OFF", "AUTO", "ALWAYS"), tpl.hdrMode) { v ->
                                vm.updateBuilderTemplate { it.copy(hdrMode = v) }
                            }
                            SwitchRow("超高清动态范围增益图（Android 14 及以上）", tpl.ultraHdrGainMap) { v ->
                                vm.updateBuilderTemplate { it.copy(ultraHdrGainMap = v) }
                            }
                            ChipRow("视频 HDR 格式", listOf("SDR", "HLG", "HDR10"), tpl.videoHdrFormat) { v ->
                                vm.updateBuilderTemplate { it.copy(videoHdrFormat = v) }
                            }
                            Text("HDR LUT 工作模式", style = MaterialTheme.typography.labelMedium)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                HdrLutMode.entries.forEach { mode ->
                                    GlassChip(text = mode.label, selected = tpl.hdrLutMode == mode, onClick = { vm.updateBuilderTemplate { it.copy(hdrLutMode = mode) } }, overGpuGlass = false)
                                }
                            }
                            SliderRow("高光保护", tpl.highlightProtection, 0f..1f, "${(tpl.highlightProtection * 100).roundToInt()}%") { v ->
                                vm.updateBuilderTemplate { it.copy(highlightProtection = v) }
                            }
                            SliderRow("阴影提亮", tpl.shadowLift, 0f..1f, "${(tpl.shadowLift * 100).roundToInt()}%") { v ->
                                vm.updateBuilderTemplate { it.copy(shadowLift = v) }
                            }
                            SliderRow("色调映射强度", tpl.toneMappingStrength, 0f..1f, "${(tpl.toneMappingStrength * 100).roundToInt()}%") { v ->
                                vm.updateBuilderTemplate { it.copy(toneMappingStrength = v) }
                            }
                        }
                    }
                }

                LookBuilderTab.CINEMATIC -> {
                    item {
                        BuilderCard("电影流程与监看") {
                            val shutterTarget = tpl.videoFps * 2
                            SwitchRow("锁定 180° 快门角度（1/${shutterTarget} 秒）", tpl.shutterAngleLock180) { v ->
                                vm.updateBuilderTemplate { it.copy(shutterAngleLock180 = v) }
                            }
                            if (tpl.shutterAngleLock180) {
                                Text(
                                    "强光下使用 1/${shutterTarget} 秒快门时，建议加装 ND8 至 ND32 减光镜，避免高光过曝。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            ChipRow("视频配置", listOf("REC709", "FLAT", "LOG"), tpl.cineProfile) { v ->
                                vm.updateBuilderTemplate { it.copy(cineProfile = v) }
                            }
                            SwitchRow(
                                label = if (tpl.bakeLutIntoVideo) "将 LUT 效果录入视频" else "仅预览调色，保留平坦或 Log 原片",
                                checked = tpl.bakeLutIntoVideo,
                            ) { v ->
                                vm.updateBuilderTemplate { it.copy(bakeLutIntoVideo = v) }
                            }
                            Text("黑边参考线", style = MaterialTheme.typography.labelMedium)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                LetterboxPreset.entries.forEach { lb ->
                                    GlassChip(text = lb.label, selected = tpl.letterbox == lb, onClick = { vm.updateBuilderTemplate { it.copy(letterbox = lb) } }, overGpuGlass = false)
                                }
                            }
                        }
                    }
                    item {
                        BuilderCard("胶片模拟与镜头特性") {
                            SliderRow("胶片颗粒", tpl.filmGrain, 0f..1f, "${(tpl.filmGrain * 100).roundToInt()}%") { v ->
                                vm.updateBuilderTemplate { it.copy(filmGrain = v) }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilmGrainSize.entries.forEach { sz ->
                                    GlassChip(text = sz.label, selected = tpl.filmGrainSize == sz, onClick = { vm.updateBuilderTemplate { it.copy(filmGrainSize = sz) } }, overGpuGlass = false)
                                }
                            }
                            SliderRow("高光红晕", tpl.halation, 0f..1f, "${(tpl.halation * 100).roundToInt()}%") { v -> vm.updateBuilderTemplate { it.copy(halation = v) } }
                            SliderRow("光晕 / 薄雾", tpl.bloom, 0f..1f, "${(tpl.bloom * 100).roundToInt()}%") { v -> vm.updateBuilderTemplate { it.copy(bloom = v) } }
                            SliderRow("画框抖动", tpl.gateWeave, 0f..1f, "${(tpl.gateWeave * 100).roundToInt()}%") { v -> vm.updateBuilderTemplate { it.copy(gateWeave = v) } }
                            SliderRow("暗角", tpl.vignette, 0f..1f, "${(tpl.vignette * 100).roundToInt()}%") { v -> vm.updateBuilderTemplate { it.copy(vignette = v) } }
                            SliderRow("色差", tpl.chromaticAberration, 0f..1f, "${(tpl.chromaticAberration * 100).roundToInt()}%") { v -> vm.updateBuilderTemplate { it.copy(chromaticAberration = v) } }
                            SliderRow("边缘柔化", tpl.edgeSoftness, 0f..1f, "${(tpl.edgeSoftness * 100).roundToInt()}%") { v -> vm.updateBuilderTemplate { it.copy(edgeSoftness = v) } }
                            SliderRow("人像散景", tpl.portraitBlur, 0f..1f, "${(tpl.portraitBlur * 100).roundToInt()}%") { v -> vm.updateBuilderTemplate { it.copy(portraitBlur = v) } }
                        }
                    }
                }
            }
        }
    }

    if (showSaveDialog) {
        var name by remember { mutableStateOf(if (tpl.isBuiltIn) "${tpl.name} 自定义" else tpl.name) }
        var category by remember { mutableStateOf(tpl.category) }
        var tags by remember { mutableStateOf(tpl.tags.joinToString(", ")) }
        var onLaunch by remember { mutableStateOf(tpl.applyOnLaunch) }
        var scope by remember { mutableStateOf(tpl.applyScope) }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("另存为模板") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("名称") }, singleLine = true)
                    OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("分类") }, singleLine = true)
                    OutlinedTextField(value = tags, onValueChange = { tags = it }, label = { Text("标签") }, singleLine = true)
                    SwitchRow("启动相机时应用", onLaunch) { onLaunch = it }
                    Text("设置范围", style = MaterialTheme.typography.labelMedium)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        TemplateApplyScope.entries.forEach { s ->
                            GlassChip(text = s.label, selected = scope == s, onClick = { scope = s }, overGpuGlass = false)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.saveBuilderAsTemplate(name, category, tags, onLaunch, scope)
                    showSaveDialog = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showSaveDialog = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun ScopeOverlayWidget(
    mode: ScopeMode,
    telemetry: LutThumbnailAndScopes.ScopeTelemetry,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.padding(4.dp)) {
        when (mode) {
            ScopeMode.HISTOGRAM -> {
                val maxVal = maxOf(telemetry.rHist.maxOrNull() ?: 1, telemetry.gHist.maxOrNull() ?: 1, telemetry.bHist.maxOrNull() ?: 1).coerceAtLeast(1).toFloat()
                fun drawCurve(bins: IntArray, col: Color) {
                    val path = Path()
                    val dx = size.width / (bins.size - 1)
                    bins.forEachIndexed { i, v ->
                        val x = i * dx
                        val y = size.height * (1f - (v / maxVal).coerceIn(0f, 1f))
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, col, style = Stroke(width = 1.6f))
                }
                drawCurve(telemetry.rHist, Color(0xFFFF5E57))
                drawCurve(telemetry.gHist, Color(0xFF4CD964))
                drawCurve(telemetry.bHist, Color(0xFF5AC8FA))
            }
            ScopeMode.WAVEFORM -> {
                val cols = 64; val rows = 32
                val cw = size.width / cols; val rh = size.height / rows
                for (r in 0 until rows) {
                    for (c in 0 until cols) {
                        val intensity = telemetry.waveform[r * cols + c]
                        if (intensity > 0.05f) {
                            drawRect(
                                color = Color(0xFF5AC8FA).copy(alpha = (intensity * 0.9f).coerceIn(0.1f, 0.95f)),
                                topLeft = Offset(c * cw, size.height - (r + 1) * rh),
                                size = Size(cw + 0.5f, rh + 0.5f),
                            )
                        }
                    }
                }
            }
            ScopeMode.VECTORSCOPE -> {
                val cx = size.width * 0.5f; val cy = size.height * 0.5f
                val rad = minOf(cx, cy) * 0.9f
                drawCircle(Color.White.copy(alpha = 0.22f), radius = rad, center = Offset(cx, cy), style = Stroke(1f))
                // Skin-tone I-line reference
                drawLine(Color(0xFFFFB703).copy(alpha = 0.45f), Offset(cx, cy), Offset(cx - rad * 0.35f, cy - rad * 0.85f), 1.2f)
                telemetry.vectorPoints.forEach { (cb, cr) ->
                    val px = cx + cb * rad * 1.8f
                    val py = cy - cr * rad * 1.8f
                    drawCircle(Color(0xFF64D2FF).copy(alpha = 0.7f), radius = 1.4f, center = Offset(px, py))
                }
            }
            ScopeMode.FALSE_COLOUR -> {
                val bands = listOf(Color(0xFF520D8C), Color(0xFF1440D9), Color(0xFF14A6D1), Color(0xFF737373), Color(0xFF26B838), Color(0xFFF294AD), Color(0xFFF5D629), Color(0xFFF0241F))
                val bw = size.width / bands.size
                bands.forEachIndexed { i, c ->
                    drawRect(c, topLeft = Offset(i * bw, size.height * 0.35f), size = Size(bw, size.height * 0.45f))
                }
            }
            ScopeMode.NONE -> Unit
        }
    }
}

@Composable
private fun BuilderCard(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .liquidGlass(RoundedCornerShape(20.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        content()
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, readout: String, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(readout, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        GlassSlider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range)
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        GlassSwitch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ChipRow(title: String, options: List<String>, selected: String, onSelect: (String) -> Unit) {
    Text(title, style = MaterialTheme.typography.labelMedium)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { opt ->
            GlassChip(text = opt.zhOption(), selected = selected == opt, onClick = { onSelect(opt) }, overGpuGlass = false)
        }
    }
}

internal fun String.zhOption(): String = when (this) {
    "OFF" -> "关闭"
    "AUTO" -> "自动"
    "ALWAYS" -> "始终开启"
    "FULL" -> "全分辨率"
    "STANDARD" -> "标准"
    "BALANCED" -> "均衡"
    "HIGH" -> "高"
    "MID" -> "中"
    "LOW" -> "低"
    "MASTER" -> "母带级"
    "GYRO_EIS" -> "陀螺仪防抖"
    "RAW_PLUS_JPEG" -> "RAW + JPEG"
    "RAW_DNG" -> "RAW（DNG）"
    "FLAT" -> "低对比度"
    else -> this
}
