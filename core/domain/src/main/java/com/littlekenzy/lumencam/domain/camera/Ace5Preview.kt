package com.littlekenzy.lumencam.domain.camera

import com.littlekenzy.lumencam.domain.model.CaptureMode
import com.littlekenzy.lumencam.domain.model.LensFacing
import kotlin.math.abs

/** PKG110: the logical rear camera can repeat the last valid row of a 640x360
 * buffer on the ultra-wide lens. After sensor rotation this is a striped side band.
 * Decide once at session creation, including sessions opened at 1x. */
object Ace5Preview {
    fun applies(model: String, mode: CaptureMode, facing: LensFacing, minZoom: Float): Boolean =
        (model.trim().substringAfterLast(" ").equals("PKG110", true) || model.trim().equals("OnePlus Ace 5", true)) &&
            mode == CaptureMode.PRO && facing == LensFacing.BACK && minZoom < 1f

    /** Use a sensor-shaped input and leave the final centre crop to the renderer.
     * Try a second advertised size if the JPEG/RAW combination is rejected. */
    fun candidates(
        original: Pair<Int,Int>, sizes: Collection<Pair<Int,Int>>, limit: Int,
    ): List<Pair<Int,Int>> {
        if (original.first >= 1280 || abs(original.first * 9 - original.second * 16) > 16) {
            return listOf(original)
        }
        val safe = sizes.distinct().filter { (w,h) ->
            w in 640..1920 && h in 480..1080 && (w * 3 == h * 4 || (w >= 1280 && w * 9 == h * 16))
        }.sortedWith(compareBy<Pair<Int,Int>> {
            val (w,h) = it
            when {
                w < 960 -> 4
                w * 3 == h * 4 && w <= limit -> 0
                w * 3 == h * 4 -> 1
                w <= limit -> 2
                else -> 3
            }
        }.thenBy { if (it.first <= limit) -it.first else it.first })
        return (safe.take(2) + original).distinct()
    }

    /** After rotation normalization a valid crop has positive X, flipped Y.
     * Shift an out-of-bounds interval back as a whole. Per-fragment clamping
     * would replicate the border for every sample past the texture edge. */
    fun boundTexture(m: FloatArray) {
        if (m[1] != 0f || m[4] != 0f || m[0] <= 0f || m[5] >= 0f) return
        m[0] = m[0].coerceAtMost(1f)
        m[5] = m[5].coerceAtLeast(-1f)
        m[12] = m[12].coerceIn(0f, 1f - m[0])
        m[13] = m[13].coerceIn(-m[5], 1f)
    }
}
