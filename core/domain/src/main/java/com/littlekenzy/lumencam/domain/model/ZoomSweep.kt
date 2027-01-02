package com.littlekenzy.lumencam.domain.model

/** UI targets for a rapid sweep of 0.347 wheel widths. Does not change temporal easing. */
object ZoomSweep {
    val targets = listOf(15, 20, 25, 40, 100)
    const val DEFAULT = 4
    fun target(index: Int): Int = targets.getOrNull(index) ?: targets[DEFAULT]
}
