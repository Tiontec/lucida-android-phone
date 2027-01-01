package com.littlekenzy.lumencam.data.processing

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Gainmap
import androidx.annotation.RequiresApi

/**
 * 给成片加 HDR 增益图，之后按 JPEG 写出就是 Ultra HDR（Android 14 起）。
 * 增益图按成片亮部生成：暗部和中间调不变，高光最多提亮到 2.5 倍；不是传感器额外记录的动态范围。
 */
@RequiresApi(34)
internal object HdrGainmap {
    private const val BOOST = 2.5f

    fun attach(image: Bitmap) {
        val width = (image.width / 4).coerceAtLeast(1)
        val height = (image.height / 4).coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(image, width, height, true)
        val pixels = IntArray(width * height)
        small.getPixels(pixels, 0, width, 0, 0, width, height)
        if (small !== image) small.recycle()
        for (i in pixels.indices) {
            val p = pixels[i]
            val luma = (54 * Color.red(p) + 183 * Color.green(p) + 19 * Color.blue(p)) shr 8
            val weight = ((luma - 160) * 255 / 95).coerceIn(0, 255)
            pixels[i] = Color.rgb(weight, weight, weight)
        }
        val map = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        image.gainmap = Gainmap(map).apply {
            setRatioMin(1f, 1f, 1f)
            setRatioMax(BOOST, BOOST, BOOST)
            setGamma(1f, 1f, 1f)
            setEpsilonSdr(1f / 64, 1f / 64, 1f / 64)
            setEpsilonHdr(1f / 64, 1f / 64, 1f / 64)
            minDisplayRatioForHdrTransition = 1f
            displayRatioForFullHdr = BOOST
        }
    }
}
