package com.littlekenzy.lumencam.camera.util

import android.hardware.camera2.CameraMetadata

/**
 * One instance per binding. A request or a generic recorder ON flag is not proof
 * that the preview stream (the source of SDR recordings) is being stabilised.
 * For software EIS, the renderer provides proof; here we only detect HAL overlap.
 */
internal class ActionResponse(
    private val gyro: Boolean = false,
    private val checkEis: Boolean = true,
    private val checkOis: Boolean = false,
) {
    @Volatile var rejected = false
        private set
    @Volatile private var confirmedAt = Long.MIN_VALUE
    private var goodFrames = 0
    private var badFrames = 0

    fun confirmed(now: Long = System.nanoTime()): Boolean {
        val last = confirmedAt
        return last != Long.MIN_VALUE && !rejected && now - last in 0L..500_000_000L
    }

    /** Returns true only on a sustained failure, ignoring transient lens handoffs. */
    fun observe(mode: Int?, ois: Int? = null, now: Long = System.nanoTime()): Boolean {
        if (rejected) return false
        val valid = if (gyro) {
            (!checkEis && mode == null || mode == CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF) &&
                (!checkOis && ois == null || ois == CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF)
        } else mode == CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION
        if (valid) {
            badFrames = 0
            if (++goodFrames >= 3) confirmedAt = now
            return false
        }
        goodFrames = 0
        if (gyro) confirmedAt = Long.MIN_VALUE // suspend GL compensation immediately on overlap
        if (++badFrames < 18) return false
        rejected = true
        return true
    }
}
