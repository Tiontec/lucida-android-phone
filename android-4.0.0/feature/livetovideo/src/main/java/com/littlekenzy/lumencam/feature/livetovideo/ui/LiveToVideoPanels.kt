package com.littlekenzy.lumencam.feature.livetovideo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.littlekenzy.lumencam.designsystem.components.GlassChip
import com.littlekenzy.lumencam.designsystem.components.LabeledSlider
import com.littlekenzy.lumencam.designsystem.glass.GlassSwitch
import com.littlekenzy.lumencam.designsystem.glass.liquidGlass
import com.littlekenzy.lumencam.designsystem.theme.LumenColors
import com.littlekenzy.lumencam.domain.model.FilterPreset
import com.littlekenzy.lumencam.domain.model.ToneCurve
import com.littlekenzy.lumencam.feature.livetovideo.domain.AspectPreset
import com.littlekenzy.lumencam.feature.livetovideo.domain.AudioMode
import com.littlekenzy.lumencam.feature.livetovideo.domain.BitrateMode
import com.littlekenzy.lumencam.feature.livetovideo.domain.BitratePreset
import com.littlekenzy.lumencam.feature.livetovideo.domain.ExportPhase
import com.littlekenzy.lumencam.feature.livetovideo.domain.FillMethod
import com.littlekenzy.lumencam.feature.livetovideo.domain.FillMode
import com.littlekenzy.lumencam.feature.livetovideo.domain.InterpolationMethod
import com.littlekenzy.lumencam.feature.livetovideo.domain.OutputResolution
import com.littlekenzy.lumencam.feature.livetovideo.domain.PlatformPreset
import com.littlekenzy.lumencam.feature.livetovideo.domain.SavedPreset
import com.littlekenzy.lumencam.feature.livetovideo.domain.StabilizationStrength
import com.littlekenzy.lumencam.feature.livetovideo.domain.TimelineSegment
import com.littlekenzy.lumencam.feature.livetovideo.domain.TimelineStrategy
import com.littlekenzy.lumencam.feature.livetovideo.domain.TransitionKind
import com.littlekenzy.lumencam.feature.livetovideo.domain.VideoCodecChoice
import com.littlekenzy.lumencam.feature.livetovideo.domain.WatermarkPosition
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun DurationPanel(
    state: LiveToVideoUiState,
    vm: LiveToVideoViewModel,
) {
    val haptics = LocalHapticFeedback.current
    var customInput by remember(state.settings.targetDurationSec) {
        mutableStateOf(String.format(Locale.US, "%.1f", state.settings.targetDurationSec))
    }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Live readout: "20.0 s · 6 Live Photos · ~3.3 s each"
        Text(
            text = state.plan?.readoutText ?: "按时长添加实况照片",
            color = LumenColors.Gold,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )

        // Preset durations: 5, 10, 15, 20, 30, 60 s
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(5.0, 10.0, 15.0, 20.0, 30.0, 60.0).forEach { sec ->
                GlassChip(
                    text = "${sec.toInt()} s",
                    selected = abs(state.settings.targetDurationSec - sec) < 0.05 && state.settings.durationLocked,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        vm.setTargetDuration(sec)
                    },
                    overGpuGlass = false,
                )
            }
        }

        // Custom glass slider + numeric input (1..300 s, 0.1 s steps)
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                LabeledSlider(
                    label = "目标时长",
                    value = state.settings.targetDurationSec.toFloat(),
                    onValueChange = { v ->
                        val snapped = kotlin.math.round(v * 10.0) / 10.0
                        if (abs(snapped - kotlin.math.round(snapped)) < 0.01) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        vm.setTargetDuration(snapped)
                    },
                    valueText = String.format(Locale.US, "%.1f s", state.settings.targetDurationSec),
                    range = 1f..300f,
                )
            }
            OutlinedTextField(
                value = customInput,
                onValueChange = { txt ->
                    customInput = txt
                    txt.toDoubleOrNull()?.let { if (it in 1.0..300.0) vm.setTargetDuration(it) }
                },
                label = { Text("秒", fontSize = 10.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.width(78.dp),
            )
        }

        // Platform presets (duration + aspect together)
        SectionLabel("平台预设")
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PlatformPreset.entries.forEach { preset ->
                GlassChip(
                    text = preset.label,
                    selected = abs(state.settings.targetDurationSec - preset.durationSec) < 0.05 &&
                        state.settings.aspectPreset == preset.aspect,
                    onClick = { vm.applyPlatformPreset(preset) },
                    overGpuGlass = false,
                )
            }
        }

        // Timeline strategy selector
        SectionLabel("时序策略")
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TimelineStrategy.entries.forEach { strat ->
                GlassChip(
                    text = strat.label,
                    selected = state.settings.strategy == strat,
                    onClick = { vm.updateSettings { it.copy(strategy = strat) } },
                    overGpuGlass = false,
                )
            }
        }
        Text(
            text = state.settings.strategy.description,
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 11.sp,
        )

        if (state.settings.strategy == TimelineStrategy.KEY_FRAME_FOCUS) {
            LabeledSlider(
                label = "关键帧停留",
                value = state.settings.keyFrameHoldSec.toFloat(),
                onValueChange = { v -> vm.updateSettings { it.copy(keyFrameHoldSec = v.toDouble()) } },
                valueText = String.format(Locale.US, "%.1f s", state.settings.keyFrameHoldSec),
                range = 0.3f..2.0f,
            )
        }

        // Fill methods when raw total < T
        SectionLabel("片段短于目标时长时")
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FillMethod.entries.forEach { method ->
                GlassChip(
                    text = method.label,
                    selected = method in state.settings.allowedFillMethods,
                    onClick = { vm.toggleFillMethod(method) },
                    overGpuGlass = false,
                )
            }
        }

        // Start / End still holds (0..3 s)
        LabeledSlider(
            label = "开头静帧停留",
            value = state.settings.startStillHoldSec.toFloat(),
            onValueChange = { v -> vm.updateSettings { it.copy(startStillHoldSec = (v * 10).roundToInt() / 10.0) } },
            valueText = String.format(Locale.US, "%.1f s", state.settings.startStillHoldSec),
            range = 0f..3f,
        )
        LabeledSlider(
            label = "结尾静帧停留",
            value = state.settings.endStillHoldSec.toFloat(),
            onValueChange = { v -> vm.updateSettings { it.copy(endStillHoldSec = (v * 10).roundToInt() / 10.0) } },
            valueText = String.format(Locale.US, "%.1f s", state.settings.endStillHoldSec),
            range = 0f..3f,
        )
    }
}

