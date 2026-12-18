package com.littlekenzy.lumencam.ui.panorama

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import java.io.*
import java.util.UUID
import kotlin.math.*
import org.json.JSONObject

internal fun imageBounds(file:File):Pair<Int,Int> {
    val opt=BitmapFactory.Options().apply { inJustDecodeBounds=true }
    BitmapFactory.decodeFile(file.path,opt)
    require(opt.outWidth in 2..65536 && opt.outHeight in 2..65536) { "图片无法读取或尺寸超限" }
    return opt.outWidth to opt.outHeight
}
internal fun decode(file:File,limit:Int):Bitmap {
    val (w,h)=imageBounds(file)
    var sample=1
    while(max(w,h)/sample > limit*1.32) sample*=2
    val raw=BitmapFactory.decodeFile(file.path,BitmapFactory.Options().apply { inSampleSize=sample })
        ?: error("照片读取失败")
    val angle=runCatching { ExifInterface(file).rotationDegrees }.getOrDefault(0)
    val scale=min(1f,limit.toFloat()/max(raw.width,raw.height))
    if(angle==0 && scale==1f) return raw
    val transform=Matrix().apply { postRotate(angle.toFloat());postScale(scale,scale) }
    return Bitmap.createBitmap(raw,0,0,raw.width,raw.height,transform,true).also { if(it!==raw) raw.recycle() }
}
internal fun Bitmap.jpeg(file:File,q:Int=93) {
    file.parentFile!!.mkdirs()
    file.outputStream().buffered().use { check(compress(Bitmap.CompressFormat.JPEG,q,it)) }
}
internal fun Bitmap.raster() = Raster(width,height,IntArray(width*height).also {
    getPixels(it,0,width,0,0,width,height)
})
internal fun File.readMeta()=JSONObject(resolve(SphereIO.META).readText())
internal fun File.writeMeta(json:JSONObject) {
    val tmp=resolve(".lucida-tmp-"+UUID.randomUUID())
    tmp.writeText(json.toString())
    check(tmp.renameTo(resolve(SphereIO.META)))
}
internal data class Project(val dir:File,val meta:JSONObject) {
    val name:String get()=meta.optString("name","全景")
    val photo:File get()=SphereIO.panorama(dir,meta)
    val count:Int get()=meta.optJSONArray("originals")?.length() ?: 0
    val draft:Boolean get()=dir.name.startsWith("draft-")
    fun frames():List<Shot> {
        val parts=meta.getJSONArray("originals")
        val fov=meta.getJSONObject("stitch").getDouble("fovLong")
        val size=guide(fov).size
        require(parts.length() in 1..800)
        return List(parts.length()) { i ->
            val frame=parts.getJSONObject(i)
            val file=SphereIO.safe(dir,frame.getString("file"))
            val (w,h)=imageBounds(file)
            require(max(w,h)<=3072)
            val array=frame.getJSONArray("R")
            require(array.length()==9)
            val r=DoubleArray(9) { array.getDouble(it).also { v -> require(abs(v)<=1.01) } }
            for(col in 0..2) require((0..2).sumOf { r[3*it+col].pow(2) } in 0.95..1.05)
            val target=frame.optInt("target",-1).takeIf { it in 0 until size }
            Shot(file,w,h,frame.optDouble("fov",fov).takeIf { it in 14.0..140.0 } ?: fov,r,target)
        }
    }
}

