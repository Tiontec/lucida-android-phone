package com.littlekenzy.lumencam.ui.gallery

import android.content.Context
import android.graphics.Matrix
import android.media.MediaFormat
import android.os.Build
import android.view.LayoutInflater
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import com.littlekenzy.lumencam.R
import android.net.Uri
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.littlekenzy.lumencam.domain.media.MotionPhotoCodec
import com.littlekenzy.lumencam.domain.model.MediaItem as GalleryMediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Ask HDR-aware decoders for a tone-mapped output when the viewer is in SDR.
 * Older codecs may ignore the request. TextureView also keeps output inside the
 * SDR window instead of enabling an independent HDR SurfaceView.
 */
@OptIn(UnstableApi::class)
private class SdrRenderers(context: Context) : DefaultRenderersFactory(context) {
    override fun getCodecAdapterFactory(): MediaCodecAdapter.Factory {
        val delegate = super.getCodecAdapterFactory()
        return MediaCodecAdapter.Factory { config ->
            val transfer = config.format.colorInfo?.colorTransfer
            if (Build.VERSION.SDK_INT >= 31 && config.surface != null &&
                (transfer == C.COLOR_TRANSFER_HLG || transfer == C.COLOR_TRANSFER_ST2084)
            ) {
                val format = config.mediaFormat
                format.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
                try {
                    delegate.createAdapter(config)
                } catch (_: IllegalArgumentException) {
                    format.removeKey(MediaFormat.KEY_COLOR_TRANSFER_REQUEST)
                    delegate.createAdapter(config)
                } catch (_: android.media.MediaCodec.CodecException) {
                    format.removeKey(MediaFormat.KEY_COLOR_TRANSFER_REQUEST)
                    delegate.createAdapter(config)
                }
            } else {
                delegate.createAdapter(config)
            }
        }
    }
}

/**
 * Full video player with transport controls for [MediaType.VIDEO] items.
 * The player is released when the composable leaves the composition.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayer(
    uri: String,
    modifier: Modifier = Modifier,
    autoPlay: Boolean = true,
    fillCrop: Boolean = false,
    hdr: Boolean = true,
) {
    val context = LocalContext.current
    val player = remember(uri, hdr) {
        val builder = if (hdr) ExoPlayer.Builder(context) else ExoPlayer.Builder(context, SdrRenderers(context))
        builder.build().apply {
            setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)
            setMediaItem(MediaItem.fromUri(Uri.parse(uri)))
            repeatMode = Player.REPEAT_MODE_OFF
            playWhenReady = autoPlay
            prepare()
        }
    }
    LaunchedEffect(player, autoPlay) {
        player.playWhenReady = autoPlay
    }
    DisposableEffect(player) { onDispose { player.release() } }
    androidx.compose.runtime.key(hdr) {
        AndroidView(
            modifier = modifier,
            factory = { ctx ->
                val surface = if (hdr) PlayerView(ctx) else
                    LayoutInflater.from(ctx).inflate(R.layout.album_sdr_player, null) as PlayerView
                surface.apply {
                    useController = true
                    resizeMode = if (fillCrop) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    this.player = player
                }
            },
            update = { it.player = player },
        )
    }
}

/**
 * TextureView-backed Live Photo / Android Motion Photo motion player.
 *
 * Accepts either a single-file Android Motion Photo ([GalleryMediaItem.isMotionPhoto], where
 * the MP4 is embedded inside the JPEG after EOI) or a legacy companion clip URI. Embedded
 * clips are extracted lazily into private app cache (never creating a separate MediaStore
 * video) and pre-buffered on the active viewer page so holding starts motion immediately.
 */