@Composable
internal fun ClipsPanel(
    state: LiveToVideoUiState,
    vm: LiveToVideoViewModel,
    onAddMoreClips: () -> Unit,
) {
    val seg = state.selectedSegmentIndex?.let { state.plan?.segments?.getOrNull(it) }
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassChip(text = "+ 添加片段", selected = true, onClick = onAddMoreClips, overGpuGlass = false)
            GlassChip(text = "按拍摄时间排序", selected = false, onClick = vm::sortByCaptureTime, overGpuGlass = false)
            GlassChip(
                text = if (state.recapBusy) "正在选择…" else "自动回顾",
                selected = false,
                onClick = { if (!state.recapBusy) vm.runAutoRecap(30) },
                overGpuGlass = false,
            )
        }

        if (seg == null) {
            Text(
                "点按时间线上的片段，即可调整速度、倒放、变速曲线、构图、滤镜和顺序。",
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 12.sp,
            )
            if (state.savedProjects.isNotEmpty()) {
                SectionLabel("最近项目")
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    state.savedProjects.take(6).forEach { proj ->
                        GlassChip(
                            text = proj.name,
                            selected = proj.id == state.projectId,
                            onClick = { vm.openSavedProject(proj) },
                            overGpuGlass = false,
                        )
                    }
                }
            }
        } else {
            PerClipOptions(seg = seg, totalCount = state.sources.size, vm = vm)
        }
    }
}