internal class SphereLibrary(val context:Context) {
    private val base=context.noBackupFilesDir.resolve("panoramas").apply { mkdirs() }
    fun newDraft()=base.resolve("draft-"+UUID.randomUUID()).apply { mkdirs() }
    fun list()=base.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }
        .sortedByDescending { it.resolve(SphereIO.META).lastModified() }
        .mapNotNull { dir -> runCatching { Project(dir,dir.readMeta()) }.getOrNull() }
    private fun save(block:(File)->JSONObject):Project {
        val dir=base.resolve(".partial-"+UUID.randomUUID())
        check(dir.mkdir())
        try {
            val json=block(dir)
            val photo=SphereIO.panorama(dir,json)
            val (w,h)=imageBounds(photo)
            require(abs(w-2*h)<=max(2,h/25)) { "请使用 2:1 等距柱状全景图或澄影 .sphere 文件" }
            val small=decode(photo,640)
            val thumb=Bitmap.createScaledBitmap(small,320,160,true)
            thumb.jpeg(dir.resolve(SphereIO.THUMB),82)
            if(small!==thumb) small.recycle()
            thumb.recycle()
            dir.writeMeta(json)
            val dest=base.resolve("p-"+UUID.randomUUID())
            check(dir.renameTo(dest))
            return Project(dest,json)
        } finally { if(dir.exists()) dir.deleteRecursively() }
    }
    fun load(uri:Uri):Project {
        val cr=context.contentResolver
        val name=runCatching {
            cr.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
                if(it.moveToFirst()) it.getString(0)?.substringBeforeLast('.') else null
            }
        }.getOrNull()?.take(60) ?: "导入全景"
        val tmp=File.createTempFile("lucida-",".input",context.cacheDir)
        try {
            requireNotNull(cr.openInputStream(uri)).use { input ->
                tmp.outputStream().use { SphereIO.copyLimited(input,it,SphereIO.MAX+2_000_000) }
            }
            val zip=tmp.inputStream().use { it.read()==80 && it.read()==75 }
            return save { dir ->
                val old=if(zip) SphereIO.unpack(tmp,dir) else JSONObject()
                val source=if(zip) SphereIO.panorama(dir,old) else tmp
                val magic=source.inputStream().use { it.read()*256+it.read() }
                val png=magic==0x8950
                val image=dir.resolve(if(png) "panorama.png" else SphereIO.PHOTO)
                if(source!=image) {
                    require(!image.exists())
                    if(png || magic==0xffd8) {
                        if(zip) check(source.renameTo(image)) else source.copyTo(image)
                    } else {
                        val decoded=decode(source,4096)
                        decoded.jpeg(image);decoded.recycle()
                    }
                }
                val (w,h)=imageBounds(image)
                val m=SphereIO.project(old.optString("name").ifBlank { name }.take(60),w,h,image.length(),png)
                for(k in old.keys()) if(!m.has(k) || k in listOf("created","source","app","version")) m.put(k,old.get(k))
                m
            }
        } finally { tmp.delete() }
    }
    fun stitch(plan:Int,lens:Int,fov:Double,known:Boolean,shots:List<Shot>,width:Int,progress:(Int)->Unit):Project {
        require(shots.size in 3..800) { "至少拍摄 3 张" }
        require(shots.sumOf { it.file.length() }<480000000L) { "原片总量过大，请减少照片数量" }
        val blend=SphericalBlend(width)
        shots.forEachIndexed { i,s ->
            progress(i*88/shots.size)
            val bmp=decode(s.file, min(2048,width/2))
            val data=bmp.raster()
            bmp.recycle()
            blend.add(data,s.r,s.fov) { if(Thread.interrupted()) throw InterruptedException() }
        }
        progress(89)
        val coverage=blend.finish()
        return save { dir ->
            val image=dir.resolve(SphereIO.PHOTO)
            val bitmap=Bitmap.createBitmap(blend.rgb,width,width/2,Bitmap.Config.ARGB_8888)
            bitmap.jpeg(image)
            bitmap.recycle()
            val m=SphereIO.project("全景 "+SphereIO.iso().take(16).replace("T"," "),width,width/2,image.length())
            m.put("coverage",coverage)
            val capture=SphereIO.capture(plan,lens,fov,known,shots,width,blend.exposure)
            for(key in capture.keys()) m.put(key,capture.get(key))
            shots.forEachIndexed { i,s ->
                progress(91+i*8/shots.size)
                s.file.copyTo(dir.resolve(SphereIO.original(i)))
            }
            m
        }
    }
    fun export(project:Project,format:String,uri:Uri) {
        if(format=="sphere") {
            project.dir.writeMeta(JSONObject(project.meta.toString()).put("modified",SphereIO.iso()))
            requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).use { SphereIO.pack(project.dir,it) }
        } else {
            val photo=project.photo
            val tmp=File.createTempFile("pano-",".jpg",context.cacheDir)
            try {
                if(photo.extension=="jpg" && format=="jpg") photo.copyTo(tmp,true) else {
                    val bmp=decode(photo,4096)
                    if(format=="planet") {
                        val out=planet(bmp.raster());bmp.recycle()
                        out.jpeg(tmp);out.recycle()
                    } else { bmp.jpeg(tmp);bmp.recycle() }
                }
                if(format!="planet") {
                    val (w,h)=imageBounds(tmp)
                    val xmp="""<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description rdf:about="" xmlns:GPano="http://ns.google.com/photos/1.0/panorama/" GPano:UsePanoramaViewer="True" GPano:ProjectionType="equirectangular" GPano:FullPanoWidthPixels="$w" GPano:FullPanoHeightPixels="$h" GPano:CroppedAreaImageWidthPixels="$w" GPano:CroppedAreaImageHeightPixels="$h" GPano:CroppedAreaLeftPixels="0" GPano:CroppedAreaTopPixels="0"/></rdf:RDF></x:xmpmeta>"""
                    ExifInterface(tmp).apply { setAttribute(ExifInterface.TAG_XMP,xmp);saveAttributes() }
                }
                requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).use { dst ->
                    tmp.inputStream().use { it.copyTo(dst) }
                }
            } finally { tmp.delete() }
        }
    }
    private fun planet(src:Raster):Bitmap {
        val n=min(2048,src.w)
        val data=IntArray(n*n) { i ->
            val x=(i%n-n*.5)/(.28*n);val y=(i/n-n*.5)/(.28*n)
            val u=((.5+atan2(x,-y)/(2*PI))*src.w).toInt()%src.w
            val v=((1-2*atan(hypot(x,y))/PI)*src.h).toInt().coerceIn(0,src.h-1)
            src.pixels[v*src.w+u]
        }
        return Bitmap.createBitmap(data,n,n,Bitmap.Config.ARGB_8888)
    }
}
