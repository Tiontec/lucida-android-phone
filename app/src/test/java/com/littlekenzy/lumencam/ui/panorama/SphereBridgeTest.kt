package com.littlekenzy.lumencam.ui.panorama

import java.awt.image.BufferedImage
import java.io.*
import java.util.zip.*
import javax.imageio.ImageIO
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

private val bridge=File("build/sphere-bridge")
private fun fixture(dir:File) {
    val targets=guide(67.0)
    val shots=targets.mapIndexed { i,target ->
        val file=dir.resolve(SphereIO.original(i))
        file.parentFile.mkdirs()
        val image=BufferedImage(48,64,BufferedImage.TYPE_INT_RGB)
        for(y in 0..63) for(x in 0..47) image.setRGB(x,y,((i*7) shl 16) or (x shl 10) or (y*4))
        ImageIO.write(image,"jpg",file)
        Shot(file,48,64,67.0,target.r,i)
    }
    val blend=SphericalBlend(320)
    for(s in shots) {
        val image=ImageIO.read(s.file)
        blend.add(Raster(48,64,image.getRGB(0,0,48,64,null,0,48)),s.r,s.fov)
    }
    val area=blend.finish()
    assertTrue("coverage="+area,area>.99)
    val photo=dir.resolve("panorama.jpg")
    val img=BufferedImage(320,160,BufferedImage.TYPE_INT_RGB)
    img.setRGB(0,0,320,160,blend.rgb,0,320)
    ImageIO.write(img,"jpg",photo)
    photo.copyTo(dir.resolve("thumb.jpg"),true)
    val meta=SphereIO.project("澄影 · 环视",320,160,photo.length()).put("coverage",area)
    val st=SphereIO.capture(1,1,67.0,true,shots,320,blend.exposure)
    for(key in st.keys()) meta.put(key,st.get(key))
    dir.resolve("manifest.json").writeText(meta.toString())
}

class SphereBridgeTest {

    @Test fun movingForegroundAndDifferentBrightness() {
        val blend=SphericalBlend(360)
        val first=IntArray(120*160) { 0xff787878.toInt() }
        val second=IntArray(120*160) { 0xff646464.toInt() }
        for(y in 65..95) for(x in 47..73) second[y*120+x]=0xffff0000.toInt()
        blend.add(Raster(120,160,first),pose(0.0,0.0),67.0)
        blend.add(Raster(120,160,second),pose(0.0,0.0),67.0)
        assertEquals(1.2,blend.exposure.last(),.02)
        val pixel=blend.rgb[90*360+180]
        assertTrue(kotlin.math.abs((pixel shr 16 and 255)-(pixel and 255))<15)
    }

    @Test fun exportAndroid() {
        val dir=bridge.resolve("android")
        dir.deleteRecursively()
        fixture(dir)
        val result=bridge.resolve("android.sphere")
        result.outputStream().use { SphereIO.pack(dir,it) }
        ZipFile(result).use { z -> assertTrue(z.entries().asSequence().all { it.method==0 }) }
        val dest=File.createTempFile("sphere","out").also { it.delete();it.mkdir() }
        try {
            val m=SphereIO.unpack(result,dest)
            assertEquals("lucida-sphere",m.getString("format"))
            assertEquals("澄影 · 环视",m.getString("name"))
            assertEquals(28,m.getJSONArray("originals").length())
        } finally { dest.deleteRecursively() }
    }
    @Test fun noGyroAndFlatWall() {
        val pattern=IntArray(10800) { ((it*67 xor (it/90*431)) and 255)*65793 }
        val moved=IntArray(pattern.size) { pattern[(it+4+180)%pattern.size] }
        assertEquals(4 to -2,trackFrame(pattern,moved))
        assertNull(trackFrame(IntArray(10800),IntArray(10800)))
    }
    @Test fun positionsAndSeam() {
        for(f in listOf(14.0,35.0,67.0,120.0)) {
            val t=guide(f)
            assertTrue(t.size<=800)
            assertTrue(t.any { it.role=="zenith" })
            assertEquals("nadir",t.last().role)
            t.forEach { assertTrue(it.angle(it.r)<1e-6) }
        }
        val blend=SphericalBlend(360)
        blend.add(Raster(12,16,IntArray(192){0xff00ff00.toInt()}),pose(PI,0.0),67.0)
        assertEquals(0xff00ff00.toInt(),blend.rgb[90*360])
        assertEquals(blend.rgb[90*360],blend.rgb[91*360-1])
        assertEquals(0,blend.rgb[90*360+180])
        assertTrue(blend.finish() in .04..0.15)
    }
    @Test fun rejectInvalidArchives() {
        for(name in listOf("../escape","/absolute","manifest.json")) {
            val tmp=File.createTempFile("bad","zip")
            val dest=File(tmp.path+"-dir").apply { mkdir() }
            try {
                ZipOutputStream(tmp.outputStream()).use {
                    it.putNextEntry(ZipEntry(name));it.write("""{"format":"wrong"}""".toByteArray());it.closeEntry()
                }
                assertTrue(runCatching { SphereIO.unpack(tmp,dest) }.isFailure)
            } finally { dest.deleteRecursively();tmp.delete() }
        }
    }
}

class SphereReturnTest {
    @Test fun readSwiftExport() {
        val file=bridge.resolve("swift.sphere")
        if(System.getenv("GITHUB_ACTIONS")!="true") org.junit.Assume.assumeTrue(file.exists())
        val dest=bridge.resolve("returned")
        dest.deleteRecursively();dest.mkdir()
        val m=SphereIO.unpack(file,dest)
        assertEquals("iOS → Android",m.getString("name"))
        assertEquals("equirectangular",m.getString("projection"))
        val image=SphereIO.panorama(dest,m)
        assertEquals(320,ImageIO.read(image).width)
        assertEquals(160,ImageIO.read(image).height)
        assertArrayEquals(bridge.resolve("android/panorama.jpg").readBytes(),image.readBytes())
        val originals=m.getJSONArray("originals")
        val t=guide(m.getJSONObject("stitch").getDouble("fovLong"))
        assertEquals(t.size,originals.length())
        for(i in t.indices) {
            val frame=originals.getJSONObject(i)
            val jpeg=SphereIO.safe(dest,frame.getString("file"))
            assertArrayEquals(bridge.resolve("android/"+SphereIO.original(i)).readBytes(),jpeg.readBytes())
            val rotation=frame.getJSONArray("R")
            assertTrue(t[i].angle(DoubleArray(9){rotation.getDouble(it)})<1e-5)
        }
    }
}