@Composable
private fun PerClipOptions(
    seg: TimelineSegment,
    totalCount: Int,
    vm: LiveToVideoViewModel,
) {
    val ov = seg.overrides
    SectionLabel("片段 ${seg.index + 1} · ${seg.source.format.label} · ${seg.label}")

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (seg.index > 0) {
            GlassChip("← 左移", false, { vm.moveClip(seg.index, seg.index - 1) }, overGpuGlass = false)
        }
        if (seg.index < totalCount - 1) {
            GlassChip("右移 →", false, { vm.moveClip(seg.index, seg.index + 1) }, overGpuGlass = false)
        }
        GlassChip("复制", false, { vm.duplicateClip(seg.index) }, overGpuGlass = false)
        GlassChip("移除", false, { vm.removeClip(seg.index) }, overGpuGlass = false)
    }

    // Manual duration trim slider (locks total T automatically!)
    LabeledSlider(
        label = "片段时长（锁定总时长）",
        value = seg.outputDurationSec.toFloat(),
        onValueChange = { v -> vm.trimSegmentManual(seg.index, v.toDouble()) },
        valueText = String.format(Locale.US, "%.1f s", seg.outputDurationSec),
        range = 0.5f..20f,
    )

    // Speed override 0.25x..4x
    LabeledSlider(
        label = "速度覆盖",
        value = ov.speedOverride ?: seg.speed,
        onValueChange = { v ->
            val snapped = (v * 20).roundToInt() / 20f
            vm.updateClipOverride(seg.source.id) { it.copy(speedOverride = snapped) }
        },
        valueText = String.format(Locale.US, "%.2f×", ov.speedOverride ?: seg.speed),
        range = 0.25f..4.0f,
        onReset = { vm.updateClipOverride(seg.source.id) { it.copy(speedOverride = null) } },
    )

    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        GlassChip(
            text = "倒放",
            selected = ov.reversed,
            onClick = { vm.updateClipOverride(seg.source.id) { it.copy(reversed = !it.reversed) } },
            overGpuGlass = false,
        )
        GlassChip(
            text = "关键帧渐变",
            selected = ov.speedRampAtKeyFrame,
            onClick = { vm.updateClipOverride(seg.source.id) { it.copy(speedRampAtKeyFrame = !it.speedRampAtKeyFrame) } },
            overGpuGlass = false,
        )
        GlassChip(
            text = if (ov.muted) "静音" else "开启音频",
            selected = ov.muted,
            onClick = { vm.updateClipOverride(seg.source.id) { it.copy(muted = !it.muted) } },
            overGpuGlass = false,
        )
    }

    // Framing pan X/Y for Crop mode
    LabeledSlider(
        label = "裁剪平移 X",
        value = ov.panX,
        onValueChange = { v -> vm.updateClipOverride(seg.source.id) { it.copy(panX = v) } },
        valueText = "${(ov.panX * 100).roundToInt()}%",
        range = -1f..1f,
        onReset = { vm.updateClipOverride(seg.source.id) { it.copy(panX = 0f) } },
    )
    LabeledSlider(
        label = "裁剪平移 Y",
        value = ov.panY,
        onValueChange = { v -> vm.updateClipOverride(seg.source.id) { it.copy(panY = v) } },
        valueText = "${(ov.panY * 100).roundToInt()}%",
        range = -1f..1f,
        onReset = { vm.updateClipOverride(seg.source.id) { it.copy(panY = 0f) } },
    )

    // Key frame timestamp slider
    if (!seg.source.stillOnlyFallback && seg.source.rawDurationUs > 0L) {
        val durSec = (seg.source.rawDurationUs / 1_000_000f).coerceAtLeast(0.5f)
        val curKeySec = ((ov.customKeyFrameUs ?: seg.source.keyFrameTimestampUs).coerceAtLeast(0L) / 1_000_000f)
            .coerceIn(0f, durSec)
        LabeledSlider(
            label = "关键帧位置",
            value = curKeySec,
            onValueChange = { v -> vm.updateClipOverride(seg.source.id) { it.copy(customKeyFrameUs = (v * 1_000_000L).toLong()) } },
            valueText = String.format(Locale.US, "%.2f s", curKeySec),
            range = 0f..durSec,
        )
    }
}

