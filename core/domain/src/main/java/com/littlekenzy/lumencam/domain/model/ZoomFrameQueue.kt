package com.littlekenzy.lumencam.domain.model

/**
 * Latest-only, per-session hardware samples. UI and wheel keep their display refresh rate.
 * Clock is uptime in ms to match Handler.postAtTime. No frame loop once settled.
 */
class ZoomFrameQueue(fps: Int, initial: Float) {
    private val rate = fps.coerceIn(24, 120)
    private val interval = 1000L / rate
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
        // A camera task can be blocked across a lens switch even when the UI did not
        // drop frames. Catch up in bounded steps and keep pumping to the final value.
        val previous = sent
        sent = if (previous.isFinite() && minOf(previous, latest) < 1f) {
            val factor = kotlin.math.exp(wideRate(previous.toDouble()) / rate).toFloat()
            val floor = if (previous > 1.12f && latest < 1.12f) maxOf(1.12f, previous / factor)
                else previous / factor
            latest.coerceIn(floor, previous * factor)
        } else latest
        queued = sent != latest
        return sent
    }

    fun nextDeadline(): Long? = if (queued) next else null
}
