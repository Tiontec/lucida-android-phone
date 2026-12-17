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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.littlekenzy.lumencam.designsystem.components.GlassChip
import com.littlekenzy.lumencam.designsystem.components.GlassPanel
import com.littlekenzy.lumencam.designsystem.components.Histogram
import com.littlekenzy.lumencam.designsystem.components.LabeledSlider
import com.littlekenzy.lumencam.designsystem.glass.liquidGlass
import com.littlekenzy.lumencam.designsystem.theme.LocalGlassStyle
import com.littlekenzy.lumencam.designsystem.theme.LumenColors
import com.littlekenzy.lumencam.domain.camera.ExposureInfo
import com.littlekenzy.lumencam.domain.model.CameraCapabilities
import com.littlekenzy.lumencam.domain.model.FilterCategory
import com.littlekenzy.lumencam.domain.model.FilterPreset
import com.littlekenzy.lumencam.domain.model.LookAdjustments
import com.littlekenzy.lumencam.domain.model.LookState
import com.littlekenzy.lumencam.domain.model.ManualSettings
import com.littlekenzy.lumencam.domain.model.ToneCurve
import com.littlekenzy.lumencam.feature.lutstudio.domain.LookTemplate
import com.littlekenzy.lumencam.feature.lutstudio.domain.StoredLutItem
import com.littlekenzy.lumencam.ui.components.PhotographicStylePad
import com.littlekenzy.lumencam.ui.components.ToneCurveEditor
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * iPhone 16/17 Pro-style Photographic Styles & Color Grade panel (shared by Photo & Video):
 *  - Category toggle (Pro Styles / Film & Creative)
 *  - Colour-swatched LUT strip (Amber, Rose Gold, Vibrant, Luminous, Dramatic, Pro Cine, ...)
 *  - Interactive 2D Tone × Color Control Pad
 *  - Palette intensity slider
 */
@Composable
fun FilterPanel(
    look: LookState,
    onFilter: (FilterPreset) -> Unit,
    onIntensity: (Float) -> Unit,
    onStylePad: (tone: Float, color: Float) -> Unit,
    mostUsedTemplates: List<LookTemplate> = emptyList(),
    studioTemplates: List<LookTemplate> = emptyList(),
    importedLuts: List<StoredLutItem> = emptyList(),
    smartSuggestions: List<LookTemplate> = emptyList(),
    activeCustomLutName: String? = null,
    onApplyTemplate: (LookTemplate) -> Unit = {},
    onApplyLut: (StoredLutItem) -> Unit = {},
    onOpenLutStudio: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var selectedTab by remember { mutableStateOf("PRO_STYLE") } // PRO_STYLE, CREATIVE, MOST_USED, TEMPLATES, LUTS
    val presets = remember(selectedTab) {
        when (selectedTab) {
            "CREATIVE" -> FilterPreset.byCategory(FilterCategory.CREATIVE)
            else -> FilterPreset.byCategory(FilterCategory.PRO_STYLE)
        }
    }

    GlassPanel(modifier = modifier, glassKey = "panel", contentPadding = PaddingValues(12.dp)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Smart scene suggestions strip (Section 7)
            if (smartSuggestions.isNotEmpty()) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("推荐：", style = MaterialTheme.typography.labelSmall, color = LumenColors.Gold)
                    smartSuggestions.forEach { tpl ->
                        GlassChip(
                            text = tpl.name,
                            selected = false,
                            onClick = { onApplyTemplate(tpl) },
                            contentDescription = "推荐模板 ${tpl.name}",
                        )
                    }
                }
            }

            // Filter & LUT Studio group tabs
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                GlassChip("专业风格", selectedTab == "PRO_STYLE", { selectedTab = "PRO_STYLE" })
                GlassChip("胶片", selectedTab == "CREATIVE", { selectedTab = "CREATIVE" })
                GlassChip("常用", selectedTab == "MOST_USED", { selectedTab = "MOST_USED" })
                GlassChip("模板", selectedTab == "TEMPLATES", { selectedTab = "TEMPLATES" })
                GlassChip("已导入 LUT（${importedLuts.size}）", selectedTab == "LUTS", { selectedTab = "LUTS" })
                GlassChip("LUT 创意工坊", false, onOpenLutStudio, contentDescription = "打开 LUT 创意工坊")
            }

            when (selectedTab) {
                "MOST_USED" -> {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        mostUsedTemplates.forEach { tpl ->
                            GlassChip(
                                text = tpl.name,
                                selected = activeCustomLutName == tpl.name,
                                onClick = { onApplyTemplate(tpl) },
                                contentDescription = "常用 ${tpl.name}",
                            )
                        }
                    }
                }
                "TEMPLATES" -> {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        studioTemplates.forEach { tpl ->
                            GlassChip(
                                text = tpl.name,
                                selected = activeCustomLutName == tpl.name,
                                onClick = { onApplyTemplate(tpl) },
                                contentDescription = "模板 ${tpl.name}",
                            )
                        }
                    }
                }
                "LUTS" -> {
                    if (importedLuts.isEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("还没有导入的 LUT。", style = MaterialTheme.typography.bodySmall, color = LocalGlassStyle.current.contentMuted)
                            GlassChip("导入 / 社区", true, onOpenLutStudio)
                        }
                    } else {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            importedLuts.forEach { lut ->
                                GlassChip(
                                    text = lut.title,
                                    selected = activeCustomLutName == lut.title,
                                    onClick = { onApplyLut(lut) },
                                    contentDescription = "LUT ${lut.title}",
                                )
                            }
                        }
                    }
                }
                else -> {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        presets.forEach { f ->
                            StyleSwatchChip(
                                preset = f,
                                selected = f.id == look.filter.id && activeCustomLutName == null,
                                onClick = { onFilter(f) },
                            )
                        }
                    }
                }
            }
            PhotographicStylePad(
                tone = look.adjustments.styleTone,
                color = look.adjustments.styleColor,
                accentColor = Color(look.filter.swatchArgb),
                onChange = onStylePad,
            )
            if (look.filter.lutAsset != null || activeCustomLutName != null) {
                LabeledSlider(
                    label = activeCustomLutName ?: "调色盘",
                    value = look.filterIntensity,
                    onValueChange = onIntensity,
                    valueText = "${(look.filterIntensity * 100).roundToInt()}%",
                    range = 0f..1f,
                    onReset = { onIntensity(1f) },
                )
            }
        }
    }
}

