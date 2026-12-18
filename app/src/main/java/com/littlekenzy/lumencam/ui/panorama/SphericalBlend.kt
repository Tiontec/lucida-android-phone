package com.littlekenzy.lumencam.ui.panorama

import kotlin.math.*

internal data class Raster(val w:Int, val h:Int, val pixels:IntArray)
private fun gray(c:Int)=((c shr 16 and 255)*77+(c shr 8 and 255)*150+(c and 255)*29) shr 8

/** Compare consecutive 90x120 portrait luminance patterns. Return camera motion in pixels. */
internal fun trackFrame(old:IntArray,now:IntArray):Pair<Int,Int>? {
    var best=Int.MAX_VALUE
    var u=0; var v=0
    var texture=0
    for(y in 20..99 step 3) for(x in 18..71 step 3) {
        val i=y*90+x
        texture+=abs(gray(now[i])-gray(now[i+2]))+abs(gray(now[i])-gray(now[i+180]))
    }
    if(texture<1600) return null
    fun cost(dx:Int,dy:Int) {
        var err=0
        for(y in 20..99 step 3) for(x in 18..71 step 3) {
            val i=y*90+x; val j=i+dy*90+dx
            err+=min(48,abs(gray(now[i])-gray(old[j])))
        }
        err+=2*(abs(dx)+abs(dy))
        if(err<best) { u=dx;v=dy;best=err }
    }
    cost(0,0)
    val still=best
    for(y in -16..16 step 2) for(x in -14..14 step 2) cost(x,y)
    val cx=u; val cy=v
    for(y in cy-2..cy+2) for(x in cx-2..cx+2) cost(x,y)
    return if(best<still*0.92 && best<11000) u to -v else null
}

/** One frame at a time. Memory does not grow with the number of full-resolution inputs. */
internal class SphericalBlend(val w:Int) {
    val h=w/2
    val rgb=IntArray(w*h)
    private val weight=FloatArray(w*h)
    private val sinX=DoubleArray(w) { sin((it+0.5)*2*PI/w-PI) }
    private val cosX=DoubleArray(w) { cos((it+0.5)*2*PI/w-PI) }
    private val gains=mutableListOf<Double>()
    val exposure:List<Double> get()=gains

