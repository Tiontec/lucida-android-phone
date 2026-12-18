package com.littlekenzy.lumencam.ui.panorama

import java.io.*
import java.util.*
import java.util.zip.*
import java.text.SimpleDateFormat
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

/** Lucida sphere v1. The archive, not the device database, is the interchange unit. */
internal object SphereIO {
    const val MAX = 512000000L
    const val META = "manifest.json"
    const val PHOTO = "panorama.jpg"
    const val THUMB = "thumb.jpg"
    fun iso() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).run {
        timeZone = TimeZone.getTimeZone("UTC")
        format(Date())
    }
    fun project(name:String, w:Int, h:Int, bytes:Long, png:Boolean=false):JSONObject =
        JSONObject().put("format","lucida-sphere").put("version",1).put("name",name)
            .put("app","澄影 Lucida Android 4.0.5").put("created",iso()).put("modified",iso())
            .put("projection","equirectangular").put("hfov",360).put("vfov",180)
            .put("width",w).put("height",h).put("panoramaBytes",bytes).put("source","image")
            .put("files",JSONObject().put("panorama",if(png) "panorama.png" else PHOTO).put("thumb",THUMB))

    fun capture(plan:Int, lens:Int, fov:Double, known:Boolean, shots:List<Shot>, width:Int, gains:List<Double>):JSONObject {
        val targets=guide(fov)
        val archive=JSONArray()
        shots.forEachIndexed { i,s ->
            archive.put(JSONObject().put("file",original(i)).put("width",s.w).put("height",s.h)
                .put("fov",s.fov).put("role",s.target?.let { targets.getOrNull(it)?.role } ?: "manual")
                .put("target",s.target ?: JSONObject.NULL).put("R",JSONArray(s.r.toList())))
        }
        val settings=JSONObject().put("method",if(plan==2) "visual-grid" else "gyro")
            .put("platform","android").put("plan",plan).put("fovLong",fov).put("fovKnown",known)
            .put("lens",lens).put("outW",width).put("targets",targets.size)
            .put("steps",targets.count { it.role=="h" }).put("rings",targets.count { it.role=="up45" })
            .put("zenith",shots.any { targets.getOrNull(it.target ?: -1)?.role=="zenith" })
            .put("nadir",shots.any { targets.getOrNull(it.target ?: -1)?.role=="nadir" })
            .put("gains",JSONArray(gains))
        return JSONObject().put("originals",archive).put("stitch",settings).put("source","camera")
    }
    fun original(i:Int)="originals/"+(i+1).toString().padStart(3,'0')+".jpg"
    fun safe(root:File,key:String):File {
        require(key.length in 1..384 && !key.contains('\\') && key.none { it.code<32 } &&
            key.split('/').let { parts -> parts.size<=12 && parts.none { it=="." || it==".." || it.isEmpty() } })
            { "文件中有无效路径" }
        return File(root,key).also { require(it.canonicalPath.startsWith(root.canonicalPath+File.separator)) }
    }
    fun copyLimited(input:InputStream,out:OutputStream,limit:Long,crc:CRC32?=null):Long {
        val buffer=ByteArray(65536)
        var total=0L
        while(true) {
            val n=input.read(buffer)
            if(n<0) break
            total+=n
            require(total<=limit) { "全景文件超过大小限制" }
            out.write(buffer,0,n)
            crc?.update(buffer,0,n)
        }
        return total
    }
    // The caller supplies a private, empty staging folder and commits only after decoding the photo.
    fun unpack(file:File,root:File):JSONObject {
        require(file.length()<=MAX+2_000_000 && root.list().isNullOrEmpty())
        var remaining=MAX
        ZipFile(file).use { zip ->
            require(zip.size() in 1..1024)
            val entries=zip.entries()
            while(entries.hasMoreElements()) {
                val e=entries.nextElement()
                if(e.isDirectory) continue
                val target=safe(root,e.name)
                require(e.method==0 || e.method==8)
                require(e.size in 0..remaining && e.compressedSize in 0..remaining)
                if(e.name==META) require(e.size<=2_000_000)
                target.parentFile!!.mkdirs()
                require(target.createNewFile())
                val crc=CRC32()
                val n=zip.getInputStream(e).use { src ->
                    target.outputStream().use { copyLimited(src,it,e.size,crc) }
                }
                require(n==e.size && crc.value==e.crc) { "全景包校验失败" }
                remaining-=max(n,e.compressedSize)
            }
        }
        val json=File(root,META)
        val meta=if(json.exists()) JSONObject(json.readText()) else JSONObject()
        require(meta.optString("format","lucida-sphere")=="lucida-sphere") { "不是澄影全景文件" }
        require(meta.optString("projection","equirectangular")=="equirectangular") { "不支持这种投影" }
        return meta
    }
    fun panorama(root:File,m:JSONObject):File {
        val declared=m.optJSONObject("files")?.optString("panorama").orEmpty()
        val names=listOf(declared,PHOTO,"panorama.jpeg","panorama.png")
        for(n in names) if(n.isNotBlank() && n!=THUMB && n!=META) safe(root,n).let { if(it.isFile) return it }
        return root.listFiles()?.firstOrNull { it.isFile && !it.name.startsWith("thumb.") &&
            it.extension.lowercase() in listOf("jpg","jpeg","png") } ?: error("全景包缺少主图")
    }
    fun pack(root:File,destination:OutputStream) {
        val files=root.walkTopDown().filter { it.isFile }.sortedBy { if(it.name==META) "" else it.path }.toList()
        require(files.size<=1024 && files.sumOf { it.length() }<=MAX) { "文件过大，请减少原片数量" }
        ZipOutputStream(BufferedOutputStream(destination)).use { zip ->
            for(f in files) {
                val key=f.relativeTo(root).invariantSeparatorsPath
                val check=CRC32()
                f.inputStream().use { input ->
                    val buf=ByteArray(65536)
                    while(true) { val n=input.read(buf); if(n<0) break; check.update(buf,0,n) }
                }
                val entry=ZipEntry(key).apply {
                    method=ZipEntry.STORED
                    size=f.length()
                    compressedSize=f.length()
                    crc=check.value
                }
                zip.putNextEntry(entry)
                f.inputStream().use { it.copyTo(zip,65536) }
                zip.closeEntry()
            }
        }
    }
}