@Composable
fun StyleSwatchChip(
    preset: FilterPreset,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalGlassStyle.current
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier
            .liquidGlass(shape, overGpuGlass = true)
            .background(if (selected) LumenColors.Gold.copy(alpha = 0.24f) else Color.Transparent)
            .then(if (selected) Modifier.border(1.2.dp, LumenColors.Gold, shape) else Modifier)
            .semantics {
                contentDescription = "风格 ${preset.displayName}"
                this.selected = selected
            }
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(Color(preset.swatchArgb))
                .border(0.8.dp, Color.White.copy(alpha = 0.6f), CircleShape),
        )
        Text(
            text = preset.displayName,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) LumenColors.Gold else style.content,
        )
    }
}

/** Pro colour-grading adjustments evaluated on the GPU for both Photo & Video. */
@Composable
fun AdjustPanel(
    look: LookState,
    heavyAvailable: Boolean,
    onAdjust: (LookAdjustments) -> Unit,
    onReset: () -> Unit,
    portraitStrength: Float?,
    onPortraitStrength: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val a = look.adjustments
    GlassPanel(modifier = modifier, glassKey = "panel", contentPadding = PaddingValues(14.dp)) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("调色", style = MaterialTheme.typography.titleSmall, color = LocalGlassStyle.current.content)
                GlassChip("iPhone Pro", false, { onAdjust(LookAdjustments.IPHONE_PRO) }, contentDescription = "应用 iPhone Pro 调色预设")
                GlassChip("专业视频", false, { onAdjust(LookAdjustments.PRO_VIDEO) }, contentDescription = "应用专业视频电影预设")
                GlassChip("重置", false, onReset)
            }
            if (portraitStrength != null) {
                LabeledSlider("背景虚化", portraitStrength, onPortraitStrength, "${(portraitStrength * 100).roundToInt()}%", range = 0f..1f)
            }
            LabeledSlider("曝光", a.exposure, { onAdjust(a.copy(exposure = it)) }, signed(a.exposure, " EV"), range = -2f..2f, onReset = { onAdjust(a.copy(exposure = 0f)) })
            LabeledSlider("高光", a.highlights, { onAdjust(a.copy(highlights = it)) }, pct(a.highlights), onReset = { onAdjust(a.copy(highlights = 0f)) })
            LabeledSlider("阴影", a.shadows, { onAdjust(a.copy(shadows = it)) }, pct(a.shadows), onReset = { onAdjust(a.copy(shadows = 0f)) })
            LabeledSlider("对比度", a.contrast, { onAdjust(a.copy(contrast = it)) }, pct(a.contrast), onReset = { onAdjust(a.copy(contrast = 0f)) })
            LabeledSlider("自然饱和度", a.vibrance, { onAdjust(a.copy(vibrance = it)) }, pct(a.vibrance), onReset = { onAdjust(a.copy(vibrance = 0f)) })
            LabeledSlider("饱和度", a.saturation, { onAdjust(a.copy(saturation = it)) }, pct(a.saturation), onReset = { onAdjust(a.copy(saturation = 0f)) })
            LabeledSlider("色温", a.warmth, { onAdjust(a.copy(warmth = it)) }, pct(a.warmth), onReset = { onAdjust(a.copy(warmth = 0f)) })
            LabeledSlider("色调", a.tint, { onAdjust(a.copy(tint = it)) }, pct(a.tint), onReset = { onAdjust(a.copy(tint = 0f)) })
            LabeledSlider("阴影色调", a.shadowTint, { onAdjust(a.copy(shadowTint = it)) }, tintLabel(a.shadowTint, "青绿", "琥珀"), onReset = { onAdjust(a.copy(shadowTint = 0f)) })
            LabeledSlider("高光色调", a.highlightTint, { onAdjust(a.copy(highlightTint = it)) }, tintLabel(a.highlightTint, "冷色", "金色"), onReset = { onAdjust(a.copy(highlightTint = 0f)) })
            LabeledSlider("褪色", a.fade, { onAdjust(a.copy(fade = it)) }, pct(a.fade), range = 0f..1f, onReset = { onAdjust(a.copy(fade = 0f)) })
            LabeledSlider("暗角", a.vignette, { onAdjust(a.copy(vignette = it)) }, pct(a.vignette), range = 0f..1f, onReset = { onAdjust(a.copy(vignette = 0f)) })
            LabeledSlider("锐化", a.sharpen, { onAdjust(a.copy(sharpen = it)) }, pct(a.sharpen), range = 0f..1f, onReset = { onAdjust(a.copy(sharpen = 0f)) })
            if (heavyAvailable) {
                LabeledSlider("颗粒", a.grain, { onAdjust(a.copy(grain = it)) }, pct(a.grain), range = 0f..1f, onReset = { onAdjust(a.copy(grain = 0f)) })
            } else {
                Text(
                    "当前画质档位已关闭胶片颗粒，以保持预览流畅。",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalGlassStyle.current.contentMuted,
                )
            }
        }
    }
}

