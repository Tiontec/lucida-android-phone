package com.littlekenzy.lumencam.ui.gallery

import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.ImageDecoder
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil.decode.DecodeResult
import coil.decode.Decoder
import coil.request.ImageRequest
import com.littlekenzy.lumencam.domain.model.MediaItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.math.roundToInt

/** Playback choices belong to this album. Never change the camera HDR or Live capture flags. */
internal data class AlbumDisplay(
    val hdr: Boolean = true,
    val autoPreview: Boolean = true,
    val glass: Boolean = true,
)

internal class AlbumDisplayPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("albumDisplay", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(
        AlbumDisplay(
            hdr = prefs.getBoolean("hdr", true),
            autoPreview = prefs.getBoolean("preview", true),
            glass = prefs.getBoolean("glass", true),
        )
    )
    val state = current.asStateFlow()

    fun save(value: AlbumDisplay) {
        current.value = value
        prefs.edit().putBoolean("hdr", value.hdr).putBoolean("preview", value.autoPreview)
            .putBoolean("glass", value.glass).apply()
    }
}

/**
 * Ultra HDR stills require an HDR window. Nav destinations overlap during fades, so
 * the resumed destination alone owns this setting. Never leave it on in the camera.
 * Video uses an independent Media3 SurfaceView and doesn't need an HDR UI window.
 */
@Composable
internal fun AlbumPhotoWindow(enabled: Boolean) {
    if (Build.VERSION.SDK_INT < 34 || !enabled) return
    val host = LocalActivity.current ?: return
    LifecycleResumeEffect(host) {
        val window = host.window
        val previous = window.colorMode
        val change = window.decorView.display?.isHdr == true && previous != ActivityInfo.COLOR_MODE_HDR
        if (change) window.colorMode = ActivityInfo.COLOR_MODE_HDR
        onPauseOrDispose {
            if (change && window.colorMode == ActivityInfo.COLOR_MODE_HDR) window.colorMode = previous
        }
    }
}

// Avoid several simultaneous 12–16 MP allocations as the pager prefetches a neighbour.
private val largeDecodes = Semaphore(1)

internal fun ImageRequest.Builder.albumStill(item: MediaItem, hdr: Boolean): ImageRequest.Builder {
    if (Build.VERSION.SDK_INT < 34 ||
        item.mimeType.lowercase() !in setOf("image/jpeg", "image/jpg", "image/jpeg_r", "image/heif", "image/heic", "image/avif")
    ) return this
    // Keep the viewer's unmodified gainmap separate from thumbnails and editor cache entries.
    return memoryCacheKey("album-full:${item.uri}:${item.sizeBytes}:${item.dateTakenMs}:$hdr")
        .decoderFactory(stillDecoder(Uri.parse(item.uri), hdr))
}

@RequiresApi(34)
private fun stillDecoder(uri: Uri, hdr: Boolean) = Decoder.Factory { _, options, _ ->
    Decoder {
        largeDecodes.withPermit {
            try {
                // Decode orientation and the JPEG/R gain map together. Do not pass the
                // result through an SDR canvas, transformations or a JPEG re-encode.
                val source = ImageDecoder.createSource(options.context.contentResolver, uri)
                var sampled = false
                val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    val size = info.size
                    val longest = maxOf(size.width, size.height)
                    if (longest > 4096) {
                        val scale = 4096.0 / longest
                        decoder.setTargetSize((size.width * scale).roundToInt().coerceAtLeast(1),
                            (size.height * scale).roundToInt().coerceAtLeast(1))
                        sampled = true
                    }
                    if (!hdr) decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
                // Only the fresh private decode may be modified, never a shared cached bitmap.
                if (!hdr && bitmap.hasGainmap()) bitmap.setGainmap(null)
                DecodeResult(BitmapDrawable(options.context.resources, bitmap), isSampled = sampled)
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Some providers only allow one stream. The original Coil SourceResult
                // is untouched and its normal decoder can still read that stream.
                null
            }
        }
    }
}