@Composable
internal fun QualityPanel(
    state: LiveToVideoUiState,
    vm: LiveToVideoViewModel,
) {
    val s = state.settings
    val caps = state.capabilities
    val sizeMb = state.estimatedSizeBytes / (1024.0 * 1024.0)
    var presetName by remember { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Live estimated file size & export time pill
        Text(
            text = String.format(
                Locale.US,
                "%d×%d · 每秒 %d 帧 · 约 %.1f MB · 预计 %.0f 秒",
                state.outputWidth,
                state.outputHeight,
                state.plan?.effectiveFps ?: s.fps,
                sizeMb,
                state.estimatedExportSec,
            ),
            color = LumenColors.Gold,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )

        // Resolution (hide 4K if unsupported)
        SectionLabel("分辨率")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutputResolution.entries.forEach { res ->
                val supported = when (res) {
                    OutputResolution.UHD_4K -> caps?.supports4k(s.codec) != false
                    OutputResolution.QHD_1440P -> caps?.supports1440p != false
                    else -> true
                }
                if (supported) {
                    GlassChip(res.label, s.resolution == res, { vm.updateSettings { it.copy(resolution = res) } }, overGpuGlass = false)
                }
            }
        }
        GlassSwitchRow("放大填满画面（Lanczos 算法）", s.upscaleToFill) { v -> vm.updateSettings { it.copy(upscaleToFill = v) } }

        // Frame rate (24, 25, 30, 50, 60, Match source)
        val supports60 = caps?.supports60Fps(s.resolution) != false
        SectionLabel("帧率 · ${caps?.resolvedInterpolationLabel(s.interpolation) ?: "Auto"}")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0 to "跟随原片", 24 to "24", 25 to "25", 30 to "30", 50 to "50", 60 to "60").forEach { (fpsVal, label) ->
                if (fpsVal < 50 || supports60) {
                    GlassChip(label, s.fps == fpsVal, { vm.updateSettings { it.copy(fps = fpsVal) } }, overGpuGlass = false)
                }
            }
        }
        if (!supports60) {
            Text(
                "设备编码器在 ${s.resolution.label} 下不支持每秒 60 帧",
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 11.sp,
            )
        }

        // Frame interpolation method
        SectionLabel("帧插值")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            InterpolationMethod.entries.forEach { m ->
                GlassChip(m.label, s.interpolation == m, { vm.updateSettings { it.copy(interpolation = m) } }, overGpuGlass = false)
            }
        }

        // Bitrate preset + custom + VBR/CBR
        SectionLabel("码率与画质")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BitratePreset.entries.forEach { bp ->
                GlassChip(bp.label, s.bitratePreset == bp, { vm.updateSettings { it.copy(bitratePreset = bp) } }, overGpuGlass = false)
            }
            BitrateMode.entries.forEach { bm ->
                GlassChip(bm.label, s.bitrateMode == bm, { vm.updateSettings { it.copy(bitrateMode = bm) } }, overGpuGlass = false)
            }
        }
        if (s.bitratePreset == BitratePreset.CUSTOM) {
            LabeledSlider(
                label = "自定义码率",
                value = s.customBitrateMbps,
                onValueChange = { v -> vm.updateSettings { it.copy(customBitrateMbps = v.roundToInt().toFloat()) } },
                valueText = "${s.customBitrateMbps.roundToInt()} Mbps",
                range = 1f..100f,
            )
        }

        // Codec & HDR
        SectionLabel("编码与色彩")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            VideoCodecChoice.entries.forEach { c ->
                val enabled = c == VideoCodecChoice.H264 || caps?.supportsHevcAny != false
                if (enabled) {
                    GlassChip(c.label, s.codec == c, { vm.updateSettings { it.copy(codec = c) } }, overGpuGlass = false)
                }
            }
            val allHdr = state.sources.isNotEmpty() && state.sources.all { it.isHdr }
            if (caps?.supportsHdrHlg == true && allHdr) {
                GlassChip("HDR (HLG)", s.outputHdr, { vm.updateSettings { it.copy(outputHdr = !it.outputHdr) } }, overGpuGlass = false)
            }
        }

        // Aspect ratio & Fill mode
        SectionLabel("画幅比例与构图")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AspectPreset.entries.forEach { ap ->
                GlassChip(ap.label, s.aspectPreset == ap, { vm.updateSettings { it.copy(aspectPreset = ap) } }, overGpuGlass = false)
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FillMode.entries.forEach { fm ->
                GlassChip(fm.label, s.fillMode == fm, { vm.updateSettings { it.copy(fillMode = fm) } }, overGpuGlass = false)
            }
        }
        GlassSwitchRow("自动将人脸放在画面中央", s.faceAwareCrop) { v -> vm.updateSettings { it.copy(faceAwareCrop = v) } }
        GlassSwitchRow("静帧推拉效果", s.kenBurnsOnHold) { v -> vm.updateSettings { it.copy(kenBurnsOnHold = v) } }

        // Transitions
        SectionLabel("转场")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TransitionKind.entries.forEach { tr ->
                GlassChip(tr.label, s.transition == tr, { vm.updateSettings { it.copy(transition = tr) } }, overGpuGlass = false)
            }
        }
        if (s.transition != TransitionKind.NONE) {
            LabeledSlider(
                label = "转场时长",
                value = s.transitionDurationSec.toFloat(),
                onValueChange = { v -> vm.updateSettings { it.copy(transitionDurationSec = (v * 10).roundToInt() / 10.0) } },
                valueText = String.format(Locale.US, "%.1f s", s.transitionDurationSec),
                range = 0.1f..1.0f,
            )
        }

        // Stabilization
        SectionLabel("视频防抖")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StabilizationStrength.entries.forEach { st ->
                GlassChip(st.label, s.stabilization == st, { vm.updateSettings { it.copy(stabilization = st) } }, overGpuGlass = false)
            }
        }

        // Extras: watermark & date overlay
        SectionLabel("叠加层与预设")
        GlassSwitchRow("澄影相机水印", s.watermarkEnabled) { v -> vm.updateSettings { it.copy(watermarkEnabled = v) } }
        if (s.watermarkEnabled) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WatermarkPosition.entries.forEach { pos ->
                    GlassChip(pos.label, s.watermarkPosition == pos, { vm.updateSettings { it.copy(watermarkPosition = pos) } }, overGpuGlass = false)
                }
            }
            LabeledSlider(
                label = "水印透明度",
                value = s.watermarkOpacity,
                onValueChange = { v -> vm.updateSettings { it.copy(watermarkOpacity = v) } },
                valueText = "${(s.watermarkOpacity * 100).roundToInt()}%",
                range = 0.2f..1.0f,
            )
        }
        GlassSwitchRow("拍摄日期时间叠加", s.dateOverlayEnabled) { v -> vm.updateSettings { it.copy(dateOverlayEnabled = v) } }

        // Save as Preset
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = presetName,
                onValueChange = { presetName = it },
                placeholder = { Text("预设名称，例如「竖屏 20 秒 60 帧」", fontSize = 11.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            GlassChip(
                text = "保存预设",
                selected = true,
                onClick = {
                    if (presetName.isNotBlank()) {
                        vm.saveCurrentAsPreset(presetName)
                        presetName = ""
                    }
                },
                overGpuGlass = false,
            )
        }
        if (state.presets.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                state.presets.forEach { p ->
                    GlassChip(p.name, false, { vm.applySavedPreset(p) }, overGpuGlass = false)
                }
            }
        }
    }
}

