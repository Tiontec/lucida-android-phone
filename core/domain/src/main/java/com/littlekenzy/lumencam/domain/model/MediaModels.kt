package com.littlekenzy.lumencam.domain.model

enum class MediaType { PHOTO, VIDEO }

/**
 * An item of the built-in gallery. URIs are kept as strings so the domain layer stays
 * free of android.net.Uri.
 */
data class MediaItem(
    val id: Long,
    val uri: String,
    val type: MediaType,
    val displayName: String,
    val mimeType: String,
    val dateTakenMs: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long = 0L,
    val sizeBytes: Long = 0L,
    /** True when this entry is a DNG, or a JPEG that has a sibling DNG. */
    val isRaw: Boolean = false,
    val rawCompanionUri: String? = null,
    /** True when this JPEG is an Android Motion Photo (MP4 embedded after JPEG EOI). */
    val isMotionPhoto: Boolean = false,
    /** Legacy companion motion clip URI (if an older split _LIVE.mp4 exists). */
    val liveVideoUri: String? = null,
    val albumName: String = "",
    val inAppAlbum: Boolean = false,
    val favorite: Boolean = false,
    val ownedByCamera: Boolean = false,
) {
    val isLive: Boolean get() = isMotionPhoto || liveVideoUri != null
}

/** Result of a saved capture. */
data class SavedMedia(
    val uri: String,
    val displayName: String,
    val type: MediaType,
    val rawUri: String? = null,
    val liveVideoUri: String? = null,
)

/** Geographic location for EXIF geotagging. */
data class GeoLocation(val latitude: Double, val longitude: Double, val altitude: Double?, val timeMs: Long)

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class ShutterSoundStyle(val label: String) {
    CLASSIC("经典"),
    SOFT("柔和"),
    CRISP("清晰"),
    SYSTEM("跟随系统"),
}

enum class ExportQuality(val label: String, val jpegQuality: Int, val maxLongEdge: Int) {
    MAXIMUM("最高画质", 100, Int.MAX_VALUE),
    HIGH("高画质", 92, Int.MAX_VALUE),
    BALANCED("均衡", 85, 3072),
    SMALL("小文件", 75, 1600),
}

enum class CleanShotDuration(val label: String, val maxSeconds: Int, val isSmart: Boolean = false) {
    SMART("智能", 8, isSmart = true),
    SEC_3("3 s", 3),
    SEC_5("5 s", 5),
    SEC_8("8 s", 8),
    SEC_15("15 s", 15),
    SEC_30("30 s", 30),
}

enum class ProcessingQuality(val label: String) {
    AUTO("自动"),
    FAST("快速"),
    BALANCED("均衡"),
    BEST("最佳画质"),
}

enum class SuperResZoomMode(val label: String) {
    AUTO("自动（≥1.5 倍）"),
    ALWAYS("始终开启"),
    OFF("关闭"),
}

/**
 * Persisted user settings. [tierOverride] = null means "auto-detect".
 */
