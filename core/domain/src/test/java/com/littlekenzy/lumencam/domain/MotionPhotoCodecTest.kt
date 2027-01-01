package com.littlekenzy.lumencam.domain

import com.littlekenzy.lumencam.domain.media.MotionPhotoCodec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MotionPhotoCodecTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun fakeJpeg(withExif: Boolean = true): ByteArray {
        val out = ByteArrayOutputStream()
        // SOI
        out.write(0xFF); out.write(0xD8)
        if (withExif) {
            // Minimal APP1 EXIF segment
            val exif = "Exif\u0000\u0000MM\u0000*\u0000\u0000\u0000\u0008".toByteArray(Charsets.ISO_8859_1)
            val len = exif.size + 2
            out.write(0xFF); out.write(0xE1)
            out.write((len ushr 8) and 0xFF); out.write(len and 0xFF)
            out.write(exif)
        }
        // SOS + dummy scan data + EOI
        out.write(0xFF); out.write(0xDA)
        out.write(0x00); out.write(0x04); out.write(0x00); out.write(0x00)
        out.write(byteArrayOf(0x11, 0x22, 0x33, 0x44))
        out.write(0xFF); out.write(0xD9)
        return out.toByteArray()
    }

    @Test
    fun embedAndExtractRoundTripsMp4AndPreservesExif() {
        val jpegFile = tmp.newFile("still.jpg").apply { writeBytes(fakeJpeg(withExif = true)) }
        val mp4Payload = byteArrayOf(0x00, 0x00, 0x00, 0x18, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte()) +
            ByteArray(2048) { (it * 7).toByte() }
        val mp4File = tmp.newFile("clip.mp4").apply { writeBytes(mp4Payload) }
        val merged = tmp.newFile("merged_MP.jpg")

        MotionPhotoCodec.embed(jpegFile, mp4File, merged, presentationTimestampUs = 1_450_000L)

        // Merged file starts with SOI, keeps EXIF, contains XMP MotionPhoto length
        val mergedBytes = merged.readBytes()
        assertEquals(0xFF, mergedBytes[0].toInt() and 0xFF)
        assertEquals(0xD8, mergedBytes[1].toInt() and 0xFF)
        assertEquals(mp4Payload.size.toLong(), MotionPhotoCodec.findMp4Length(merged))

        // Extracted MP4 matches byte-for-byte
        val extracted = tmp.newFile("extracted.mp4")
        assertTrue(MotionPhotoCodec.extractMp4(merged, extracted))
        assertArrayEquals(mp4Payload, extracted.readBytes())
    }

    @Test
    fun plainJpegReturnsNullLength() {
        val jpegFile = tmp.newFile("plain.jpg").apply { writeBytes(fakeJpeg()) }
        assertNull(MotionPhotoCodec.findMp4Length(jpegFile))
    }

    @Test
    fun gainMapAndMpIndexSurviveLivePhotoEmbedding() {
        val gain = fakeJpeg(withExif = false)
        val scan = fakeJpeg(withExif = false).drop(2).toByteArray()
        val clip = tmp.newFile("clip.mp4").apply { writeBytes(ByteArray(256) { it.toByte() }) }
        val image = tmp.newFile("gain.jpg")
        val output = tmp.newFile("motion.jpg")
        fun segment(marker: Int, data: ByteArray) =
            byteArrayOf(-1, marker.toByte(), ((data.size + 2) shr 8).toByte(), (data.size + 2).toByte()) + data
        val xml = "http://ns.adobe.com/xap/1.0/\u0000" +
            """<Container:Item Item:Semantic="GainMap" Item:Length="${gain.size}"/>"""
        val xmp = segment(0xe1, xml.toByteArray())
        for (order in listOf(ByteOrder.BIG_ENDIAN, ByteOrder.LITTLE_ENDIAN)) {
            for (xmpFirst in listOf(true, false)) {
                val tiff = ByteBuffer.allocate(58).order(order)
                tiff.putShort((if (order == ByteOrder.BIG_ENDIAN) 0x4d4d else 0x4949).toShort())
                tiff.putShort(42).putInt(8).putShort(1)
                tiff.putShort(0xb002.toShort()).putShort(7).putInt(32).putInt(26).putInt(0)
                val primaryEnd = 2 + xmp.size + 8 + tiff.capacity() + scan.size
                tiff.putInt(30, primaryEnd)
                tiff.putInt(46, gain.size)
                tiff.putInt(50, primaryEnd - 10 - (if (xmpFirst) xmp.size else 0))
                val mpf = segment(0xe2, "MPF\u0000".toByteArray() + tiff.array())
                val header = if (xmpFirst) xmp + mpf else mpf + xmp
                image.writeBytes(byteArrayOf(-1, -40) + header + scan + gain)
                MotionPhotoCodec.embed(image, clip, output)
                val result = output.readBytes()
                val text = String(result, Charsets.ISO_8859_1)
                assertTrue(text.contains("""Item:Semantic="GainMap" Item:Length="${gain.size}""""))
                val base = text.indexOf("MPF\u0000") + 4
                val bytes = ByteBuffer.wrap(result).order(order)
                val gainAt = result.size - clip.length().toInt() - gain.size
                assertEquals(gainAt, bytes.getInt(base + 30))
                assertEquals(gainAt, base + bytes.getInt(base + 50))
                assertArrayEquals(gain, result.copyOfRange(gainAt, gainAt + gain.size))
                assertEquals(clip.length(), MotionPhotoCodec.findMp4Length(output))
            }
        }
    }
}
