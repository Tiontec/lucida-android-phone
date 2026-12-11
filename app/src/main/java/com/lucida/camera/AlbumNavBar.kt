package com.lucida.camera

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 相册放大页的底部导航栏（3.9.0，UI 占位版——“马赛克 / 水印”和左侧四个按钮这一版只做外观、布局和点击反馈，
 * 真正的功能留给后面的任务）。和 iOS 的 `AlbumNavBar.swift`（新增文件，放在 DualPhotoViewer 旁边）布局、
 * 图标、动效、文案一一对应：左起 编辑 / 调色盘 / 滤镜影调 / 关于，右边 删除，最右侧「更多」；
 * 点「更多」从导航栏上方弹出玻璃小面板（马赛克 / 水印），点面板外或再点一次「更多」收起。
 *
 * 图标是手绘的矢量线条（Canvas + Path），不额外依赖 material-icons-extended，和工程里其它图标
 * （DualIcon.java 等）一个路数，体积更小、风格也统一。
 */
enum class AlbumAction { EDIT, PALETTE, FILTER, ABOUT, DELETE, MOSAIC, WATERMARK }

/** Java 那边用匿名类实现即可：`new AlbumActionListener() { public void onAction(AlbumAction a) { ... } }` */
fun interface AlbumActionListener {
    fun onAction(action: AlbumAction)
}

private val barHeight = 56.dp
private val iconSize = 22.dp
private val pillRadius = 28.dp

@Composable
fun AlbumNavBar(deleteEnabled: Boolean, onAction: AlbumActionListener, bottomInset: Dp = 0.dp) {
    var moreOpen by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally)) {
        // “更多”面板：悬在导航栏正上方，展开 / 收起都是从右下角弹出的缩放 + 淡入淡出
        AnimatedVisibility(
            visible = moreOpen,
            enter = fadeIn(tween(160)) + scaleIn(tween(200), initialScale = 0.85f, transformOrigin = TransformOrigin(0.92f, 1f)),
            exit = fadeOut(tween(140)) + scaleOut(tween(160), targetScale = 0.85f, transformOrigin = TransformOrigin(0.92f, 1f)),
            modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = barHeight + bottomInset + 14.dp, end = 8.dp),
        ) {
            MorePanel(onPick = { a -> moreOpen = false; onAction.onAction(a) })
        }

        // 导航栏本体
        Row(
            modifier = Modifier
                .padding(bottom = bottomInset + 10.dp)
                .height(barHeight)
                .clip(RoundedCornerShape(pillRadius))
                .background(Color(0xCC1C1C1E))
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            NavIconButton(AlbumAction.EDIT, true, onAction)
            NavIconButton(AlbumAction.PALETTE, true, onAction)
            NavIconButton(AlbumAction.FILTER, true, onAction)
            NavIconButton(AlbumAction.ABOUT, true, onAction)
            Spacer(Modifier.width(2.dp))
            NavIconButton(AlbumAction.DELETE, deleteEnabled, onAction, tint = Color(0xFFFF6159))
            NavDivider()
            MoreButton(open = moreOpen) { moreOpen = !moreOpen }
        }
    }
}

@Composable
private fun NavDivider() {
    Box(modifier = Modifier.size(width = 1.dp, height = 22.dp).background(Color(0x33FFFFFF)))
}

@Composable
private fun MorePanel(onPick: (AlbumAction) -> Unit) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xE61C1C1E))
            .padding(vertical = 6.dp),
    ) {
        PanelRow(AlbumAction.MOSAIC, "马赛克", onPick)
        PanelRow(AlbumAction.WATERMARK, "水印", onPick)
    }
}

@Composable
private fun PanelRow(action: AlbumAction, label: String, onPick: (AlbumAction) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (pressed) Color(0x1AFFFFFF) else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null) { onPick(action) }
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AlbumGlyph(action, size = 18.dp, color = Color.White)
        Text(label, color = Color.White, fontSize = 14.sp)
    }
}

@Composable
private fun NavIconButton(action: AlbumAction, enabled: Boolean, onAction: AlbumActionListener, tint: Color = Color.White) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.86f else 1f, tween(120), label = "navIconScale")
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(enabled = enabled, interactionSource = interaction, indication = null) { onAction.onAction(action) }
            .graphicsLayer { scaleX = scale; scaleY = scale },
        contentAlignment = Alignment.Center,
    ) {
        AlbumGlyph(action, size = iconSize, color = if (enabled) tint else tint.copy(alpha = 0.3f))
    }
}

@Composable
private fun MoreButton(open: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.86f else 1f, tween(120), label = "moreBtnScale")
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(if (open) Color(0x33FFFFFF) else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .graphicsLayer { scaleX = scale; scaleY = scale },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(iconSize)) {
            val r = size.minDimension * 0.07f
            val cy = size.height / 2f
            val gap = size.width * 0.28f
            for (i in -1..1) drawCircle(color = Color.White, radius = r, center = Offset(size.width / 2f + i * gap, cy))
        }
    }
}

