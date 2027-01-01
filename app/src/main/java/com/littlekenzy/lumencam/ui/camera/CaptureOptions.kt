package com.littlekenzy.lumencam.ui.camera

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.littlekenzy.lumencam.designsystem.glass.*
import com.littlekenzy.lumencam.domain.camera.CameraSessionState
import com.littlekenzy.lumencam.domain.model.*

@Composable
internal fun CaptureOptions(state: CameraUiState, vm: CameraViewModel, top: Dp, bottom: Dp, close: () -> Unit) {
    BackHandler(onBack = close)
    val settings = state.settings
    val caps = state.caps
    val raw = vm.canSelectRaw(state)
    val ready = state.session as? CameraSessionState.Ready
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().clickable(
            interactionSource = remember { MutableInteractionSource() }, indication = null,
            onClickLabel = "收起拍摄参数", onClick = close))
        GlassArea(Zone.TL) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, top = top + 56.dp, bottom = bottom + 8.dp)
                .widthIn(max = 390.dp).fillMaxWidth()
                .liquidGlass(RoundedCornerShape(24.dp), overGpuGlass = true, layerOffset = 6)
                .background(Color.Black.copy(alpha = 0.38f))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                OptionsRow("分辨率", VideoResolution.entries.toList(), settings.videoResolution, { it.label },
                    { r -> caps?.maxPreviewSize?.let { it.longEdge >= r.longEdge && it.shortEdge >= r.shortEdge } ?: true }
                ) { r -> vm.updateSpec { it.copy(videoResolution = r) } }
                OptionsRow("帧率", listOf(24,30,60), settings.videoFps, { it.toString() },
                    { fps -> supportsFrameRate(caps, fps) }
                ) { fps -> vm.updateSpec { it.copy(videoFps = fps) } }
                OptionsRow("照片格式", listOf(false,true), settings.saveRawWithJpeg,
                    { if (it) "RAW+JPEG" else "JPEG" }, { !it || raw }
                ) { enable -> vm.updateSpec { it.copy(saveRawWithJpeg = enable) } }
                OptionsRow("画质", listOf(85,95,100), settings.jpegQuality,
                    { when(it) { 85 -> "标准"; 95 -> "高清"; else -> "极佳" } }
                ) { quality -> vm.updateSpec { it.copy(jpegQuality = quality) } }
                OptionsRow("HDR", listOf(false, true), state.hdr, { if (it) "开" else "关" }) { vm.onToggleHdr() }
                Text("开启后：照片和夜景存为 Ultra HDR（Android 14 起）；录像用 10 位 HLG，滤镜不写入成片。",
                    color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, lineHeight = 17.sp)
                OptionsRow("画幅", listOf(AspectRatioMode.RATIO_16_9, AspectRatioMode.RATIO_4_3,
                    AspectRatioMode.RATIO_1_1, AspectRatioMode.FULL), state.aspect, { it.label }
                ) { aspect -> vm.updateSpec { it.copy(aspectRatio = aspect) } }
                val videoHint = when {
                    state.mode != CaptureMode.VIDEO -> "分辨率和帧率用于普通录像。"
                    ready == null -> "正在应用录像设置…"
                    else -> "当前预览 ${ready.previewWidth}×${ready.previewHeight} · 目标 ${ready.maxFps} 帧/秒。"
                }
                Text(videoHint + if (raw) " RAW 仅在专业模式下保存。" else " 此镜头不支持 RAW。",
                    color = Color.White.copy(alpha = 0.86f),fontSize = 12.sp,lineHeight = 17.sp)
            }
        }
    }
}

@Composable
private fun <T> OptionsRow(label: String, options: List<T>, current: T, title: (T) -> String,
                           available: (T) -> Boolean = { true }, onPick: (T) -> Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
        Text(label,Modifier.width(68.dp),color = Color.White,fontSize = 14.sp)
        Row(Modifier.weight(1f).liquidGlass(RoundedCornerShape(22.dp),overGpuGlass = true,layerOffset = 7)
            .background(Color.Black.copy(alpha = .32f)).padding(3.dp)) {
            options.forEach { option ->
                val active = option == current
                val enabled = available(option)
                Box(Modifier.weight(1f).heightIn(min = 38.dp)
                    .background(if (active) Color.White.copy(alpha = .28f) else Color.Transparent,RoundedCornerShape(20.dp))
                    .semantics { selected = active }
                    .clickable(enabled = enabled,role = Role.RadioButton) { if (!active) onPick(option) },
                    contentAlignment = Alignment.Center) {
                    Text(title(option),color = Color.White.copy(alpha = if (!enabled) .36f else if (active) 1f else .79f),
                        fontSize = 13.sp,fontWeight = if(active) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}