@Composable
fun LivePhotoOverlay(
    item: GalleryMediaItem,
    playing: Boolean,
    modifier: Modifier = Modifier,
    fillCrop: Boolean = false,
    preview: Boolean = false,
    playOnce: Int = 0,
) {
    val context = LocalContext.current
    var markerMs by remember(item.id,item.sizeBytes) { mutableStateOf<Long?>(null) }
    var resolvedUri by remember(item.id, item.sizeBytes, item.liveVideoUri) {
        mutableStateOf(item.liveVideoUri?.let(Uri::parse))
    }

    LaunchedEffect(item.id, item.sizeBytes, item.isMotionPhoto, item.liveVideoUri) {
        if (resolvedUri == null && item.isMotionPhoto) {
            val result = withContext(Dispatchers.IO) {
                val marker = if (preview) runCatching {
                    context.contentResolver.openInputStream(Uri.parse(item.uri))?.use { input ->
                        val bytes = ByteArray(65536)
                        val n = input.read(bytes)
                        if (n < 1) null else Regex("""(?:MotionPhoto|MicroVideo)PresentationTimestampUs=["']([0-9]+)["']""")
                            .find(String(bytes,0,n,Charsets.ISO_8859_1))?.groupValues?.get(1)?.toLongOrNull()?.div(1000)
                    }
                }.getOrNull() else null
                marker to runCatching {
                    extractMotionMp4(context, item.uri, "${item.id}_${item.sizeBytes}")
                }.getOrNull()
            }
            markerMs = result.first
            resolvedUri = result.second
        }
    }

    val uri = resolvedUri ?: return
    LiveTexturePlayer(uri,playing,modifier,fillCrop,preview,markerMs,playOnce)
}

@OptIn(UnstableApi::class)
@Composable
private fun LiveTexturePlayer(
    uri: Uri,
    playing: Boolean,
    modifier: Modifier,
    fillCrop: Boolean,
    preview: Boolean, markerMs: Long?, playOnce: Int,
) {
    val context = LocalContext.current
    var hasRenderedFrame by remember(uri) { mutableStateOf(false) }
    var videoW by remember(uri) { mutableIntStateOf(0) }
    var videoH by remember(uri) { mutableIntStateOf(0) }
    var textureView by remember(uri) { mutableStateOf<TextureView?>(null) }

    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)
            setMediaItem(MediaItem.fromUri(uri))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
            playWhenReady = playing
            prepare()
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                hasRenderedFrame = true
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoW = videoSize.width
                    videoH = videoSize.height
                    textureView?.let { applyTextureTransform(it, videoW, videoH, fillCrop) }
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.clearVideoTextureView(textureView)
            player.release()
        }
    }

    var presenting by remember(player) { mutableStateOf(false) }
    var previewDone by remember(player) { mutableStateOf(false) }
    var handled by remember(player) { mutableIntStateOf(0) }
    LaunchedEffect(player,playing,preview,playOnce) {
        val full = playOnce > handled
        handled = playOnce
        val short = preview && !previewDone && !full
        if (playing || full || short) previewDone = true
        presenting = false
        player.pause()
        if (playing) {
            player.repeatMode = Player.REPEAT_MODE_ONE
            player.seekTo(0)
            presenting = true
            player.play()
        } else if (full || short) {
            if (short) delay(160)
            player.repeatMode = Player.REPEAT_MODE_OFF
            kotlinx.coroutines.withTimeoutOrNull(4500) {
                while (player.duration <= 0L && player.playerError == null) delay(24)
            }
            if (player.duration > 0L && player.playerError == null) {
                val window = if (short) liveWindow(player.duration,markerMs) else 0L until player.duration
                player.seekTo(window.first)
                presenting = true
                player.play()
                kotlinx.coroutines.withTimeoutOrNull(window.last-window.first+4500L) {
                    while (player.currentPosition < window.last && player.playbackState != Player.STATE_ENDED &&
                        player.playerError == null) delay(16)
                }
                presenting = false
                player.pause()
            }
        }
    }

    // Keep alpha slightly > 0 while playing so HWUI always draws the TextureView and
    // allocates its SurfaceTexture (alpha == 0 can skip draw() and stall first-frame delivery).
    val targetAlpha = when {
        presenting && hasRenderedFrame -> 1f
        presenting -> 0.02f
        else -> 0f
    }
    val alphaState = animateFloatAsState(targetAlpha, tween(durationMillis = 120), label = "liveAlpha")

    AndroidView(
        modifier = modifier.graphicsLayer { alpha = alphaState.value },
        factory = { ctx ->
            TextureView(ctx).apply {
                isOpaque = false
                isClickable = false
                isFocusable = false
                addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                    applyTextureTransform(v as TextureView, videoW, videoH, fillCrop)
                }
                textureView = this
                player.setVideoTextureView(this)
            }
        },
        update = { tv ->
            textureView = tv
            if (videoW > 0 && videoH > 0) applyTextureTransform(tv, videoW, videoH, fillCrop)
        },
    )
}

