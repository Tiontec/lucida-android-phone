package com.littlekenzy.lumencam.ui.camera

import androidx.compose.foundation.background
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.offset
import com.littlekenzy.lumencam.domain.model.ZoomArc
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.littlekenzy.lumencam.designsystem.components.GlassIconButton
import com.littlekenzy.lumencam.designsystem.glass.liquidGlass
import com.littlekenzy.lumencam.designsystem.theme.ChengyingUi

/**
 * 澄影风格主界面控件（图1）。
 *  - 参数胶囊：左上，玻璃底白色半粗字
 *  - 圆形玻璃按钮：右上三颗（实况 / 网格 / 设置）
 */

/** 左上参数胶囊（如 "4K · 60 · JPEG · 照片"）。 */
@Composable
fun SpecPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .liquidGlass(RoundedCornerShape(18.dp), overGpuGlass = true, rimWidth = 1.1.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics { contentDescription = "拍摄参数摘要，点按展开" },
    ) {
        androidx.compose.material3.Text(
            text,
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            letterSpacing = 0.4.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 右上圆形玻璃按钮（直径 40dp），active 时黄色图标。
 *  需求3：与快门/模式条等原有按钮完全同一绘制路径（GlassIconButton → liquidGlass），
 *  按实例注册 GPU 玻璃区域让折射管线把它当真玻璃渲染，而非全透明平面。 */
@Composable
fun RoundGlassButton(
    icon: ImageVector,
    description: String,
    active: Boolean = false,
    size: Dp = 40.dp,
    glassKey: Any? = null,
    onClick: () -> Unit,
) {
    GlassIconButton(
        icon = icon,
        contentDescription = description,
        onClick = onClick,
        size = size,
        active = active,
        glassKey = glassKey ?: "topbtn_$description",
        overGpuGlass = true,
    )
}

/**
 * 变焦刻度条（图1）：取景区底部的玻璃长条，横向排布刻度
 * .5 1 2 3 5 10 15 20 25 30 50 80 100（超出变焦上限的隐藏），
 * 当前档位黄字 + 深色圆底，点按跳档。
 */
@Composable
fun ZoomTicksBar(
    zoom: Float,
    minZoom: Float,
    maxZoom: Float,
    formatZoom: (Float) -> String,
    onZoomTo: (Float) -> Unit,
    onToggleSlider: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val stops = remember(minZoom, maxZoom) { ZoomArc.stops(minZoom, maxZoom) }
    // Give every stop a visible tap target. Horizontal travel is reserved for the wheel.
    BoxWithConstraints(
        modifier.fillMaxWidth().padding(horizontal = 12.dp).height(52.dp)
            .liquidGlass(RoundedCornerShape(26.dp), overGpuGlass = true, rimWidth = 1.2.dp)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val cell = maxWidth / stops.size
        val selected = stops.indexOfLast { zoom >= it - .001f }.coerceAtLeast(0)
        val activeWidth = minOf(42.dp, cell)
        val position by animateDpAsState(
            cell * selected + (cell - activeWidth) / 2,
            animationSpec = spring(dampingRatio = 1f, stiffness = 320f),
            label = "变焦选中档位",
        )
        Box(Modifier.offset(x = position).width(activeWidth).height(38.dp)
            .background(Color(0xE6222224), CircleShape))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            stops.forEachIndexed { index, stop ->
                val active = index == selected
                // Between the two wide lenses the first chip still needs to reach the
                // actual minimum. Only a second tap on that endpoint opens the slider.
                val toggle = active && (stop >= 1f || zoom <= stop + .001f)
                val label = formatZoom(if (active) zoom else stop)
                val short = if (cell < 36.dp || !active) label.removeSuffix("×") else label
                Box(
                    Modifier.weight(1f).height(52.dp)
                        .clickable { if (toggle) onToggleSlider() else onZoomTo(stop) }
                        .semantics { contentDescription = if (toggle) "当前 $label，点按展开滑条，长按打开转盘" else "变焦到 ${formatZoom(stop)}" },
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.material3.Text(
                        short, maxLines = 1, softWrap = false,
                        color = if (active) ChengyingUi.Accent else Color.White.copy(alpha = .9f),
                        fontSize = if (cell < 29.dp && short.length > 2) 10.sp else 12.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}