internal data class Shot(val file:File,val w:Int,val h:Int,val fov:Double,val r:DoubleArray,val target:Int?)
internal data class Target(val yaw:Double,val pitch:Double,val role:String) {
    val r=pose(yaw,pitch)
    fun angle(view:DoubleArray) = acos((view[2]*r[2]+view[5]*r[5]+view[8]*r[8]).coerceIn(-1.0,1.0))
}

// Row-major camera-to-world; right, up and back columns. Forward is -Z.
internal fun pose(yaw:Double,pitch:Double):DoubleArray {
    val a=cos(yaw); val b=sin(yaw); val c=cos(pitch); val d=sin(pitch)
    return doubleArrayOf(a,-b*d,-b*c,0.0,c,-d,b,a*d,a*c)
}
internal fun multiply(a:DoubleArray,b:DoubleArray)=DoubleArray(9) { i ->
    val row=i/3*3; val col=i%3
    a[row]*b[col]+a[row+1]*b[col+3]+a[row+2]*b[col+6]
}
internal fun yawOf(r:DoubleArray)=atan2(-r[2],r[8])
internal fun pitchOf(r:DoubleArray)=asin((-r[5]).coerceIn(-1.0,1.0))
internal fun guide(fov:Double):List<Target> = buildList {
    require(fov in 14.0..140.0)
    val spacing=fov*0.60
    val divisions=2*ceil(45/(fov*0.8)).toInt()
    fun ring(n:Int,angle:Double,role:String) {
        repeat(n) { add(Target(2*PI*it/n,angle,role)) }
    }
    ring(max(12,ceil(360/spacing).toInt()),0.0,"h")
    for(sign in listOf(1,-1)) {
        for(i in 1 until divisions) {
            val deg=90.0*i/divisions
            val rad=Math.toRadians(deg)
            ring(max(6,ceil(360*cos(rad)/spacing).toInt()),sign*rad,
                (if(sign>0) "up" else "down")+deg.roundToInt())
        }
        ring(1,sign*PI/2,if(sign>0) "zenith" else "nadir")
    }
}
