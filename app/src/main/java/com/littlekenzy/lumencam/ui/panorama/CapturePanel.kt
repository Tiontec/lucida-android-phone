package com.littlekenzy.lumencam.ui.panorama

import android.graphics.Canvas as NativeCanvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Color as Ink
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.math.*

internal val sun=Color(0xFFFFD354)

@Composable internal fun PanoButton(label:String,active:Boolean=false,enabled:Boolean=true,onClick:()->Unit) {
    Surface(onClick=onClick,enabled=enabled,shape=CircleShape,
        color=if(active) sun else Color(0xD92E3037),contentColor=when {
            !enabled -> Color.Gray
            active -> Color.Black
            else -> Color.White
        }) {
        Text(label,Modifier.padding(horizontal=13.dp,vertical=10.dp),fontSize=14.sp)
    }
}

@Composable
internal fun CapturePanel(session:PanoSession,leave:()->Unit) {
    val s=session
    var prompt by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    fun back() {
        when {
            s.progress>=0 -> s.cancel()
            s.busy -> Unit
            s.shots.isEmpty() -> leave()
            else -> { s.automatic=false;prompt=true }
        }
    }
    BackHandler { back() }
    LifecycleResumeEffect(s) {
        s.start()
        onPauseOrDispose { s.pause() }
    }
    DisposableEffect(s) { onDispose { s.dispose() } }
    val count=s.shots.size
    val used=remember(s.shots){ s.taken }
    val nearest=if(s.plan==2) s.targets.indices.firstOrNull { it !in used } else s.nearest()
    val target=nearest?.let { s.targets[it] }
    val distance=target?.let { Math.toDegrees(it.angle(s.r)) } ?: 0.0
    val hint=when {
        s.progress>=0 -> "拼接中 · "+s.progress+"%"
        s.align -> "将首帧与实景重合，再点「对齐」"
        !s.ready -> "相机准备中…"
        count==0 -> "竖握手机，水平对准正前方，点快门开始"
        nearest==null -> "已拍齐，可以完成或继续补拍"
        distance<=min(4.0,s.fov*.12) -> if(s.automatic) "对准后保持稳定，自动拍摄" else "已对齐，点快门"
        else -> {
            val dy=target!!.pitch-pitchOf(s.r)
            val dx=target.yaw-yawOf(s.r)
            val turn=if(abs(dy)>.15) (if(dy>0) "抬高" else "降低") else if(sin(dx)>=0) "向右" else "向左"
            turn+" · 距目标 "+distance.roundToInt()+"°"+if(s.plan==2) " · 漂移时点定位" else ""
        }
    }
    Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(horizontal=10.dp),horizontalArrangement=Arrangement.SpaceBetween,
            verticalAlignment=Alignment.CenterVertically) {
            PanoButton("返回"){ back() }
            Text("已拍 "+count+" 张 · "+used.size+"/"+s.targets.size,color=Color.White,fontSize=14.sp)
            PanoButton("完成",true,count>=3 && !s.busy) { s.automatic=false;confirm=true }
        }
        Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
            Box(Modifier.aspectRatio(.75f).clipToBounds()) {
                AndroidView(factory={ s.preview },modifier=Modifier.fillMaxSize())
                Canvas(Modifier.fillMaxSize()) {
                    drawGuide(drawContext.canvas.nativeCanvas,s,size.width,size.height,density,nearest,used)
                }
            }
            if(s.progress>=0) Column(Modifier.fillMaxSize().background(Color.Black.copy(alpha=.8f)),
                verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
                CircularProgressIndicator(color=sun)
                Text(hint,Modifier.padding(14.dp),color=Color.White)
                PanoButton("取消拼接"){ s.cancel() }
            }
        }
        Text(hint,Modifier.padding(6.dp),fontSize=14.sp,color=sun)
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            lensNames.forEachIndexed { index,label ->
                PanoButton(if(index==2) "长焦 / 2×" else label,s.lens==index,
                    count==0 && !s.busy && (index==1 || s.ratios[index]!=1f)) { s.selectLens(index) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=10.dp),
            horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            PanoButton("撤销",false,count>0 && !s.busy){ s.undo() }
            Surface(onClick={ s.take() },enabled=s.ready && !s.busy && !s.align,shape=CircleShape,
                modifier=Modifier.size(72.dp).border(3.dp,Color.White,CircleShape).padding(6.dp),
                color=if(s.busy || !s.ready || s.align) Color.Gray else Color.White) {
                Box(contentAlignment=Alignment.Center) { Text("拍摄",color=Color.Black,fontSize=13.sp) }
            }
            when {
                s.align -> PanoButton("对齐",true,s.ready){ s.calibrate() }
                s.plan==2 -> PanoButton("定位",false,count>0 && !s.busy){ s.calibrate() }
                else -> PanoButton(if(s.automatic) "自动" else "手动",s.automatic,!s.busy){s.automatic=!s.automatic}
            }
        }
    }
    if(s.error.isNotEmpty()) AlertDialog(onDismissRequest={s.error=""},title={Text("全景拍摄")},
        text={Text(s.error)},confirmButton={ TextButton(onClick={s.error=""}) {Text("知道了")} })
    if(prompt) AlertDialog(onDismissRequest={prompt=false},title={Text("保留全景草稿？")},
        text={Text("已保存 "+count+" 张原片，可从全景列表继续拍摄。")},
        confirmButton={TextButton(onClick=leave){Text("保留并退出")}},
        dismissButton={TextButton(onClick={prompt=false}){Text("继续拍摄")}})
    if(confirm) AlertDialog(onDismissRequest={confirm=false},title={Text("拼接球形全景")},
        text={Column {
            val gaps = s.targets.filterIndexed { i, _ -> i !in used }
            Text("已覆盖 "+used.size+" / "+s.targets.size+" 个目标。")
            if (gaps.isNotEmpty()) {
                val below = gaps.count { it.pitch < -.20 }
                val above = gaps.count { it.pitch > .20 }
                Text("建议补拍 · 上方 $above · 水平 ${gaps.size-below-above} · 下方 $below")
                Text("未拍区域只会平滑填色，不能还原景物。")
            }
            Text("输出宽度",Modifier.padding(vertical=12.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                listOf(2048,3072,4096).forEach { w -> PanoButton(w.toString(),s.width==w){s.width=w} }
            }
        }},confirmButton={TextButton(onClick={confirm=false;s.finish()}){Text("开始拼接")}},
        dismissButton={TextButton(onClick={confirm=false}){Text("继续补拍")}})
}

