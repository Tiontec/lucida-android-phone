package com.littlekenzy.lumencam.ui.gallery

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

internal fun dockPosition(x:Float, width:Int, rtl:Boolean):Float {
    val physical = (x*3f/width.coerceAtLeast(1)-.5f).coerceIn(0f,2f)
    return if (rtl) 2f-physical else physical
}

internal data class DockSettle(val from:Float, val to:Int, val duration:Int)

internal fun dockSettle(position:Float, target:Int, reduce:Boolean):DockSettle {
    val delta = abs(position-target)
    val duration = if (reduce || delta<.008f) 0 else (86+delta*105).roundToInt().coerceAtMost(265)
    return DockSettle(position,target,duration)
}

// Coordinates are local to the gallery, not the display. Retain the unclipped
// bounds of partially visible covers, including a horizontally scrolled row.
internal data class AlbumCardOrigin(
    val centerX:Float, val centerY:Float, val width:Float, val height:Float,
    val parentWidth:Float, val parentHeight:Float, val radius:Float
) {
    fun frame(progress:Float):CardFrame {
        val p = progress.coerceIn(0f,1f)
        val rest = 1f-p
        val scale = max(width/parentWidth,height/parentHeight)*rest+p
        return CardFrame((centerX-parentWidth*.5f)*rest,(centerY-parentHeight*.5f)*rest,scale,
            (width*rest+parentWidth*p)/scale, (height*rest+parentHeight*p)/scale,radius*rest/scale)
    }
}
internal data class CardFrame(val dx:Float,val dy:Float,val scale:Float,val width:Float,val height:Float,val radius:Float)