/** Extracts the appended MP4 from an Android Motion Photo into private app cache. */
private fun extractMotionMp4(context: Context, contentUri: String, cacheKey: String): Uri? {
    val dir = File(context.cacheDir, "motion_cache").apply { mkdirs() }
    val out = File(dir, "mp_$cacheKey.mp4")
    if (out.isFile && out.length() > 1024L) {
        out.setLastModified(System.currentTimeMillis())
        return Uri.fromFile(out)
    }
    val parsed = Uri.parse(contentUri)
    val head = ByteArray(128 * 1024)
    val headLen = context.contentResolver.openInputStream(parsed)?.use { input ->
        var total = 0
        while (total < head.size) {
            val n = input.read(head, total, head.size - total)
            if (n <= 0) break
            total += n
        }
        total
    } ?: return null
    val mp4Len = MotionPhotoCodec.findMp4Length(if (headLen == head.size) head else head.copyOf(headLen)) ?: return null

    val ok = context.contentResolver.openFileDescriptor(parsed, "r")?.use { pfd ->
        FileInputStream(pfd.fileDescriptor).use { fis ->
            val totalSize = pfd.statSize.takeIf { it > 0L } ?: fis.channel.size()
            if (totalSize <= mp4Len) return@use false
            fis.channel.position(totalSize - mp4Len)
            val tmp = File(dir, "mp_$cacheKey.tmp")
            try {
                FileOutputStream(tmp).use { fos ->
                    val buf = ByteArray(64 * 1024)
                    var remaining = mp4Len
                    while (remaining > 0L) {
                        val n = fis.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                        if (n <= 0) break
                        fos.write(buf, 0, n)
                        remaining -= n
                    }
                    if (remaining != 0L) return@use false
                }
                if (out.exists()) out.delete()
                tmp.renameTo(out)
            } finally {
                if (tmp.exists()) tmp.delete()
            }
        }
    } ?: false
    if (!ok) return null
    dir.listFiles()?.filter { it.extension == "mp4" }?.sortedByDescending { it.lastModified() }?.drop(12)?.forEach { it.delete() }
    return Uri.fromFile(out)
}

private fun applyTextureTransform(view: TextureView, videoW: Int, videoH: Int, fillCrop: Boolean) {
    val vw = view.width.toFloat()
    val vh = view.height.toFloat()
    if (vw <= 0f || vh <= 0f || videoW <= 0 || videoH <= 0) return
    val viewAspect = vw / vh
    val videoAspect = videoW.toFloat() / videoH.toFloat()
    val sx: Float
    val sy: Float
    if (fillCrop) {
        if (videoAspect > viewAspect) {
            sx = videoAspect / viewAspect
            sy = 1f
        } else {
            sx = 1f
            sy = viewAspect / videoAspect
        }
    } else {
        if (videoAspect > viewAspect) {
            sx = 1f
            sy = viewAspect / videoAspect
        } else {
            sx = videoAspect / viewAspect
            sy = 1f
        }
    }
    val m = Matrix()
    m.setScale(sx, sy, vw / 2f, vh / 2f)
    view.setTransform(m)
}