/** 六个图标的手绘线条版本，和 iOS 对应的 SF Symbols 一一对应（见文件头注释的对照表） */
@Composable
private fun AlbumGlyph(action: AlbumAction, size: Dp, color: Color) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.09f
        when (action) {
            AlbumAction.EDIT -> {
                // 铅笔：斜线笔身 + 笔尖
                drawLine(color, Offset(w * 0.16f, w * 0.84f), Offset(w * 0.6f, w * 0.4f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(color, Offset(w * 0.6f, w * 0.4f), Offset(w * 0.78f, w * 0.58f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(color, Offset(w * 0.78f, w * 0.58f), Offset(w * 0.34f, w * 0.84f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(color, Offset(w * 0.16f, w * 0.84f), Offset(w * 0.25f, w * 0.75f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            AlbumAction.PALETTE -> {
                drawArc(color, startAngle = 0f, sweepAngle = 360f, useCenter = false,
                    style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    topLeft = Offset(w * 0.1f, w * 0.1f), size = Size(w * 0.8f, w * 0.8f))
                drawCircle(color, radius = w * 0.07f, center = Offset(w * 0.35f, w * 0.38f))
                drawCircle(color, radius = w * 0.07f, center = Offset(w * 0.62f, w * 0.32f))
                drawCircle(color, radius = w * 0.07f, center = Offset(w * 0.68f, w * 0.6f))
            }
            AlbumAction.FILTER -> {
                val st = Stroke(width = sw * 0.75f, cap = StrokeCap.Round)
                drawCircle(color, radius = w * 0.22f, center = Offset(w * 0.36f, w * 0.42f), style = st)
                drawCircle(color, radius = w * 0.22f, center = Offset(w * 0.6f, w * 0.42f), style = st)
                drawCircle(color, radius = w * 0.22f, center = Offset(w * 0.48f, w * 0.64f), style = st)
            }
            AlbumAction.ABOUT -> {
                drawCircle(color, radius = w * 0.4f, center = Offset(w * 0.5f, w * 0.5f), style = Stroke(width = sw * 0.8f))
                drawCircle(color, radius = w * 0.035f, center = Offset(w * 0.5f, w * 0.32f))
                drawLine(color, Offset(w * 0.5f, w * 0.45f), Offset(w * 0.5f, w * 0.7f), strokeWidth = sw * 0.8f, cap = StrokeCap.Round)
            }
            AlbumAction.DELETE -> {
                val st = Stroke(width = sw * 0.85f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                drawLine(color, Offset(w * 0.22f, w * 0.3f), Offset(w * 0.78f, w * 0.3f), strokeWidth = sw * 0.85f, cap = StrokeCap.Round)
                val body = Path().apply {
                    moveTo(w * 0.3f, w * 0.32f); lineTo(w * 0.34f, w * 0.85f); lineTo(w * 0.66f, w * 0.85f); lineTo(w * 0.7f, w * 0.32f)
                }
                drawPath(body, color, style = st)
                drawLine(color, Offset(w * 0.4f, w * 0.3f), Offset(w * 0.42f, w * 0.18f), strokeWidth = sw * 0.85f, cap = StrokeCap.Round)
                drawLine(color, Offset(w * 0.6f, w * 0.3f), Offset(w * 0.58f, w * 0.18f), strokeWidth = sw * 0.85f, cap = StrokeCap.Round)
                drawLine(color, Offset(w * 0.42f, w * 0.18f), Offset(w * 0.58f, w * 0.18f), strokeWidth = sw * 0.85f, cap = StrokeCap.Round)
                drawLine(color, Offset(w * 0.45f, w * 0.45f), Offset(w * 0.47f, w * 0.72f), strokeWidth = sw * 0.7f, cap = StrokeCap.Round)
                drawLine(color, Offset(w * 0.55f, w * 0.45f), Offset(w * 0.53f, w * 0.72f), strokeWidth = sw * 0.7f, cap = StrokeCap.Round)
            }
            AlbumAction.MOSAIC -> {
                val n = 3; val cell = w * 0.8f / n; val x0 = w * 0.1f
                for (i in 0..n) drawLine(color, Offset(x0 + i * cell, x0), Offset(x0 + i * cell, x0 + n * cell), strokeWidth = sw * 0.6f)
                for (i in 0..n) drawLine(color, Offset(x0, x0 + i * cell), Offset(x0 + n * cell, x0 + i * cell), strokeWidth = sw * 0.6f)
            }
            AlbumAction.WATERMARK -> {
                drawArc(color, startAngle = 180f, sweepAngle = 180f, useCenter = false,
                    style = Stroke(width = sw, cap = StrokeCap.Round),
                    topLeft = Offset(w * 0.14f, w * 0.3f), size = Size(w * 0.72f, w * 0.5f))
                drawLine(color, Offset(w * 0.5f, w * 0.55f), Offset(w * 0.5f, w * 0.8f), strokeWidth = sw, cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(w * 0.06f, w * 0.06f)))
            }
        }
    }
}
