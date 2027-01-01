package com.littlekenzy.lumencam.domain.repository

import android.content.IntentSender
import android.graphics.Bitmap
import com.littlekenzy.lumencam.domain.model.AppSettings
import com.littlekenzy.lumencam.domain.model.AspectRatioMode
import com.littlekenzy.lumencam.domain.model.DeviceProfile
import com.littlekenzy.lumencam.domain.model.GeoLocation
import com.littlekenzy.lumencam.domain.model.LookState
import com.littlekenzy.lumencam.domain.model.MediaItem
import com.littlekenzy.lumencam.domain.model.SavedMedia
import kotlinx.coroutines.flow.Flow
import java.io.File

interface DeviceProfileRepository {
    /** Detects (once, cached) lenses, capabilities and the device tier. */
    suspend fun profile(): DeviceProfile
}

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun update(transform: (AppSettings) -> AppSettings)
}

interface MediaRepository {
    /** Gallery feed of everything in the "液态相机" album, newest first. Re-emits on change. */
    fun observeMedia(appOnly: Boolean = true): Flow<List<MediaItem>>

    /** Copies a finished file into MediaStore (DCIM/Lumen Cam). */
    suspend fun saveImage(file: File, displayName: String, mimeType: String, dateTakenMs: Long): SavedMedia

    suspend fun saveVideo(file: File, displayName: String, dateTakenMs: Long): SavedMedia

    /**
     * Deletes items. Returns an [IntentSender] when the OS requires user confirmation
     * (Android 10+ for media not owned by the app), otherwise null.
     */
    suspend fun delete(uris: List<String>): IntentSender?

    /** Copies a content uri into a private cache file (for the editor). */
    suspend fun copyToCache(uri: String): File

    /**
     * 导入外部媒体到「液态相机」相册（相册页「导入」按钮）。
     * 把任意 content uri 拷贝为相册内新文件（图片或视频），返回保存结果；失败返回 null。
     */
    suspend fun importFromUri(uri: String): SavedMedia?
}

interface LocationRepository {
    /** Best recent location, or null when permission is missing or no fix is available. */
    suspend fun currentLocation(): GeoLocation?
}

/** Options for GPU post-processing of a still. */
data class ProcessOptions(
    val jpegQuality: Int,
    val maxLongEdge: Int,
    /** Extra rotation in degrees applied after EXIF orientation (editor rotate). */
    val extraRotation: Int = 0,
    /** Normalised crop rect (left, top, right, bottom) in the upright image, or null. */
    val crop: FloatArray? = null,
    /** Desired output aspect ratio center-crop when [crop] is null (e.g., 1:1 square). */
    val aspectRatio: AspectRatioMode? = null,
    /** Extra center-crop zoom applied beyond hardware lens zoom (`1f` = none, `> 1f` = hybrid zoom). */
    val digitalZoomCrop: Float = 1f,
    /** Minimum long-edge resolution (px) after upscaling a tight digital zoom crop (`0` = no upscale). */
    val minOutputLongEdge: Int = 0,
    val mirror: Boolean = false,
    val location: GeoLocation? = null,
    val captureMark: Int = 0,
    val markOpacity: Int = 85,
    val markScale:Int=100, val markBrand:Int=0, val markRight:Boolean=false,
    val nightBalance:Boolean=false,
    /** 写成 Ultra HDR（仅设备支持时生效） */
    val hdr: Boolean = false,
)

/**
 * GPU image processor: applies a [LookState] (LUT, curve, adjustments, synthetic bokeh)
 * to a JPEG and writes a new JPEG with EXIF preserved.
 */
interface ImageProcessor {
    /** 本机能否把照片写成 Ultra HDR */
    fun supportsHdrPhoto(): Boolean = false

    suspend fun process(input: File, output: File, look: LookState, options: ProcessOptions)

    /** Small preview render used by the editor. */
    suspend fun renderPreview(input: File, look: LookState, options: ProcessOptions, maxEdge: Int): Bitmap

    /** Adds Lumen Cam EXIF tags (software, optional GPS) to an existing JPEG in place. */
    suspend fun stampExif(file: File, location: GeoLocation?)

    /** Lightweight bounds check: returns true if [input] must be center-cropped to match [aspect]. */
    fun needsAspectCrop(input: File, aspect: AspectRatioMode): Boolean = aspect == AspectRatioMode.RATIO_1_1
}