data class AppSettings(
    val tierOverride: DeviceTier? = null,
    val saveRawWithJpeg: Boolean = false,
    val geotag: Boolean = false,
    val captureMark: Int = 0,
    val markOpacity: Int = 85,
    val showGrid: Boolean = true,
    val showLevel: Boolean = true,
    val stabilization: StabilizationMode = StabilizationMode.STANDARD,
    val livePhoto: Boolean = false,
    val superResZoomMode: SuperResZoomMode = SuperResZoomMode.AUTO,
    /** Unlocks up to 100× hybrid zoom (max hardware zoom + GPU/Super-Res crop) on any phone lens. */
    val force100xZoom: Boolean = true,
    val zoomSpeed: Int = ZoomSweep.DEFAULT,
    val videoResolution: VideoResolution = VideoResolution.FHD,
    val videoFps: Int = 30,
    val shutterSound: Boolean = true,
    val shutterSoundStyle: ShutterSoundStyle = ShutterSoundStyle.CLASSIC,
    /** Perceptual shutter volume (0.10..1.00, default 0.55 — balanced, neither harsh nor faint). */
    val shutterVolume: Float = 0.55f,
    val haptics: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val showPerformanceHud: Boolean = false,
    val preferCamera2: Boolean = false,
    val jpegQuality: Int = 95,
    val aspectRatio: AspectRatioMode = AspectRatioMode.RATIO_4_3,
    val lastFilterId: String = FilterPreset.ORIGINAL.id,
    val volumeKeyShutter: Boolean = true,
    val mirrorFrontPhotos: Boolean = true,
    /** Liquid Glass reflectivity & optical thickness (0.15..0.85, default 0.45 from ektogamat/apple-liquid-glass). */
    val glassReflectivity: Float = 0.45f,
    // Persisted viewfinder & camera controls so updates/restarts never wipe user setup.
    val lastCaptureMode: CaptureMode = CaptureMode.PHOTO,
    val flashMode: FlashMode = FlashMode.OFF,
    val timerMode: TimerMode = TimerMode.OFF,
    val hdrEnabled: Boolean = false,
    val focusPeaking: Boolean = false,
    val zebraStripes: Boolean = false,
    val histogramEnabled: Boolean = false,
    val filterIntensity: Float = 1f,
    val portraitStrength: Float = 0.8f,
    val lookAdjustments: LookAdjustments = LookAdjustments(),
    val toneCurve: ToneCurve = ToneCurve.IDENTITY,
    // Magic Eraser & Clean Shot settings (persisted across updates)
    val eraserAutoDetect: Boolean = true,
    val cleanShotDuration: CleanShotDuration = CleanShotDuration.SMART,
    val processingQuality: ProcessingQuality = ProcessingQuality.AUTO,
    val eraserSaveOriginal: Boolean = true,
    val showAiFilledOverlay: Boolean = true,
    val lensDirtWarning: Boolean = true,
    val cloudEnhancementEnabled: Boolean = false,
    val cloudConsentAccepted: Boolean = false,
    // Live to Video defaults (Section 12)
    val ltvDefaultDurationSec: Float = 15f,
    val ltvDefaultStrategy: String = "SMART",
    val ltvDefaultQuality: String = "HIGH",
    val ltvDefaultCodec: String = "H264",
    val ltvDefaultFps: Int = 30,
    val ltvDefaultAspect: String = "RATIO_9_16",
    val ltvAllowSlowMotion: Boolean = true,
    val ltvAllowStillHold: Boolean = true,
    val ltvAllowBounce: Boolean = false,
    val ltvAllowLoop: Boolean = true,
    val ltvInterpolation: String = "AUTO",
    val ltvBackgroundExport: Boolean = true,
    val ltvKeepScreenOn: Boolean = true,
    val ltvSaveProject: Boolean = true,
    // LUT Studio settings (Section 12)
    val lutDefaultIntensity: Float = 1.0f,
    val lutInterpolationMode: String = "AUTO", // AUTO, TETRAHEDRAL, TRILINEAR
    val lutPrecisionMode: String = "AUTO", // AUTO, FLOAT16, UINT8_DITHER
    val lutHdrMode: String = "SDR_THEN_EXPAND", // SDR_THEN_EXPAND, HLG_WORKING_SPACE, OFF_IN_HDR
    val lutWatchFolderEnabled: Boolean = false,
    val lutMostUsedEnabled: Boolean = true,
    val lutMostUsedShelfSize: Int = 6, // 4..8
    val lutSmartSuggestions: Boolean = true,
    val lutCommunityEnabled: Boolean = true,
    val lutCommunityWifiOnly: Boolean = true,
    val lutCommunityRefreshDays: Int = 1, // 1 = daily, 7 = weekly, 0 = manual
    val lutCommunityCacheLimitMb: Int = 100,
    val lutDefaultExportFormat: String = "CUBE", // CUBE, LUSTRE_3DL, HALD_PNG, STRIP_PNG, LUMEN_PACKAGE
    val lutDefaultExportCubeSize: Int = 33, // 17, 33, 65
    val lutWriteExifTag: Boolean = true,
    val lutBakeIntoVideo: Boolean = true,
    val activeLutStudioTemplateId: String = "",
    val activeLutStudioName: String = "",
    /** 功能面板按钮顺序（逗号分隔的按钮 id；空 = 默认顺序）。参照澄影 PanelRegistry。 */
    val performanceMode: String = "balanced",
    val previewLimit: Int = 1280,
    val renderDetail: Boolean = true,
    val renderRefraction: Boolean = true,
    val adaptiveGlass: Boolean = true,
    val enhancePhotos: Boolean = false,
    val buttonSize: Int = 56,
    val hiddenTools: String = "",
    val controlsLeft: Boolean = false,
    val panelOrder: String = "",
    /** 需求4：开屏波浪动画开关（照 iOS 澄影「开屏波浪动画」）。 */
    val splashWave: Boolean = true,
    /** 需求4：波浪模式 "live"=快速冷启动（默认）/ "refract"=截图折射 / "none"=无。 */
    val waveMode: String = "live",
    /** 液态玻璃透明度 0..1（1=完全透明感更强，0=更实的深色玻璃）；默认 0.62 与 DarkGlass fill 一致。 */
    val glassOpacity: Float = 0.62f,
)
