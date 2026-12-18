package com.littlekenzy.lumencam.ui.camera

import android.view.Choreographer
import com.littlekenzy.lumencam.domain.model.ZoomMotion
import kotlin.math.abs
import kotlin.math.exp

/** Main thread. Schedule only while moving, never one callback per pointer sample. */
internal class ZoomAnimator(
    private val publish: (Float, Float?, Float?, Float) -> Unit,
) : Choreographer.FrameCallback {
    private var motion: ZoomMotion? = null
    private var frameClock: Choreographer? = null
    private var lastTime = 0L
    private var edge = 0.0
    private var edgeTarget = 0.0
    private var pinch = false

    fun request(st: CameraUiState, value: Double, tracking: Boolean, offset: Double = 0.0, relative: Boolean = false) {
        if (!value.isFinite() || st.caps == null) return
        val low = st.minZoom.toDouble()
        val high = st.maxZoom.toDouble()
        val m = motion?.takeIf { it.low == low && it.high == high }
            ?: ZoomMotion(low, high, st.zoom.toDouble()).also { motion = it }
        val next = if (relative) value * (if (pinch) m.target else m.camera) else value
        pinch = relative
        edgeTarget = offset
        if (tracking) m.follow(next) else {
            m.tap(next)
            publish(st.zoom, m.selection.toFloat(), m.dial.toFloat(), edge.toFloat())
        }
        if (frameClock == null) {
            lastTime = System.nanoTime()
            frameClock = Choreographer.getInstance().also { it.postFrameCallback(this) }
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        val m = motion ?: return
        val dt = (frameTimeNanos - lastTime) * 1e-9
        if (dt > 0) {
            lastTime = frameTimeNanos
            m.advance(dt)
            edge += (edgeTarget - edge) * (1 - exp(-dt / .045))
            if (abs(edgeTarget - edge) < .0002) edge = edgeTarget
        }
        if (m.moving || edge != edgeTarget) {
            publish(m.camera.toFloat(), m.selection.toFloat(), m.dial.toFloat(), edge.toFloat())
            frameClock?.postFrameCallback(this)
        } else {
            frameClock = null
            publish(m.camera.toFloat(), null, null, edge.toFloat())
        }
    }

    fun reset() {
        frameClock?.removeFrameCallback(this)
        frameClock = null
        motion = null
        edge = 0.0
        edgeTarget = 0.0
        pinch = false
    }
}
