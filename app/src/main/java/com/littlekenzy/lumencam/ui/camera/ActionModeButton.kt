package com.littlekenzy.lumencam.ui.camera

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.littlekenzy.lumencam.designsystem.glass.liquidGlass
import com.littlekenzy.lumencam.designsystem.glass.liquidTouchStretch
import com.littlekenzy.lumencam.designsystem.glass.rememberReduceMotion

/** The indicator follows the selected capture path, not the pending button press. */
@Composable
internal fun ActionModeButton(active: Boolean, enabled: Boolean, rotation: Float, toggle: () -> Unit) {
    val progress by animateFloatAsState(
        if (active) 1f else 0f, tween(if (rememberReduceMotion()) 0 else 160), label = "运动模式",
    )
    Box(
        Modifier.size(46.dp)
            .liquidTouchStretch(enabled = enabled)
            .liquidGlass(CircleShape, overGpuGlass = true, glassKey = "video-action")
            .toggleable(value = active, enabled = enabled, role = Role.Switch, onValueChange = { toggle() })
            .semantics {
                contentDescription = "运动模式"
                stateDescription = if (active) "已开启" else "已关闭"
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(26.dp).rotate(rotation)) {
            val tint = lerp(Color.White, Color(0xFFFFD60A), progress)
            scale(size.minDimension / 28f, pivot = Offset.Zero) {
                fun line(x: Float, y: Float, endX: Float, endY: Float, width: Float = 2.2f) =
                    drawLine(tint, Offset(x, y), Offset(endX, endY), width, StrokeCap.Round)

                // Four speed strokes and a forward-leaning runner.
                line(6f, 5f, 11f, 5f, 1.45f)
                line(1f, 10f, 7.5f, 10f, 1.45f)
                line(4.5f, 15.5f, 10f, 15.5f, 1.45f)
                line(1f, 20.5f, 6.5f, 20.5f, 1.45f)
                drawCircle(tint, 2.4f, Offset(20.5f, 4.5f))
                line(12.5f, 12f, 13f, 8.7f)
                line(13f, 8.7f, 19f, 8.7f)
                line(19f, 8.7f, 22.5f, 13.5f)
                line(22.5f, 13.5f, 26f, 12f)
                line(18f, 9f, 16.5f, 15f, 3.6f)
                line(16.5f, 15f, 22f, 18.5f)
                line(22f, 18.5f, 18.9f, 21.6f)
                line(16f, 15f, 14f, 20.5f)
                line(14f, 20.5f, 10.5f, 24.5f)
                if (progress < 1f) {
                    val a = Offset(2.5f, 2.5f)
                    val b = Offset(24.5f, 24.5f)
                    drawLine(Color.Black.copy(alpha = .82f * (1f - progress)), a, b, 3.7f, StrokeCap.Round)
                    drawLine(Color.White.copy(alpha = 1f - progress), a, b, 1.7f, StrokeCap.Round)
                }
            }
        }
    }
}