private fun drawGuide(c:NativeCanvas,s:PanoSession,w:Float,h:Float,dp:Float,nearest:Int?,used:Set<Int>) {
    val view=s.r
    val focal=h*.5/tan(Math.toRadians(s.fov)*.5)
    val ink=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val gold=Ink.rgb(255,212,66)
    val orange=Ink.rgb(255,132,32)
    val centerX=w*.5f;val centerY=h*.5f
    if(s.align && s.frozen.isNotEmpty()) {
        ink.alpha=128;c.drawBitmap(s.frozen.first(),null,RectF(0f,0f,w,h),ink)
        return
    }
    fun plane(rot:DoubleArray,angle:Double):FloatArray? {
        val t=tan(Math.toRadians(angle)*.5)
        val dst=FloatArray(8)
        for(k in 0..3) {
            val a=if(k==0 || k==3) -.75*t else .75*t
            val b=if(k<2) t else -t
            val x=rot[0]*a+rot[1]*b-rot[2]
            val y=rot[3]*a+rot[4]*b-rot[5]
            val z=rot[6]*a+rot[7]*b-rot[8]
            val depth=-(view[2]*x+view[5]*y+view[8]*z)
            if(depth<.06) return null
            dst[2*k]=centerX+(focal*(view[0]*x+view[3]*y+view[6]*z)/depth).toFloat()
            dst[2*k+1]=centerY-(focal*(view[1]*x+view[4]*y+view[7]*z)/depth).toFloat()
        }
        return dst
    }
    fun outline(q:FloatArray,color:Int) {
        ink.style=Paint.Style.STROKE;ink.color=color;ink.strokeWidth=2*dp
        val path=Path()
        path.moveTo(q[0],q[1])
        for(k in 1..3) path.lineTo(q[k*2],q[k*2+1])
        path.close();c.drawPath(path,ink)
    }
    if(s.plan!=0) s.shots.forEachIndexed { i,shot ->
        val q=plane(shot.r,shot.fov) ?: return@forEachIndexed
        val b=s.frozen.getOrNull(i) ?: return@forEachIndexed
        val x=b.width.toFloat();val y=b.height.toFloat()
        val m=Matrix()
        if(m.setPolyToPoly(floatArrayOf(0f,0f,x,0f,x,y,0f,y),0,q,0,4)) {
            ink.alpha=156;c.drawBitmap(b,m,ink)
            outline(q,if(s.plan==2) orange else gold)
        }
    }
    for((i,target) in s.targets.withIndex()) {
        val r=target.r
        val x=-(view[0]*r[2]+view[3]*r[5]+view[6]*r[8])
        val y=view[1]*r[2]+view[4]*r[5]+view[7]*r[8]
        val z=view[2]*r[2]+view[5]*r[5]+view[8]*r[8]
        val a=x*focal/max(.01,z);val b=y*focal/max(.01,z)
        val outside=z<.01 || abs(a)>centerX-19*dp || abs(b)>centerY-19*dp
        if(outside && i!=nearest) continue
        val angle=if(abs(a)+abs(b)<.1) 0.0 else atan2(b,a)
        val radius=min((centerX-20*dp)/max(.001,abs(cos(angle))),(centerY-20*dp)/max(.001,abs(sin(angle))))
        val px=centerX+(if(outside) radius*cos(angle) else a).toFloat()
        val py=centerY+(if(outside) radius*sin(angle) else b).toFloat()
        if(s.plan==2 && !outside && i !in used) plane(r,s.fov)?.let { outline(it,Ink.WHITE) }
        ink.style=Paint.Style.STROKE;ink.strokeWidth=2*dp
        ink.color=when { i in used -> Ink.rgb(87,242,140);i==nearest -> gold;else -> Ink.WHITE }
        c.drawCircle(px,py,(if(i==nearest) 15 else 9)*dp,ink)
        if(outside || i in used) {
            c.save();c.translate(px,py)
            if(outside) c.rotate(Math.toDegrees(angle).toFloat())
            if(outside) {
                c.drawLine(-4*dp,-6*dp,4*dp,0f,ink);c.drawLine(4*dp,0f,-4*dp,6*dp,ink)
            } else {
                c.drawLine(-5*dp,0f,-1*dp,4*dp,ink);c.drawLine(-1*dp,4*dp,6*dp,-4*dp,ink)
            }
            c.restore()
        }
    }
    ink.style=Paint.Style.FILL;ink.color=Ink.BLACK;c.drawCircle(centerX,centerY,5*dp,ink)
    ink.color=Ink.WHITE;c.drawCircle(centerX,centerY,3*dp,ink)
}
