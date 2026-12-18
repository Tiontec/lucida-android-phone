package com.littlekenzy.lumencam.ui.gallery

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.exifinterface.media.ExifInterface
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.littlekenzy.lumencam.designsystem.glass.PhotoGlassHost
import com.littlekenzy.lumencam.designsystem.glass.liquidGlass
import com.littlekenzy.lumencam.designsystem.theme.CameraGlassTheme
import com.littlekenzy.lumencam.designsystem.theme.LumenColors
import com.littlekenzy.lumencam.domain.model.MediaItem
import com.littlekenzy.lumencam.domain.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

internal fun dimensionsLabel(w: Int, h: Int): String? {
    if (w <= 0 || h <= 0) return null
    var a = w
    var b = h
    while (b != 0) {
        val r = a % b
        a = b
        b = r
    }
    val direction = when {
        w == h -> "方形"
        w > h -> "横向"
        else -> "纵向"
    }
    val ratio = if (maxOf(w, h) / a <= 100) "${w/a}:${h/a}" else "%.2f:1".format(Locale.US, w.toDouble()/h)
    return "$direction · $ratio"
}

internal fun exposureLabel(s: Double): String? = when {
    !s.isFinite() || s <= 0 -> null
    s <= .25 && 1 / s < 1_000_000 && kotlin.math.abs(1 / s - (1 / s).roundToInt()) < .05 ->
        "1/${(1 / s).roundToInt()} 秒"
    else -> "${s.toBigDecimal().stripTrailingZeros().toPlainString()} 秒"
}

private fun readDetails(context: Context, item: MediaItem): Map<String, String> {
    val uri = Uri.parse(item.uri)
    val result = linkedMapOf<String, String>()
    if (Build.VERSION.SDK_INT >= 29) runCatching {
        val path = MediaStore.MediaColumns.RELATIVE_PATH
        context.contentResolver.query(uri, arrayOf(path), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(cursor.getColumnIndexOrThrow(path))
                ?.trim('/')?.takeIf { it.isNotBlank() }?.let { result["文件夹"] = it }
        }
    }
    // Optional tags only. Do not infer a camera or location for a screenshot.
    if (item.type == MediaType.PHOTO) runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val exif = ExifInterface(input)
            fun text(tag: String) = exif.getAttribute(tag)?.trim()?.take(100)?.takeIf { it.isNotBlank() }
            fun number(tag: String) = exif.getAttributeDouble(tag, 0.0).takeIf { it > 0 && it.isFinite() }
            val make = text(ExifInterface.TAG_MAKE)
            val model = text(ExifInterface.TAG_MODEL)
            val camera = if (make != null && model?.startsWith(make, true) == true) model
                else listOfNotNull(make, model).joinToString(" ")
            if (camera.isNotBlank()) result["相机"] = camera
            text(ExifInterface.TAG_LENS_MODEL)?.let { result["镜头"] = it }
            number(ExifInterface.TAG_FOCAL_LENGTH)?.let { result["焦距"] = "%.1f 毫米".format(Locale.US, it) }
            number(ExifInterface.TAG_F_NUMBER)?.let { result["光圈"] = "ƒ/%.1f".format(Locale.US, it) }
            number(ExifInterface.TAG_EXPOSURE_TIME)?.let(::exposureLabel)?.let { result["快门"] = it }
            number(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.let { result["感光度"] = "ISO ${it.toInt()}" }
        }
    } else runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            fun value(key: Int) = retriever.extractMetadata(key)?.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() }
            value(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.let {
                result["拍摄帧率"] = "每秒 %.2f 帧".format(Locale.US, it)
            }
            value(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.let {
                result["总码率"] = "%.2f Mbps".format(Locale.US, it / 1_000_000.0)
            }
        } finally { retriever.release() }
    }
    return result
}

@Composable
internal fun MediaDetails(item: MediaItem, close: () -> Unit) = key(item.uri) {
    val context = LocalContext.current
    val extra by produceState<Map<String, String>?>(null, item.uri) {
        value = withContext(Dispatchers.IO) { readDetails(context, item) }
    }
    val video = item.type == MediaType.VIDEO
    val shape = RoundedCornerShape(26.dp)
    val request = remember(item.uri) {
        val side = if (Build.VERSION.SDK_INT >= 31) 160 else 14
        ImageRequest.Builder(context).data(item.uri).size(side, side).build()
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CameraGlassTheme {
            Box(
                Modifier.padding(16.dp).widthIn(max = 420.dp).fillMaxWidth().heightIn(max = 580.dp)
                    .clip(shape).background(Color(0xff182334))
                    .border(1.dp, Brush.linearGradient(listOf(Color(0xb3ffffff), Color(0x22ffffff), Color(0x77c7e4ff))), shape),
            ) {
                // Frost the image only. Keep text at native resolution and maintain high contrast
                // even for white screenshots and the most transparent camera glass preset.
                PhotoGlassHost(
                    enabled = true,
                    background = Color(0xff182334),
                    photos = { record ->
                        Box(Modifier.matchParentSize().then(record)) {
                            AsyncImage(request, null, Modifier.fillMaxSize().blur(18.dp), contentScale = ContentScale.Crop)
                        }
                    },
                    controls = {
                        Column(
                            Modifier.fillMaxWidth().liquidGlass(shape)
                                .background(Brush.verticalGradient(listOf(Color(0xbf293344), Color(0xe2090e1a))))
                                .padding(horizontal = 18.dp),
                        ) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(if (video) "视频信息" else "照片信息", modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
                                TextButton(onClick = close) { Text("完成", color = LumenColors.Gold) }
                            }
                            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                                .padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Text(item.displayName, color = Color.White, style = MaterialTheme.typography.titleSmall)
                                if (item.dateTakenMs > 0) Text(
                                    SimpleDateFormat("yyyy年M月d日  HH:mm:ss", Locale.CHINA).format(Date(item.dateTakenMs)),
                                    style = MaterialTheme.typography.bodySmall, color = Color(0xffdde6f4))
                                Spacer(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(.22f)))
                                val format = item.mimeType.substringAfter('/').substringBefore(';').uppercase(Locale.ROOT)
                                if (format.isNotBlank()) Field("格式", when (format) {
                                    "X-ADOBE-DNG" -> "RAW · DNG"
                                    "QUICKTIME" -> "MOV"
                                    else -> format
                                })
                                if (item.sizeBytes > 0) Field("大小", Formatter.formatFileSize(context, item.sizeBytes))
                                dimensionsLabel(item.width, item.height)?.let {
                                    Field("分辨率", "${item.width} × ${item.height}")
                                    Field("画幅", it)
                                    if (!video) Field("像素", "%,d".format(Locale.US, item.width.toLong() * item.height))
                                }
                                if (video && item.durationMs > 0) Field("时长", formatDuration(item.durationMs))
                                if (item.rawCompanionUri != null) Field("配套文件", "RAW 原片（DNG）")
                                if (item.isLive) Field("实况照片", if (item.isMotionPhoto) "内嵌视频" else "配套视频")
                                extra?.forEach { (name, value) -> Field(name, value) }
                                if (extra == null) Text("正在读取详细信息…", color = Color.White.copy(.8f),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun Field(name: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(name, Modifier.width(80.dp), color = Color(0xffc8d5e8), style = MaterialTheme.typography.bodyMedium)
        Text(value, Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.bodyMedium)
    }
}