@Composable
internal fun LookPanel(
    state: LiveToVideoUiState,
    vm: LiveToVideoViewModel,
) {
    val s = state.settings
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        GlassSwitchRow("片段间色彩匹配", s.colorMatchEnabled) { v ->
            vm.updateSettings { it.copy(colorMatchEnabled = v) }
        }

        SectionLabel("澄影滤镜")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterPreset.BUILT_IN.forEach { f ->
                GlassChip(
                    text = f.displayName,
                    selected = s.globalFilterId == f.id,
                    onClick = { vm.updateSettings { it.copy(globalFilterId = f.id) } },
                    overGpuGlass = false,
                )
            }
        }
        if (s.globalFilterId != FilterPreset.ORIGINAL.id) {
            LabeledSlider(
                label = "滤镜强度",
                value = s.globalFilterIntensity,
                onValueChange = { v -> vm.updateSettings { it.copy(globalFilterIntensity = v) } },
                valueText = "${(s.globalFilterIntensity * 100).roundToInt()}%",
                range = 0f..1f,
            )
        }

        SectionLabel("色调曲线预设")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GlassChip("线性", s.globalToneCurve.isIdentity, { vm.updateSettings { it.copy(globalToneCurve = ToneCurve.IDENTITY) } }, overGpuGlass = false)
            GlassChip("电影感 S 曲线", s.globalToneCurve == ToneCurve.FILMIC, { vm.updateSettings { it.copy(globalToneCurve = ToneCurve.FILMIC) } }, overGpuGlass = false)
            GlassChip("夜间提亮", s.globalToneCurve == ToneCurve.NIGHT_LIFT, { vm.updateSettings { it.copy(globalToneCurve = ToneCurve.NIGHT_LIFT) } }, overGpuGlass = false)
        }

        LabeledSlider(
            label = "曝光",
            value = s.globalAdjustments.exposure,
            onValueChange = { v -> vm.updateSettings { it.copy(globalAdjustments = it.globalAdjustments.copy(exposure = v)) } },
            valueText = String.format(Locale.US, "%+.2f EV", s.globalAdjustments.exposure),
            range = -1.5f..1.5f,
            onReset = { vm.updateSettings { it.copy(globalAdjustments = it.globalAdjustments.copy(exposure = 0f)) } },
        )
        LabeledSlider(
            label = "对比度",
            value = s.globalAdjustments.contrast,
            onValueChange = { v -> vm.updateSettings { it.copy(globalAdjustments = it.globalAdjustments.copy(contrast = v)) } },
            valueText = "${(s.globalAdjustments.contrast * 100).roundToInt()}",
            range = -0.5f..0.5f,
            onReset = { vm.updateSettings { it.copy(globalAdjustments = it.globalAdjustments.copy(contrast = 0f)) } },
        )
        LabeledSlider(
            label = "色温",
            value = s.globalAdjustments.warmth,
            onValueChange = { v -> vm.updateSettings { it.copy(globalAdjustments = it.globalAdjustments.copy(warmth = v)) } },
            valueText = "${(s.globalAdjustments.warmth * 100).roundToInt()}",
            range = -1f..1f,
            onReset = { vm.updateSettings { it.copy(globalAdjustments = it.globalAdjustments.copy(warmth = 0f)) } },
        )
    }
}