@Composable
fun CurvesPanel(curve: ToneCurve, onCurve: (ToneCurve) -> Unit, modifier: Modifier = Modifier) {
    GlassPanel(modifier = modifier, glassKey = "panel", contentPadding = PaddingValues(14.dp)) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("色调曲线", style = MaterialTheme.typography.titleSmall, color = LocalGlassStyle.current.content)
                GlassChip("电影感", false, { onCurve(ToneCurve.FILMIC) })
                GlassChip("线性", false, { onCurve(ToneCurve.IDENTITY) })
            }
            ToneCurveEditor(curve, onCurve)
        }
    }
}

/**
 * Pro (manual) controls. Each control is shown only if the active camera supports it;
 * "自动" chips return a parameter to automatic.
 */
@Composable
fun ProPanel(
    caps: CameraCapabilities?,
    manual: ManualSettings,
    exposure: ExposureInfo?,
    histogram: IntArray?,
    peaking: Boolean,
    zebra: Boolean,
    histogramOn: Boolean,
    rawEnabled: Boolean,
    rawAvailable: Boolean,
    backendLabel: String,
    onManual: (ManualSettings) -> Unit,
    onAssist: (peaking: Boolean?, zebra: Boolean?, histogram: Boolean?) -> Unit,
    onToggleRaw: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalGlassStyle.current
    GlassPanel(modifier = modifier, glassKey = "panel", contentPadding = PaddingValues(14.dp)) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val iso = exposure?.iso?.let { "ISO $it" } ?: "ISO –"
                val sh = exposure?.exposureTimeNs?.let { ManualSettings.formatShutter(it) } ?: "–"
                Text("$iso · $sh", style = MaterialTheme.typography.labelMedium, color = style.content)
                Spacer(Modifier.weight(1f))
                Text(backendLabel, style = MaterialTheme.typography.labelSmall, color = style.contentMuted)
            }
            if (histogramOn && histogram != null) {
                Histogram(histogram, Modifier.fillMaxWidth().height(44.dp).padding(vertical = 4.dp))
            }
            if (caps == null) return@Column

            if (caps.supportsManualExposure) {
                val isoRange = caps.isoRange!!
                val isoValue = manual.iso ?: exposure?.iso ?: isoRange.lower
                // logarithmic ISO slider: equal travel per stop
                val t = (ln(isoValue.toFloat() / isoRange.lower) / ln(isoRange.upper.toFloat() / isoRange.lower)).coerceIn(0f, 1f)
                AutoRow("ISO", manual.iso == null, onAuto = { onManual(manual.copy(iso = null)) }) {
                    LabeledSlider(
                        "ISO", t,
                        { v -> onManual(manual.copy(iso = (isoRange.lower * (isoRange.upper.toFloat() / isoRange.lower).pow(v)).roundToInt())) },
                        if (manual.iso == null) "自动" else isoValue.toString(), range = 0f..1f,
                    )
                }
                val stops = ManualSettings.SHUTTER_STOPS_NS.filter { it in caps.exposureTimeRangeNs!!.lower..caps.exposureTimeRangeNs!!.upper }
                if (stops.size >= 2) {
                    val current = manual.exposureTimeNs ?: exposure?.exposureTimeNs ?: stops[stops.size / 2]
                    val idx = stops.indices.minByOrNull { kotlin.math.abs(stops[it] - current) } ?: 0
                    AutoRow("快门", manual.exposureTimeNs == null, onAuto = { onManual(manual.copy(exposureTimeNs = null)) }) {
                        LabeledSlider(
                            "快门", idx.toFloat(),
                            { v -> onManual(manual.copy(exposureTimeNs = stops[v.roundToInt().coerceIn(0, stops.lastIndex)])) },
                            if (manual.exposureTimeNs == null) "自动" else ManualSettings.formatShutter(stops[idx]),
                            range = 0f..stops.lastIndex.toFloat(), steps = (stops.size - 2).coerceAtLeast(0),
                        )
                    }
                }
            }
            if (caps.supportsManualFocus) {
                val f = manual.focusDiopters ?: exposure?.focusDistanceDiopters ?: 0f
                AutoRow("对焦", manual.focusDiopters == null, onAuto = { onManual(manual.copy(focusDiopters = null)) }) {
                    LabeledSlider(
                        "对焦", f, { onManual(manual.copy(focusDiopters = it)) },
                        when {
                            manual.focusDiopters == null -> "AF"
                            f < 0.05f -> "∞"
                            else -> String.format(Locale.US, "%.2f m", 1f / f)
                        },
                        range = 0f..caps.minFocusDistanceDiopters,
                    )
                }
            }
            if (caps.supportsManualWhiteBalance) {
                val k = manual.whiteBalanceKelvin ?: 5500
                AutoRow("WB", manual.whiteBalanceKelvin == null, onAuto = { onManual(manual.copy(whiteBalanceKelvin = null)) }) {
                    LabeledSlider(
                        "白平衡", k.toFloat(), { onManual(manual.copy(whiteBalanceKelvin = (it / 100).roundToInt() * 100)) },
                        if (manual.whiteBalanceKelvin == null) "自动白平衡" else "${k}K", range = 2000f..10000f,
                    )
                }
            }
            if (caps.supportsExposureCompensation && (manual.iso == null && manual.exposureTimeNs == null)) {
                LabeledSlider(
                    "曝光补偿", manual.evIndex.toFloat(), { onManual(manual.copy(evIndex = it.roundToInt())) },
                    signed(manual.evIndex * caps.evStep, " EV"),
                    range = caps.evRange.lower.toFloat()..caps.evRange.upper.toFloat(),
                    steps = (caps.evRange.upper - caps.evRange.lower - 1).coerceAtLeast(0),
                    onReset = { onManual(manual.copy(evIndex = 0)) },
                )
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassChip("峰值", peaking, { onAssist(!peaking, null, null) }, contentDescription = "对焦峰值")
                GlassChip("斑马纹", zebra, { onAssist(null, !zebra, null) }, contentDescription = "斑马纹")
                GlassChip("直方图", histogramOn, { onAssist(null, null, !histogramOn) }, contentDescription = "直方图")
                if (rawAvailable) GlassChip("RAW+JPEG", rawEnabled, onToggleRaw, contentDescription = "同时保存 RAW DNG 与 JPEG")
            }
            if (!caps.supportsManualExposure && !caps.supportsManualFocus) {
                Text(
                    "这台相机的手动传感器控制不可用，仅能调节曝光补偿。",
                    style = MaterialTheme.typography.bodySmall, color = style.contentMuted,
                )
            }
        }
    }
}

@Composable
private fun AutoRow(label: String, isAuto: Boolean, onAuto: () -> Unit, content: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { content() }
        Spacer(Modifier.padding(start = 8.dp))
        GlassChip("A", isAuto, onAuto, contentDescription = "${label}自动", minWidth = 28.dp)
    }
}

private fun pct(v: Float) = "${if (v > 0) "+" else ""}${(v * 100).roundToInt()}"
private fun signed(v: Float, unit: String) = String.format(Locale.US, "%+.1f%s", v, unit)
private fun tintLabel(v: Float, neg: String, pos: String): String {
    val n = (v * 100).roundToInt()
    return when {
        n < 0 -> "$neg ${-n}"
        n > 0 -> "$pos $n"
        else -> "0"
    }
}
