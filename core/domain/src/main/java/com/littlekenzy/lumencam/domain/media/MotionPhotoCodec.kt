package com.littlekenzy.lumencam.domain.media

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Android Motion Photo 1.0 (+ MicroVideo v1 legacy) container codec.
 *
 * Combines a still JPEG and its motion MP4 into a **single** `.jpg` file so the photo and
 * video travel together and play natively on hold in both Lumen Cam and Android galleries
 * (Google Photos, Pixel, Samsung, Xiaomi):
 *
 * ```
 * [FF D8 SOI]
 * [APP0 / APP1 EXIF ...]
 * [APP1 XMP: GCamera:MotionPhoto="1" + Container:Directory + MicroVideoOffset]
 * [... remaining JPEG segments + scan data ... FF D9 EOI]
 * [MP4 bytes (exact length = mp4Length)]
 * ```
 *
 * Pure Kotlin / JDK stdlib so it runs and unit-tests on the JVM without Android dependencies.
 */
object MotionPhotoCodec {

    private val XMP_HEADER = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(StandardCharsets.US_ASCII)
    private val EXIF_HEADER = "Exif\u0000\u0000".toByteArray(StandardCharsets.US_ASCII)

    private val ITEM_LENGTH_REGEX = Regex(
        """Item:Semantic="MotionPhoto"[^>]*?Item:Length="(\d+)"|Item:Length="(\d+)"[^>]*?Item:Semantic="MotionPhoto"""",
        setOf(RegexOption.DOT_MATCHES_ALL),
    )
    private val GAIN_MAP_REGEX = Regex(
        """Item:Semantic="GainMap"[^>]*?Item:Length="(\d+)"|Item:Length="(\d+)"[^>]*?Item:Semantic="GainMap"""",
        setOf(RegexOption.DOT_MATCHES_ALL),
    )
    private val MICRO_VIDEO_OFFSET_REGEX = Regex("""GCamera:MicroVideoOffset="(\d+)"""")

    /**
     * Merges [jpegFile] and [mp4File] into a single Motion Photo JPEG at [output].
     *
     * @param presentationTimestampUs timestamp (µs) of the still frame inside [mp4File],
     *        or -1 if unknown.
     */
    fun embed(
        jpegFile: File,
        mp4File: File,
        output: File,
        presentationTimestampUs: Long = -1L,
    ) {
        val jpeg = jpegFile.readBytes()
        require(jpeg.size >= 4 && (jpeg[0].toInt() and 0xFF) == 0xFF && (jpeg[1].toInt() and 0xFF) == 0xD8) {
            "输入不是有效的 JPEG"
        }
        val mp4Length = mp4File.length()
        require(mp4Length > 0L) { "MP4 clip is empty" }

        // 原图是 Ultra HDR 时，增益图条目要写回新的 XMP，否则替换 XMP 后 HDR 失效
        val gainMapLength = extractXmpString(jpeg)?.let { old ->
            GAIN_MAP_REGEX.find(old)?.let { m -> m.groupValues[1].ifEmpty { m.groupValues[2] }.toLongOrNull() }
        }
        // Trim any trailing bytes after the true final JPEG EOI (FF D9) if present.
        val jpegEnd = findTrailingEoiEnd(jpeg)

        // Walk header segments so EXIF stays at the front and any existing XMP APP1 is replaced.
        var pos = 2
        var insertAt = 2
        var mpIndex: MpIndex? = null
        val skipRanges = ArrayList<IntRange>()
        while (pos + 4 <= jpegEnd) {
            if ((jpeg[pos].toInt() and 0xFF) != 0xFF) break
            var mPos = pos + 1
            while (mPos < jpegEnd && (jpeg[mPos].toInt() and 0xFF) == 0xFF) mPos++
            if (mPos >= jpegEnd) break
            val marker = jpeg[mPos].toInt() and 0xFF
            // SOS (DA) or EOI (D9): header section ends here.
            if (marker == 0xDA || marker == 0xD9) break
            // Standalone markers without length field (RST0..7, TEM).
            if (marker == 0x01 || marker in 0xD0..0xD7) {
                pos = mPos + 1
                continue
            }
            if (mPos + 2 >= jpegEnd) break
            val segLen = ((jpeg[mPos + 1].toInt() and 0xFF) shl 8) or (jpeg[mPos + 2].toInt() and 0xFF)
            val segEnd = (mPos + 1 + segLen).coerceAtMost(jpegEnd)
            val dataStart = mPos + 3

            if (marker == 0xE2 && matchesAt(jpeg, dataStart, byteArrayOf(77, 80, 70, 0))) {
                mpIndex = readMpIndex(jpeg, dataStart + 4, segEnd, jpegEnd)
            } else if (marker == 0xE0) {
                // Keep APP0 (JFIF) before XMP.
                insertAt = segEnd
            } else if (marker == 0xE1) {
                when {
                    matchesAt(jpeg, dataStart, EXIF_HEADER) -> insertAt = segEnd
                    matchesAt(jpeg, dataStart, XMP_HEADER) -> skipRanges += (pos until segEnd)
                }
            }
            pos = segEnd
        }

        val xmpXml = buildXmp(mp4Length, presentationTimestampUs, gainMapLength)
        val xmpPayload = XMP_HEADER + xmpXml.toByteArray(StandardCharsets.UTF_8)
        val xmpSegmentLen = xmpPayload.size + 2
        require(xmpSegmentLen <= 0xFFFF) { "XMP payload exceeds APP1 limit" }

        // MPF indexes the primary JPEG by absolute size and the second JPEG relative to
        // its TIFF header. XMP can be on either side of that header, so their deltas differ.
        mpIndex?.let { index ->
            val inserted = xmpSegmentLen + 2
            val grow = inserted - skipRanges.sumOf { it.last + 1 - it.first }
            val beforeTiff = (if (insertAt <= index.tiffStart) inserted else 0) -
                skipRanges.filter { it.last < index.tiffStart }.sumOf { it.last + 1 - it.first }
            index.buffer.putInt(index.entries + 4, index.primaryEnd + grow)
            index.buffer.putInt(index.entries + 24, index.primaryEnd - index.tiffStart + grow - beforeTiff)
        }

        BufferedOutputStream(FileOutputStream(output), 64 * 1024).use { out ->
            // Write JPEG up to insertAt (skipping any stripped old XMP segments)
            writeWithSkips(out, jpeg, 0, insertAt, skipRanges)
            // Write our Motion Photo APP1 XMP segment
            out.write(0xFF)
            out.write(0xE1)
            out.write((xmpSegmentLen ushr 8) and 0xFF)
            out.write(xmpSegmentLen and 0xFF)
            out.write(xmpPayload)
            // Write remaining JPEG segments + scan data + EOI
            writeWithSkips(out, jpeg, insertAt, jpegEnd, skipRanges)
            // Append raw MP4 immediately after EOI
            mp4File.inputStream().use { it.copyTo(out, 64 * 1024) }
        }
    }

    /**
     * Parses the Motion Photo XMP metadata from the leading bytes of a JPEG and returns
     * the embedded MP4 byte length (= offset from EOF), or null if not a Motion Photo.
     */
    fun findMp4Length(jpegHeadBytes: ByteArray): Long? {
        val xmp = extractXmpString(jpegHeadBytes) ?: return null
        if (!xmp.contains("MotionPhoto") && !xmp.contains("MicroVideo")) return null
        ITEM_LENGTH_REGEX.find(xmp)?.let { m ->
            val len = (m.groupValues[1].ifEmpty { m.groupValues[2] }).toLongOrNull()
            if (len != null && len > 0L) return len
        }
        MICRO_VIDEO_OFFSET_REGEX.find(xmp)?.let { m ->
            val len = m.groupValues[1].toLongOrNull()
            if (len != null && len > 0L) return len
        }
        return null
    }

    /** Convenience overload reading only the header of [file]. */
    fun findMp4Length(file: File): Long? {
        if (!file.isFile || file.length() < 64) return null
        val headSize = minOf(file.length(), 128L * 1024L).toInt()
        val buf = ByteArray(headSize)
        val read = file.inputStream().use { readFully(it, buf) }
        val len = findMp4Length(if (read == buf.size) buf else buf.copyOf(read)) ?: return null
        return if (len < file.length()) len else null
    }

    /** Extracts the embedded MP4 bytes from a Motion Photo file on disk into [outMp4]. */
    fun extractMp4(motionPhotoFile: File, outMp4: File): Boolean {
        val mp4Length = findMp4Length(motionPhotoFile) ?: return false
        val total = motionPhotoFile.length()
        if (mp4Length <= 0L || mp4Length >= total) return false
        val start = total - mp4Length
        RandomAccessFile(motionPhotoFile, "r").use { raf ->
            raf.seek(start)
            BufferedOutputStream(FileOutputStream(outMp4), 64 * 1024).use { out ->
                val buf = ByteArray(64 * 1024)
                var remaining = mp4Length
                while (remaining > 0L) {
                    val n = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    remaining -= n
                }
                if (remaining != 0L) {
                    outMp4.delete()
                    return false
                }
            }
        }
        return true
    }

    private fun extractXmpString(data: ByteArray): String? {
        if (data.size < 4 || (data[0].toInt() and 0xFF) != 0xFF || (data[1].toInt() and 0xFF) != 0xD8) return null
        var pos = 2
        while (pos + 4 <= data.size) {
            if ((data[pos].toInt() and 0xFF) != 0xFF) break
            var mPos = pos + 1
            while (mPos < data.size && (data[mPos].toInt() and 0xFF) == 0xFF) mPos++
            if (mPos >= data.size) break
            val marker = data[mPos].toInt() and 0xFF
            if (marker == 0xDA || marker == 0xD9) break
            if (marker == 0x01 || marker in 0xD0..0xD7) {
                pos = mPos + 1
                continue
            }
            if (mPos + 2 >= data.size) break
            val segLen = ((data[mPos + 1].toInt() and 0xFF) shl 8) or (data[mPos + 2].toInt() and 0xFF)
            val segEnd = (mPos + 1 + segLen).coerceAtMost(data.size)
            val dataStart = mPos + 3
            if (marker == 0xE1 && matchesAt(data, dataStart, XMP_HEADER)) {
                val xmpStart = dataStart + XMP_HEADER.size
                if (xmpStart < segEnd) {
                    return String(data, xmpStart, segEnd - xmpStart, StandardCharsets.UTF_8)
                }
            }
            pos = segEnd
        }
        return null
    }

    private data class MpIndex(val buffer: ByteBuffer, val tiffStart: Int, val entries: Int, val primaryEnd: Int)

    // Restrict edits to a bounded two-image MPF segment with a verified second JPEG.
    private fun readMpIndex(data: ByteArray, start: Int, end: Int, jpegEnd: Int): MpIndex? {
        val size = end - start
        if (size < 8) return null
        val b = ByteBuffer.wrap(data, start, size).slice()
        when (b.getShort(0).toInt()) {
            0x4949 -> b.order(ByteOrder.LITTLE_ENDIAN)
            0x4d4d -> b.order(ByteOrder.BIG_ENDIAN)
            else -> return null
        }
        if (b.getShort(2).toInt() != 42) return null
        val ifd = b.getInt(4)
        if (ifd !in 8..size - 2) return null
        val count = b.getShort(ifd).toInt() and 0xffff
        if (count > (size - ifd - 2) / 12) return null
        for (i in 0 until count) {
            val tag = ifd + 2 + i * 12
            if ((b.getShort(tag).toInt() and 0xffff) != 0xb002) continue
            if (b.getShort(tag + 2).toInt() != 7 || b.getInt(tag + 4) != 32) return null
            val table = b.getInt(tag + 8)
            if (table !in (ifd + 2 + count * 12 + 4)..(size - 32)) return null
            val offset = b.getInt(table + 24)
            if (offset !in size..(jpegEnd - start - 2)) return null
            val next = start + offset
            if (b.getInt(table + 20) != jpegEnd - next || b.getInt(table + 8) != 0) return null
            if (data[next] != 0xff.toByte() || data[next + 1] != 0xd8.toByte()) return null
            if (data[next - 2] != 0xff.toByte() || data[next - 1] != 0xd9.toByte()) return null
            return MpIndex(b, start, table, next)
        }
        return null
    }

    private fun gainMapItem(length: Long?): String = if (length == null) "" else
        "<rdf:li rdf:parseType=\"Resource\"><Container:Item Item:Mime=\"image/jpeg\" " +
            "Item:Semantic=\"GainMap\" Item:Length=\"$length\" Item:Padding=\"0\"/></rdf:li>"

    private fun hdrAttributes(length: Long?): String =
        if (length == null) "" else "xmlns:hdrgm=\"http://ns.adobe.com/hdr-gain-map/1.0/\" hdrgm:Version=\"1.0\""

    private fun buildXmp(mp4Length: Long, presentationTimestampUs: Long, gainMapLength: Long?): String = """
        |<x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="液态相机">
        | <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
        |  <rdf:Description rdf:about=""
        |    xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
        |    xmlns:Container="http://ns.google.com/photos/1.0/container/"
        |    xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
        |    GCamera:MotionPhoto="1"
        |    ${hdrAttributes(gainMapLength)}
        |    GCamera:MotionPhotoVersion="1"
        |    GCamera:MotionPhotoPresentationTimestampUs="$presentationTimestampUs"
        |    GCamera:MicroVideo="1"
        |    GCamera:MicroVideoVersion="1"
        |    GCamera:MicroVideoOffset="$mp4Length"
        |    GCamera:MicroVideoPresentationTimestampUs="$presentationTimestampUs">
        |   <Container:Directory>
        |    <rdf:Seq>
        |     <rdf:li rdf:parseType="Resource">
        |      <Container:Item
        |        Item:Mime="image/jpeg"
        |        Item:Semantic="Primary"
        |        Item:Length="0"
        |        Item:Padding="0"/>
        |     </rdf:li>
        |     ${gainMapItem(gainMapLength)}
        |     <rdf:li rdf:parseType="Resource">
        |      <Container:Item
        |        Item:Mime="video/mp4"
        |        Item:Semantic="MotionPhoto"
        |        Item:Length="$mp4Length"
        |        Item:Padding="0"/>
        |     </rdf:li>
        |    </rdf:Seq>
        |   </Container:Directory>
        |  </rdf:Description>
        | </rdf:RDF>
        |</x:xmpmeta>
    """.trimMargin()

    private fun findTrailingEoiEnd(jpeg: ByteArray): Int {
        for (i in jpeg.size - 2 downTo 2) {
            if ((jpeg[i].toInt() and 0xFF) == 0xFF && (jpeg[i + 1].toInt() and 0xFF) == 0xD9) {
                return i + 2
            }
        }
        return jpeg.size
    }

    private fun matchesAt(data: ByteArray, offset: Int, prefix: ByteArray): Boolean {
        if (offset < 0 || offset + prefix.size > data.size) return false
        for (i in prefix.indices) {
            if (data[offset + i] != prefix[i]) return false
        }
        return true
    }

    private fun writeWithSkips(
        out: BufferedOutputStream,
        data: ByteArray,
        from: Int,
        to: Int,
        skips: List<IntRange>,
    ) {
        var cursor = from
        for (skip in skips) {
            if (skip.last < cursor || skip.first >= to) continue
            val s = maxOf(skip.first, cursor)
            if (s > cursor) out.write(data, cursor, s - cursor)
            cursor = minOf(skip.last + 1, to)
        }
        if (cursor < to) out.write(data, cursor, to - cursor)
    }

    private fun readFully(input: InputStream, buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) {
            val n = input.read(buf, total, buf.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }
}