@Composable
internal fun AudioPanel(
    state: LiveToVideoUiState,
    vm: LiveToVideoViewModel,
    onPickMusic: () -> Unit,
) {
    val s = state.settings
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SectionLabel("音频来源（48 kHz AAC，响度统一到 −16 LUFS）")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AudioMode.entries.forEach { m ->
                GlassChip(
                    text = m.label,
                    selected = s.audioMode == m,
                    onClick = {
                        if (m == AudioMode.MUSIC && s.music == null) onPickMusic()
                        else vm.updateSettings { it.copy(audioMode = m) }
                    },
                    overGpuGlass = false,
                )
            }
        }

        if (s.audioMode == AudioMode.MUSIC) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(s.music?.displayName ?: "未选择配乐", color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                GlassChip("选择音频", true, onPickMusic, overGpuGlass = false)
            }
            s.music?.let { m ->
                LabeledSlider(
                    label = "音乐音量",
                    value = m.volume,
                    onValueChange = { v -> vm.updateSettings { it.copy(music = m.copy(volume = v)) } },
                    valueText = "${(m.volume * 100).roundToInt()}%",
                    range = 0.1f..1.2f,
                )
                LabeledSlider(
                    label = "淡入 / 淡出",
                    value = m.fadeInSec,
                    onValueChange = { v -> vm.updateSettings { it.copy(music = m.copy(fadeInSec = v, fadeOutSec = v)) } },
                    valueText = String.format(Locale.US, "%.1f s", m.fadeInSec),
                    range = 0f..3f,
                )
                GlassSwitchRow("有背景音乐时自动降低原声", m.duckOriginalAudio) { v ->
                    vm.updateSettings { it.copy(music = m.copy(duckOriginalAudio = v)) }
                }
                GlassSwitchRow("按音乐节拍剪辑（${m.detectedBeatsSec.size} 个节拍）", m.snapToBeat) { v ->
                    vm.updateSettings { it.copy(music = m.copy(snapToBeat = v)) }
                }
            }
        }

        if (s.audioMode != AudioMode.MUTE) {
            SectionLabel("AAC 码率")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(128, 192, 256, 320).forEach { kbps ->
                    GlassChip("$kbps kbps", s.audioBitrateKbps == kbps, { vm.updateSettings { it.copy(audioBitrateKbps = kbps) } }, overGpuGlass = false)
                }
            }
        }
    }
}

