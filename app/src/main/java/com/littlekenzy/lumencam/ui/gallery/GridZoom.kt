package com.littlekenzy.lumencam.ui.gallery

/** Hysteresis stops a tiny finger movement from toggling adjacent grid densities. */
internal fun pinchColumns(current: Int, target: Float): Int =
    if (target.isFinite() && kotlin.math.abs(target-current) > 0.59f)
        (target + 0.5f).toInt().coerceIn(2,6)
    else current

/** Extend the normal 2–6 column range only after crossing the last detent. */
internal fun galleryColumns(current: Int, target: Float): Int {
    if (!target.isFinite()) return current
    if (current in 2..6 && target in 1.5f..6.5f) return pinchColumns(current, target)
    if (kotlin.math.abs(target-current) < .6f) return current
    return listOf(1,2,3,4,5,6,8,10,13,16,20,24).minBy { kotlin.math.abs(target-it) }
}
