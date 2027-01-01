package com.littlekenzy.lumencam.ui.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Lens
import androidx.compose.material.icons.rounded.Looks
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.littlekenzy.lumencam.designsystem.components.GlassChip
import com.littlekenzy.lumencam.designsystem.components.GlassPanel
import com.littlekenzy.lumencam.designsystem.glass.liquidGlass
import com.littlekenzy.lumencam.designsystem.glass.liquidTouchStretch
import com.littlekenzy.lumencam.designsystem.theme.ChengyingUi
import com.littlekenzy.lumencam.domain.model.CaptureMode
import com.littlekenzy.lumencam.domain.model.FlashMode
import com.littlekenzy.lumencam.domain.model.SuperResZoomMode
import com.littlekenzy.lumencam.domain.model.TimerMode

/**
 * 功能面板（图8）：底部弹出的玻璃面板，3 列网格圆钮 + 白标签。
 * 按钮顺序参照澄影 PanelRegistry，编辑模式依次点选两个按钮移动位置（存 settings.panelOrder）。
 * 液态相机特有功能放在「更多功能」副区。
 */

enum class QuickAction(
    val id: String,
    val label: String,
    val icon: ImageVector,
) {
    FILTERS("filters", "滤镜影调", Icons.Rounded.AutoAwesome),
    LUT("lut", "LUT", Icons.Rounded.Style),
    FLASH("flash", "闪光灯", Icons.Rounded.FlashOn),
    PALETTE("palette", "调色盘", Icons.Rounded.Palette),
    ASPECT("aspect", "比例", Icons.Rounded.Crop),
    TIMER("timer", "倒计时", Icons.Rounded.Timer),
    PANORAMA("panorama", "360° 全景", Icons.Rounded.Lens),
    DUAL_CAMERA("dual", "前后双摄", Icons.Rounded.Cameraswitch),
    SKIN("skin", "皮肤", Icons.Rounded.Looks),
    PRO("pro", "专业模式", Icons.Rounded.Tune),
    MOVIE("movie", "电影模式", Icons.Rounded.Movie),
    ;

    companion object {
        val DEFAULT_ORDER: List<QuickAction> = entries.toList()
        fun fromOrderString(s: String): List<QuickAction> {
            if (s.isBlank()) return DEFAULT_ORDER
            val map = entries.associateBy { it.id }
            val list = s.split(',').mapNotNull { map[it.trim()] }.distinct()
            // 追加新版本里新增的按钮，去重后仍按默认顺序补齐
            return list + DEFAULT_ORDER.filter { it !in list }
        }
    }
}

@Composable
fun QuickPanel(
    vm: CameraViewModel,
    state: CameraUiState,
    onOpenLutStudio: () -> Unit,
    onOpenCleanShot: () -> Unit,
    onOpenLiveToVideo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val ordered = remember(state.settings.panelOrder, state.settings.hiddenTools) {
        val hidden = state.settings.hiddenTools.split(',').toSet()
        QuickAction.fromOrderString(state.settings.panelOrder).filterNot { it.id in hidden }
    }
    val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 350 ||
        androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.2f
    val count = if (compact || state.settings.buttonSize > 60) 2 else 3
    var editing by remember { mutableStateOf(false) }
    var moveFrom by remember { mutableStateOf(-1) }
    var showLut by remember { mutableStateOf(false) }

    GlassPanel(
        modifier = modifier.fillMaxWidth(),
        glassKey = "quickpanel",
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
    ) {
        // A complete scrolling column keeps the last row and the extra actions
        // reachable even when the camera card occupies only 42% of the screen.
        // 关掉到边拉伸：拉伸只变形界面层，下面的 GL 玻璃不跟着变，看起来就是残影
        CompositionLocalProvider(LocalOverscrollFactory provides null) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .size(width = 40.dp, height = 4.dp)
                    .background(Color.White.copy(alpha = 0.35f), RoundedCornerShape(2.dp)),
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (!editing) "功能面板" else if (moveFrom < 0) "选择功能" else "选择位置",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (editing) ChengyingUi.Accent else Color.White,
                    modifier = Modifier.weight(1f),
                )
                GlassChip(
                    text = if (editing) "完成" else "编辑",
                    selected = editing,
                    onClick = {
                        editing = !editing
                        moveFrom = -1
                    },
                )
            }
            ordered.chunked(count).forEachIndexed { row, actions ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    actions.forEachIndexed { column, action ->
                        val index = row * count + column
                        key(action.id) {
                            QuickCell(
                                action = action,
                                state = state,
                                editing = editing,
                                marked = moveFrom == index,
                                modifier = Modifier.weight(1f),
                            ) {
                                when {
                                    !editing && action == QuickAction.LUT -> showLut = true
                                    !editing -> handleAction(context, vm, action, onOpenLutStudio, onOpenCleanShot, onOpenLiveToVideo)
                                    moveFrom < 0 -> moveFrom = index
                                    else -> {
                                        val from = moveFrom
                                        moveFrom = -1
                                        if (from != index && from in ordered.indices) {
                                            val updated = ordered.toMutableList()
                                            val item = updated.removeAt(from)
                                            updated.add(index, item)
                                            val indices = updated.iterator()
                                            val full = QuickAction.fromOrderString(state.settings.panelOrder)
                                                .map { if (it in ordered) indices.next() else it }
                                            vm.onUpdatePanelOrder(full.joinToString(",") { it.id })
                                        }
                                    }
                                }
                            }
                        }
                    }
                    repeat(count - actions.size) { Spacer(Modifier.weight(1f)) }
                }
            }

            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlassChip("LUT 工坊", state.activeCustomLutName != null, onOpenLutStudio)
                GlassChip("干净拍摄", state.mode == CaptureMode.CLEAN_SHOT, onOpenCleanShot)
                GlassChip("实况转视频", false, onOpenLiveToVideo)
                GlassChip("HDR", state.hdr, vm::onToggleHdr)
                GlassChip("RAW", state.settings.saveRawWithJpeg, { vm.onUpdateSetting { it.copy(saveRawWithJpeg = !it.saveRawWithJpeg) } })
                GlassChip(
                    "超分变焦",
                    state.settings.superResZoomMode != SuperResZoomMode.OFF,
                    vm::onToggleSuperResZoom,
                )
            }
        }
        }
    }
    if (showLut) LutQuickSheet(vm, state) { showLut = false }
}

