package com.littlekenzy.lumencam.domain.model

/**
 * Latest-only, per-session hardware samples. UI and wheel keep their display refresh rate.
 * Clock is uptime in ms to match Handler.postAtTime. No frame loop once settled.
 */
class ZoomFrameQueue(fps: Int, initial: Float) {
    private val interval = 1000L / fps.coerceIn(24, 120)
    private var next = 0L
    private var sent = initial
    private var latest = initial
    private var queued = false

    /** Returns the deadline only when a new callback must be posted. */
    fun offer(value: Float, now: Long): Long? {
        if (!value.isFinite() || value <= 0f) return null
        latest = value
        if (queued || value == sent) return null
        queued = true
        return maxOf(next, now)
    }

    fun drain(now: Long): Float? {
        queued = false
        if (sent == latest) return null
        next = now + interval
        sent = latest
        return sent
    }
}
