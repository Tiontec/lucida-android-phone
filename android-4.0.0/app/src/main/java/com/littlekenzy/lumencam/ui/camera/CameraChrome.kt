package com.littlekenzy.lumencam.ui.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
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
import kotlin.math.roundToInt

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
    val stops = remember(minZoom, maxZoom) {
        buildList {
            if (minZoom < 0.9f) add(minZoom)
            listOf(1f, 2f, 3f, 5f, 10f, 15f, 20f, 25f, 30f, 50f, 80f, 100f).forEach { s ->
                if (s in minZoom * 0.95f..maxZoom) add(s)
            }
        }
    }
    if (stops.isEmpty()) return
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .height(52.dp)
            .liquidGlass(RoundedCornerShape(26.dp), overGpuGlass = true, rimWidth = 1.2.dp)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        val scroll = rememberScrollState()
        val cell = maxOf(36.dp, maxWidth / stops.size)
        val selected = stops.indices.minByOrNull { kotlin.math.abs(zoom - stops[it]) } ?: 0
        val target = with(LocalDensity.current) { (cell.toPx() * (selected + 0.5f) - maxWidth.toPx() / 2f).roundToInt() }
        LaunchedEffect(target) { scroll.animateScrollTo(target.coerceAtLeast(0)) }
        Row(
            Modifier.horizontalScroll(scroll),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            stops.forEachIndexed { index, stop ->
                val near = index == selected && kotlin.math.abs(zoom - stop) / stop.coerceAtLeast(1f) < 0.06f
                val label = formatZoom(if (near) zoom else stop)
                Box(Modifier.width(cell), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(if (near) Color(0xE6222224) else Color.Transparent)
                            .clickable { if (near) onToggleSlider() else onZoomTo(stop) }
                            .semantics { contentDescription = if (near) "展开变焦滑条" else "变焦到 $label" },
                        contentAlignment = Alignment.Center,
                    ) {
                        androidx.compose.material3.Text(
                            label, maxLines = 1,
                            color = if (near) ChengyingUi.Accent else Color.White.copy(alpha = 0.85f),
                            fontSize = if (label.length > 4) 10.sp else 12.sp,
                            fontWeight = if (near) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
        }
    }
}