@Composable
internal fun ExportPanel(
    state: LiveToVideoUiState,
    vm: LiveToVideoViewModel,
    onShareUri: (String) -> Unit,
) {
    val s = state.settings
    val exp = state.exportState
    val plan = state.plan
    val caps = state.capabilities
    val sizeMb = state.estimatedSizeBytes / (1024.0 * 1024.0)
    val bitrateMbps = s.resolveBitrateBps(state.outputWidth, state.outputHeight, plan?.effectiveFps ?: 30) / 1_000_000f
    var selectedBatchIds by remember { mutableStateOf(setOf<String>()) }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Summary card
        Column(
            Modifier
                .fillMaxWidth()
                .liquidGlass(RoundedCornerShape(16.dp), overGpuGlass = false)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("导出摘要", color = LumenColors.Gold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(
                String.format(
                    Locale.US,
                    "%.1f s · %dx%d · %d fps · %s · %.1f Mbps · ~%.1f MB",
                    plan?.actualDurationSec ?: s.targetDurationSec,
                    state.outputWidth,
                    state.outputHeight,
                    plan?.effectiveFps ?: s.fps,
                    s.codec.label,
                    bitrateMbps,
                    sizeMb,
                ),
                color = Color.White,
                fontSize = 12.sp,
            )
            Text(
                "补帧方式：${caps?.resolvedInterpolationLabel(s.interpolation) ?: "Auto"} · 支持快速播放的 MP4",
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 11.sp,
            )
            if (caps?.isSoftwareOnly(s.codec) == true) {
                Text(
                    "此设备将使用软件编码，导出时间较长。",
                    color = Color(0xFFFFB74D),
                    fontSize = 11.sp,
                )
            }
        }

        state.storageWarning?.let { warn ->
            Text(warn, color = Color(0xFFFF6B6B), fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }

        when (exp.phase) {
            ExportPhase.RENDERING, ExportPhase.PARSING, ExportPhase.ANALYZING,
            ExportPhase.PLANNING, ExportPhase.AUDIO, ExportPhase.MUXING,
            ExportPhase.VERIFYING, ExportPhase.SAVING, ExportPhase.PAUSED,
            -> {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(54.dp)) {
                        CircularProgressIndicator(
                            progress = { exp.progress.coerceIn(0f, 1f) },
                            color = LumenColors.Gold,
                            trackColor = Color.White.copy(alpha = 0.15f),
                            modifier = Modifier.size(54.dp),
                        )
                        Text("${(exp.progress * 100).roundToInt()}%", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(exp.phase.label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        val etaText = exp.etaSeconds?.let { "预计还需 ${it} 秒" } ?: "正在估算剩余时间…"
                        val segText = if (exp.totalSegments > 0) " · 片段 ${exp.currentSegment}/${exp.totalSegments}" else ""
                        Text("$etaText$segText", color = Color.White.copy(alpha = 0.72f), fontSize = 11.sp)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassChip(
                        text = if (exp.phase == ExportPhase.PAUSED) "继续" else "暂停",
                        selected = false,
                        onClick = vm::pauseOrResumeExport,
                        overGpuGlass = false,
                        modifier = Modifier.weight(1f),
                    )
                    GlassChip(
                        text = "取消",
                        selected = false,
                        onClick = vm::cancelExport,
                        overGpuGlass = false,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            ExportPhase.COMPLETED -> {
                val sum = exp.summary
                if (sum != null) {
                    Text(
                        String.format(
                            Locale.US,
                            "已保存到 Movies/LumenCam · 时长 %.1f 秒 · %.1f MB · 导出耗时 %.1f 秒 · 峰值内存 %d MB · %s",
                            sum.durationSec,
                            sum.fileSizeBytes / (1024.0 * 1024.0),
                            sum.elapsedMs / 1000.0,
                            sum.peakMemoryMb,
                            sum.interpolationUsed,
                        ),
                        color = Color(0xFF69F0AE),
                        fontSize = 12.sp,
                    )
                    sum.notes.forEach { n ->
                        Text("• $n", color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassChip(
                            text = "分享视频",
                            selected = true,
                            onClick = { onShareUri(sum.outputUri) },
                            overGpuGlass = false,
                            modifier = Modifier.weight(1f),
                        )
                        val altAspect = if (s.aspectPreset == AspectPreset.RATIO_9_16) AspectPreset.RATIO_16_9 else AspectPreset.RATIO_9_16
                        GlassChip(
                            text = "导出 ${altAspect.label}",
                            selected = false,
                            onClick = { vm.prepareExportAnotherVersion(altAspect) },
                            overGpuGlass = false,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            else -> {
                exp.error?.let { err ->
                    Text(err, color = Color(0xFFFF6B6B), fontSize = 12.sp)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassChip(
                        text = "导出视频",
                        selected = true,
                        onClick = { vm.startExport(inBackground = false) },
                        overGpuGlass = false,
                        modifier = Modifier.weight(1.3f),
                    )
                    if (s.backgroundExport) {
                        GlassChip(
                            text = "后台导出",
                            selected = false,
                            onClick = { vm.startExport(inBackground = true) },
                            overGpuGlass = false,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // Batch export presets (e.g. 20 s Reels + 60 s Shorts together)
                if (state.presets.isNotEmpty()) {
                    SectionLabel("批量导出预设")
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.presets.forEach { p ->
                            val picked = p.id in selectedBatchIds
                            GlassChip(
                                text = p.name,
                                selected = picked,
                                onClick = {
                                    selectedBatchIds = if (picked) selectedBatchIds - p.id else selectedBatchIds + p.id
                                },
                                overGpuGlass = false,
                            )
                        }
                    }
                    if (selectedBatchIds.isNotEmpty()) {
                        GlassChip(
                            text = "将 ${selectedBatchIds.size} 个预设加入后台导出队列",
                            selected = true,
                            onClick = {
                                val chosen = state.presets.filter { it.id in selectedBatchIds }
                                vm.exportBatchPresets(chosen)
                                selectedBatchIds = emptySet()
                            },
                            overGpuGlass = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.8f),
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun GlassSwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .semantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
        GlassSwitch(checked = checked, onCheckedChange = onChange)
    }
}
