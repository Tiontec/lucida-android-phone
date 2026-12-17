package com.littlekenzy.lumencam.ui.gallery

/** Hysteresis stops a tiny finger movement from toggling adjacent grid densities. */
internal fun pinchColumns(current: Int, target: Float): Int =
    if (target.isFinite() && kotlin.math.abs(target-current) > 0.59f)
        (target + 0.5f).toInt().coerceIn(2,6)
    else current
