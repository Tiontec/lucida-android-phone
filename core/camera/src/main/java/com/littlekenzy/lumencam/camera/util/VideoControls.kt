package com.littlekenzy.lumencam.camera.util

import android.hardware.camera2.CameraCharacteristics
import android.os.Build
import android.os.Handler
import android.hardware.camera2.CameraMetadata
import com.littlekenzy.lumencam.domain.model.ZoomFrameQueue

/** Only use the override on pure video sessions. Never overwrite an in-flight still. */
internal fun CameraCharacteristics.canOverrideZoom(): Boolean =
    Build.VERSION.SDK_INT >= 34 &&
        get(CameraCharacteristics.CONTROL_AVAILABLE_SETTINGS_OVERRIDES)
            ?.contains(CameraMetadata.CONTROL_SETTINGS_OVERRIDE_ZOOM) == true

/** Owned by one camera binding. All callbacks are discarded when the surface is replaced. */
internal class StreamZoom(
    private val handler: Handler,
    initial: Float,
    private val submit: (Float) -> Unit,
) : Runnable {
    private val samples = ZoomFrameQueue(initial)
    private var closed = false

    @Synchronized fun offer(ratio: Float) {
        if (closed || !samples.offer(ratio)) return
        // One immediate camera-thread write; never interpolate or wait for another frame.
        if (!handler.post(this)) samples.cancel()
    }

    override fun run() {
        val value = synchronized(this) {
            if (closed) return
            samples.drain()
        }
        if (value != null) submit(value)
    }

    @Synchronized fun close() {
        closed = true
        samples.cancel()
        handler.removeCallbacks(this)
    }
}
