package com.littlekenzy.lumencam.camera.util

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import com.littlekenzy.lumencam.domain.model.ZoomFrameQueue

/** Only use the override on pure video sessions. Never overwrite an in-flight still. */
internal fun CameraCharacteristics.canOverrideZoom(): Boolean =
    Build.VERSION.SDK_INT >= 34 &&
        get(CameraCharacteristics.CONTROL_AVAILABLE_SETTINGS_OVERRIDES)
            ?.contains(CameraMetadata.CONTROL_SETTINGS_OVERRIDE_ZOOM) == true

/** Owned by one camera binding. All callbacks are discarded when the surface is replaced. */
internal class StreamZoom(
    private val handler: Handler,
    fps: Int,
    initial: Float,
    private val submit: (Float) -> Unit,
) : Runnable {
    private val samples = ZoomFrameQueue(fps, initial)
    private var closed = false

    @Synchronized fun offer(ratio: Float) {
        if (closed) return
        val time = samples.offer(ratio, SystemClock.uptimeMillis()) ?: return
        handler.postAtTime(this, time)
    }

    override fun run() {
        val value = synchronized(this) {
            if (closed) return
            val ratio = samples.drain(SystemClock.uptimeMillis())
            samples.nextDeadline()?.let { handler.postAtTime(this, it) }
            ratio
        }
        if (value != null) submit(value)
    }

    @Synchronized fun close() {
        closed = true
        handler.removeCallbacks(this)
    }
}

/**
 * HALs may silently disable stabilization for a particular resolution/zoom/FPS.
 * Ignore missing metadata and transient OFF during warm-up or a sensor transition.
 */
internal class ActionResponse {
    @Volatile var rejected = false
        private set
    private var offFrames = 0

    fun observe(mode: Int?): Boolean {
        if (rejected || mode == null) return false
        offFrames = if (mode == CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF) offFrames + 1 else 0
        if (offFrames < 18) return false
        rejected = true
        return true
    }
}