    // Refine small angular errors only when enough textured overlap agrees.
    private fun register(src:Raster, base:DoubleArray, tx:Double,ty:Double):DoubleArray {
        if(gains.isEmpty()) return base
        var best=Double.POSITIVE_INFINITY
        var reference=0
        var result=base
        var gain=1.0
        fun score(r:DoubleArray,first:Boolean=false) {
            var n=0;var total=0.0;var square=0.0;var signal=0.0;var source=0.0
            for(j in -13..13) for(i in -10..10) {
                val u=i/11.0; val v=j/14.0
                val dx=r[0]*u*tx+r[1]*v*ty-r[2]
                val dy=r[3]*u*tx+r[4]*v*ty-r[5]
                val dz=r[6]*u*tx+r[7]*v*ty-r[8]
                val x=((atan2(dx,-dz)/2/PI+0.5)*w).toInt()%w
                val y=((0.5-atan2(dy,hypot(dx,dz))/PI)*h).toInt().coerceIn(0,h-1)
                val k=y*w+x
                if(weight[k]<0.004f) continue
                val a=gray(rgb[k])
                val b=gray(src.pixels[((1-v)*src.h/2).toInt()*src.w+((1+u)*src.w/2).toInt()])
                if(a !in 8..246 || b !in 8..246) continue
                val d=(a-b).toDouble().coerceIn(-65.0,65.0)
                total+=d; square+=d*d; signal+=a;source+=b;n++
            }
            if(first) reference=n
            if(n<max(18,reference*4/5)) return
            val error=square/n-(total/n).pow(2)
            if(first || error+2.0<best*0.91) {
                best=error; result=r; gain=(signal/source).coerceIn(.78,1.28)
            }
        }
        score(base,true)
        if(reference>=18 && best>8) for(step in listOf(1.35,0.45)) {
            val origin=result
            for(y in -1..1) for(x in -1..1) if(x!=0 || y!=0)
                score(multiply(origin,pose(Math.toRadians(x*step), Math.toRadians(y*step))))
        }
        pendingGain=gain
        return result
    }
    private var pendingGain=1.0
    fun add(src:Raster,rotation:DoubleArray,fov:Double,check:()->Unit={}) {
        require(src.w>=2 && src.h>=2 && fov in 14.0..140.0)
        val t=tan(Math.toRadians(fov)/2)
        val tx=t*src.w/max(src.w,src.h); val ty=t*src.h/max(src.w,src.h)
        val r=register(src,rotation,tx,ty)
        val gain=pendingGain
        gains.add(gain)
        val lat=pitchOf(r); val lon=yawOf(r)
        val radius=atan(hypot(tx,ty))+.015
        val from=max(0,floor(h*(.5-(lat+radius)/PI)).toInt())
        val to=min(h,ceil(h*(.5-(lat-radius)/PI)).toInt())
        val span=if(abs(lat)+radius>=PI/2) PI else asin((sin(radius)/cos(lat)).coerceIn(0.0,1.0))
        val start=floor(w*(.5+(lon-span)/(2*PI))).toInt()
        val count=min(w,ceil(w*span/PI).toInt()+2)
        val pixels=src.pixels
        for(y in from until to) {
            if(y%24==0) check()
            val a=(.5-(y+.5)/h)*PI
            val dy=sin(a);val cl=cos(a)
            for(i in 0 until count) {
                val x=(start+i+w)%w
                val dx=sinX[x]*cl; val dz=-cosX[x]*cl
                val depth=-(r[2]*dx+r[5]*dy+r[8]*dz)
                if(depth<=0) continue
                val u=(r[0]*dx+r[3]*dy+r[6]*dz)/(depth*tx)
                val v=(r[1]*dx+r[4]*dy+r[7]*dz)/(depth*ty)
                if(abs(u)>=1 || abs(v)>=1) continue
                val sx=(1+u)*(src.w-1)*.5;val sy=(1-v)*(src.h-1)*.5
                val ix=min(src.w-2,sx.toInt());val iy=min(src.h-2,sy.toInt())
                val fx=sx-ix;val fy=sy-iy
                val p=iy*src.w+ix;val k=y*w+x
                val edge=(1-u*u)*(1-v*v)
                val ww=(edge*edge).coerceAtLeast(1e-8)
                val mix=ww/(weight[k]+ww)
                var color=-16777216
                for(shift in 0..16 step 8) {
                    val top=(pixels[p] shr shift and 255)*(1-fx)+(pixels[p+1] shr shift and 255)*fx
                    val bot=(pixels[p+src.w] shr shift and 255)*(1-fx)+(pixels[p+src.w+1] shr shift and 255)*fx
                    val sample=(top*(1-fy)+bot*fy)*gain
                    val prior=rgb[k] shr shift and 255
                    color=color or ((prior+(sample-prior)*mix).roundToInt().coerceIn(0,255) shl shift)
                }
                rgb[k]=color
                weight[k]=(weight[k]+ww).toFloat()
            }
        }
    }
    fun finish():Double {
        var covered=0.0; var area=0.0
        var previous=-1
        for(y in 0 until h) {
            val row=y*w
            val a=sin(PI*(y+.5)/h)
            area+=w*a
            var first=-1; var last=-1; var known=0
            for(x in 0 until w) if(weight[row+x]>0) {
                if(first<0) first=x
                if(last>=0 && x>last+1) bridge(row,last,x)
                last=x; known++
            }
            covered+=a*known
            if(first<0) continue
            if(known<w) bridge(row,last,first+w)
            for(gap in previous+1 until y) {
                val source=if(previous<0 || y-gap<gap-previous) row else previous*w
                rgb.copyInto(rgb,gap*w,source,source+w)
            }
            previous=y
        }
        require(previous>=0) { "没有可拼接的画面" }
        for(y in previous+1 until h) rgb.copyInto(rgb,y*w,previous*w,(previous+1)*w)
        return (covered/area).coerceIn(0.0,1.0)
    }
    private fun bridge(row:Int,left:Int,right:Int) {
        for(x in left+1 until right) {
            var color=-16777216
            for(shift in 0..16 step 8) {
                val a=rgb[row+left] shr shift and 255
                val b=rgb[row+right%w] shr shift and 255
                color=color or ((a+(b-a)*(x-left)/(right-left)) shl shift)
            }
            rgb[row+x%w]=color
        }
    }
}
