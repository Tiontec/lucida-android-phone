package com.littlekenzy.lumencam.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.littlekenzy.lumencam.domain.model.AppSettings
import com.littlekenzy.lumencam.ui.camera.QuickAction

@Composable
private fun ChoiceStrip(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

@Composable
internal fun CapturePreferences(s: AppSettings, vm: SettingsViewModel) {
    SettingsGroupHeader("性能与画质")
    SettingsGroupCard {
        val modes = listOf("fast" to "极致性能", "balanced" to "均衡", "quality" to "极致质感", "custom" to "自定义")
        SettingsRow("性能模式", when (s.performanceMode) {
            "fast" -> "降低预览负载，简化玻璃和面板动画。保留照片输出分辨率。"
            "quality" -> "开启高质量着色和折射，可能增加发热与耗电。"
            "custom" -> "独立调整预览分辨率、着色和折射。"
            else -> "按设备能力自动分配预览与特效资源。"
        })
        ChoiceStrip {
            modes.forEach { (id, label) ->
                SegChip(label, s.performanceMode == id) { vm.update { it.copy(performanceMode = id) } }
            }
        }
        if (s.performanceMode == "custom") {
            SettingsRow("拍照预览长边", "实际分辨率取决于镜头。录像沿用所选规格。")
            ChoiceStrip {
                listOf(960,1280,1920).forEach { px ->
                    SegChip("$px 像素", s.previewLimit == px) { vm.update { it.copy(previewLimit = px) } }
                }
            }
            SettingsToggleRow(title = "高质量着色", subtitle = "启用复杂滤镜与颗粒效果", checked = s.renderDetail,
                onChange = { v -> vm.update { it.copy(renderDetail = v) } })
            SettingsToggleRow(title = "玻璃折射", subtitle = "取景器边缘折射与色散", checked = s.renderRefraction,
                onChange = { v -> vm.update { it.copy(renderRefraction = v) } })
        }
        SettingsToggleRow(title = "自适应玻璃", subtitle = "只在明亮背景下加深取景控件的衬底", checked = s.adaptiveGlass,
            onChange = { v -> vm.update { it.copy(adaptiveGlass = v) } })
        SettingsToggleRow(title = "照片增强", subtitle = "柔化高光、提亮暗部并按纹理锐化，夜景增加保边降噪。保留原始 RAW。", checked = s.enhancePhotos,
            onChange = { v -> vm.update { it.copy(enhancePhotos = v) } })
    }
    SettingsGroupHeader("拍摄界面")
    SettingsGroupCard {
        SettingsRow("面板按钮大小", "在功能面板点「编辑」，再依次点两个按钮调整位置。")
        ChoiceStrip {
            listOf(44 to "紧凑", 56 to "标准", 68 to "大号").forEach { (size, label) ->
                SegChip(label, s.buttonSize == size) { vm.update { it.copy(buttonSize = size) } }
            }
        }
        SettingsToggleRow(title = "左手操作", subtitle = "把面板里的快门、翻转和重置移到左侧", checked = s.controlsLeft,
            onChange = { v -> vm.update { it.copy(controlsLeft = v) } })
        var editing by rememberSaveable { mutableStateOf(false) }
        ChoiceStrip {
            SegChip(if (editing) "完成" else "显示或隐藏按钮", editing) { editing = !editing }
            SegChip("恢复默认布局", false) {
                vm.update { it.copy(controlsLeft = false, buttonSize = 56, hiddenTools = "", panelOrder = "") }
            }
        }
        if (editing) {
            QuickAction.fromOrderString(s.panelOrder).forEach { action ->
                SettingsToggleRow(title = action.label, subtitle = null,
                    checked = action.id !in s.hiddenTools.split(','), onChange = { show ->
                        vm.update { pref ->
                            val hidden = pref.hiddenTools.split(',').filter { it.isNotBlank() }.toMutableSet()
                            if (show) hidden.remove(action.id) else hidden.add(action.id)
                            pref.copy(hiddenTools = hidden.joinToString(","))
                        }
                    })
            }
        }
    }
}