@Composable
private fun QuickCell(
    action: QuickAction,
    state: CameraUiState,
    editing: Boolean,
    marked: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        val active = actionActive(action, state)
        Box(
            Modifier
                .widthIn(max = state.settings.buttonSize.dp)
                .fillMaxWidth()
                .aspectRatio(1f)
                .liquidTouchStretch(maxTranslateDp = 4.dp)
                .liquidGlass(CircleShape, overGpuGlass = true, rimWidth = 1.dp, glassKey = action.id)
                .then(if (editing) Modifier.border(1.dp, ChengyingUi.Accent.copy(alpha = 0.6f), CircleShape) else Modifier)
                .background(if (marked) ChengyingUi.Accent.copy(alpha = 0.28f) else Color.Transparent)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = action.label },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                action.icon,
                contentDescription = null,
                tint = when {
                    active || marked -> ChengyingUi.Accent
                    editing -> Color.White.copy(alpha = 0.75f)
                    else -> Color.White
                },
                modifier = Modifier.size(28.dp),
            )
        }
        Text(action.label, fontSize = 12.sp, color = Color.White.copy(alpha = 0.92f), maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

private fun actionActive(action: QuickAction, state: CameraUiState): Boolean = when (action) {
    QuickAction.FILTERS -> state.panel == CameraPanel.FILTERS
    QuickAction.LUT -> state.activeCustomLutName != null
    QuickAction.FLASH -> state.flash != FlashMode.OFF
    QuickAction.PALETTE -> state.panel == CameraPanel.ADJUST || state.panel == CameraPanel.CURVES
    QuickAction.ASPECT -> false
    QuickAction.TIMER -> state.timer != TimerMode.OFF
    QuickAction.PANORAMA -> false
    QuickAction.DUAL_CAMERA -> false
    QuickAction.SKIN -> false
    QuickAction.PRO -> state.mode == CaptureMode.PRO
    QuickAction.MOVIE -> false
}

private fun handleAction(
    context: android.content.Context,
    vm: CameraViewModel,
    action: QuickAction,
    onOpenLutStudio: () -> Unit,
    onOpenCleanShot: () -> Unit,
    onOpenLiveToVideo: () -> Unit,
) {
    when (action) {
        QuickAction.FILTERS -> vm.onTogglePanel(CameraPanel.FILTERS)
        QuickAction.LUT -> Unit // 快捷条由面板自己弹出
        QuickAction.FLASH -> vm.onCycleFlash()
        QuickAction.PALETTE -> vm.onTogglePanel(if (vm.state.value.panel == CameraPanel.ADJUST) CameraPanel.CURVES else CameraPanel.ADJUST)
        QuickAction.ASPECT -> vm.onCycleAspect()
        QuickAction.TIMER -> vm.onCycleTimer()
        QuickAction.PANORAMA, QuickAction.DUAL_CAMERA -> {
            if (vm.state.value.isRecording || vm.state.value.capturing) {
                android.widget.Toast.makeText(context, "请先结束当前拍摄", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                vm.onTogglePanel(CameraPanel.QUICK)
                vm.onStop {
                    val host = context as? android.app.Activity
                    if (host == null || (!host.isFinishing && !host.isDestroyed && host.hasWindowFocus())) {
                        val screen = if (action == QuickAction.PANORAMA) com.littlekenzy.lumencam.ui.panorama.PanoramaActivity::class.java else DualCaptureActivity::class.java
                        context.startActivity(android.content.Intent(context, screen))
                    } else if (!host.isFinishing && !host.isDestroyed) vm.onStart()
                }
            }
        }
        QuickAction.SKIN -> vm.onUnavailableFeature("皮肤")
        QuickAction.PRO -> vm.onModeSelected(CaptureMode.PRO)
        QuickAction.MOVIE -> vm.onUnavailableFeature("电影模式")
    }
}
