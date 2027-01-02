package com.littlekenzy.lumencam.domain.model

/**
 * Single pending Camera2 write. The UI has already evaluated the 4.3 zoom curve;
 * skip stale samples only when the camera thread is busy. No clock or second
 * interpolation pass. StreamZoom owns the lock and cancels on session teardown.
 */
class ZoomFrameQueue(initial: Float) {
    private var sent = initial
    private var latest = initial
    private var queued = false

    /** True only when the caller must post a new task immediately. */
    fun offer(value: Float): Boolean {
        if (!value.isFinite() || value <= 0f) return false
        latest = value
        if (queued || value == sent) return false
        queued = true
        return true
    }

    fun drain(): Float? {
        if (!queued) return null
        queued = false
        if (sent == latest) return null
        sent = latest
        return sent
    }

    fun cancel() {
        queued = false
        latest = sent
    }
}
