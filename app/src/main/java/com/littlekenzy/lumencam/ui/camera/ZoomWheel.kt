package com.littlekenzy.lumencam.ui.camera

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.littlekenzy.lumencam.designsystem.glass.liquidGlass
import com.littlekenzy.lumencam.domain.model.ZoomArc
import com.littlekenzy.lumencam.domain.model.ZoomGesture
import com.littlekenzy.lumencam.domain.model.ZoomSweep
import kotlinx.coroutines.delay
import kotlin.math.*

/** Keep the gesture detector mounted when the compact row morphs into the wheel. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun ZoomWheel(vm: CameraViewModel, state: CameraUiState, reduceMotion: Boolean) {
    val min = state.minZoom
    val max = state.maxZoom
    val compact = LocalConfiguration.current.screenHeightDp < 550
    val height = if (compact) 102 else 140
    val stops = remember(min, max) { ZoomArc.stops(min, max) }
    val marks = remember(stops) { stops.map { ln(it.toDouble()) } }
    val latest by rememberUpdatedState(state)
    var open by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }

    LaunchedEffect(pressed, open) {
        if (!pressed && open) {
            delay(1700)
            open = false
        } else if (pressed && !open) {
            delay(300)
            open = true
            vm.onToggleZoomSlider(false)
        }
    }

    val barHeight by animateDpAsState(
        if (open) height.dp else 52.dp, tween(if (reduceMotion) 0 else 180), label = "变焦盘",
    )
    Box(
        Modifier.fillMaxWidth().height(barHeight).clipToBounds()
            .pointerInput(marks, height, vm) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val arc = ZoomArc(size.width / density.toDouble(), height.toDouble())
                    // Reference the bottom edge so that revealing the dial doesn't move the finger.
                    fun local(p: Offset) = Offset(p.x / density, height - (size.height - p.y) / density)
                    val origin = local(down.position)
                    var previous = origin
                    val inWheel = open
                    val center = ln((latest.zoomDial ?: latest.zoom).toDouble()) + latest.zoomEdge
                    val pick = if (inWheel) {
                        val pos = arc.position(origin.x.toDouble(), origin.y.toDouble())
                        marks.minByOrNull { abs((it - center) * arc.scale - pos) }
                            ?.takeIf { abs((it - center) * arc.scale - pos) < 29 }
                    } else null
                    var gesture: ZoomGesture? = null
                    var released = false
                    var lastTime = down.uptimeMillis
                    pressed = true
                    if (inWheel) down.consume()
                    fun sample(p: Offset, time: Long) {
                        val delta = p - origin
                        val length = delta.getDistance()
                        if (gesture == null) {
                            if (length <= 6f) return
                            previous = origin + delta * (6f / length)
                            gesture = ZoomGesture(
                                (latest.zoomDial ?: latest.zoom).toDouble(), min.toDouble(), max.toDouble(),
                                marks, arc.width, down.uptimeMillis / 1000.0,
                                sweep = ZoomSweep.target(latest.settings.zoomSpeed).toDouble(),
                            )
                            open = true
                            vm.onToggleZoomSlider(false)
                        }
                        val distance = arc.travel(
                            previous.x.toDouble(), previous.y.toDouble(), p.x.toDouble(), p.y.toDouble(),
                        )
                        previous = p
                        if (abs(distance) > .001) {
                            val g = gesture ?: return
                            vm.onZoomDrag(g.move(distance, time / 1000.0), g.edgeOffset)
                        }
                    }
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (event.changes.size > 1 || change.isConsumed) {
                                change.consume()
                                break
                            }
                            for (h in change.historical) sample(local(h.position), h.uptimeMillis)
                            lastTime = change.uptimeMillis
                            sample(local(change.position), lastTime)
                            if (open || gesture != null) change.consume()
                            if (!change.pressed) {
                                released = true
                                if (gesture == null && pick != null) vm.onZoomTo(exp(pick).toFloat())
                                break
                            }
                        }
                        gesture?.let {
                            vm.onZoomDrag(it.released(lastTime / 1000.0, cancelled = !released || reduceMotion), 0.0)
                        }
                    } finally {
                        pressed = false
                    }
                }
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        if (open) {
            DialFace(stops, state.zoomDial ?: state.zoom, state.zoomEdge, height, vm::formatZoom)
        } else {
            ZoomTicksBar(
                zoom = state.zoomSelection ?: state.zoom,
                minZoom = min, maxZoom = max, formatZoom = vm::formatZoom,
                onZoomTo = vm::onZoomTo, onToggleSlider = { vm.onToggleZoomSlider() },
            )
        }
    }
}

private data class Mark(val log: Double, val label: String?)

private fun scaleMarks(stops: List<Float>): List<Mark> {
    val ticks = sortedMapOf<Double, String?>()
    var z = stops.first().toDouble()
    while (z < stops.last()) {
        val step = when {
            z < 2 -> .1
            z < 5 -> .2
            z < 10 -> .5
            z < 30 -> 1.0
            z < 50 -> 5.0
            else -> 10.0
        }
        if (stops.none { abs(it - z) < .005 }) ticks[z] = null
        z = round((z + step) * 100) / 100
    }
    stops.forEach { ticks[it.toDouble()] = it.toString().removeSuffix(".0") }
    return ticks.map { Mark(ln(it.key), it.value) }
}

@Composable
private fun DialFace(stops: List<Float>, zoom: Float, edge: Float, height: Int, format: (Float) -> String) {
    val ticks = remember(stops) { scaleMarks(stops) }
    val paint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            strokeCap = Paint.Cap.ROUND
        }
    }
    val readout = format(zoom)
    Canvas(
        Modifier.wrapContentHeight(Alignment.Bottom, unbounded = true).height(height.dp)
            .fillMaxWidth()
            .liquidGlass(RoundedCornerShape(28.dp), overGpuGlass = true, glassKey = "zoom-wheel")
            .semantics { contentDescription = "变焦转盘，当前 $readout，向左滑动放大，向右滑动缩小" },
    ) {
        val canvas = drawContext.canvas.nativeCanvas
        val w = size.width / density
        val arc = ZoomArc(w.toDouble(), height.toDouble())
        val r = arc.radius.toFloat()
        val cx = w / 2
        val cy = arc.centerY.toFloat()
        val center = ln(zoom.toDouble()) + edge
        val limit = asin(min(1.0, (cx + 34) / arc.radius))
        canvas.save()
        canvas.scale(density, density)
        paint.style = Paint.Style.FILL
        paint.color = 0x990D1015.toInt()
        canvas.drawCircle(cx, cy, r, paint)
        paint.color = 0x52FFFFFF
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        canvas.drawCircle(cx, cy, r, paint)
        paint.style = Paint.Style.FILL
        var lastLabel = Double.NEGATIVE_INFINITY
        for (tick in ticks) {
            val pos = (tick.log - center) * arc.scale
            val angle = pos / arc.radius
            if (abs(angle) > limit) continue
            val alpha = 1 - .8 * (angle / limit).pow(2)
            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(Math.toDegrees(angle).toFloat())
            val major = tick.label != null
            paint.color = android.graphics.Color.WHITE
            paint.alpha = ((if (major) 235 else 115) * alpha).roundToInt()
            paint.strokeWidth = if (major) 1.8f else 1f
            canvas.drawLine(0f, 14 - r, 0f, (if (major) 32 else 23) - r, paint)
            if (tick.label != null && abs(pos) > 40 && pos - lastLabel >= 42) {
                paint.textSize = 14f
                canvas.drawText(tick.label, 0f, 60 - r, paint)
                lastLabel = pos
            }
            canvas.restore()
        }
        paint.color = 0xFFFFD60A.toInt()
        paint.strokeWidth = 3f
        canvas.drawLine(cx, 5f, cx, 29f, paint)
        paint.textSize = 17f
        canvas.drawText(readout, cx, 62f, paint)
        canvas.restore()
    }
}
