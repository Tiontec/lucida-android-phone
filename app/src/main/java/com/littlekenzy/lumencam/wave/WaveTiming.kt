package com.littlekenzy.lumencam.wave

/** One monotonic timeline for both modes. A preview can never extend the splash. */
internal object WaveTiming {
    const val HOLD = 145L
    const val END = 925L
    const val DEADLINE = 1100L
    const val LAST_SAMPLE = 490L
    fun progress(ms: Long): Float {
        val t = ((ms - HOLD).coerceIn(0L, END - HOLD)).toFloat() / (END - HOLD)
        return t * t * (3f - 2f * t)
    }
    fun sampleAlpha(t: Float) = (minOf(t / .18f, (.90f - t) / .30f)).coerceIn(0f, 1f)
}
