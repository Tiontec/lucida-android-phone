package com.littlekenzy.lumencam.ui.camera

import com.littlekenzy.lumencam.domain.camera.CameraSessionState
import com.littlekenzy.lumencam.domain.camera.RecordingState
import com.littlekenzy.lumencam.domain.model.AppSettings
import com.littlekenzy.lumencam.domain.model.AspectRatioMode
import com.littlekenzy.lumencam.domain.model.CameraBackend
import com.littlekenzy.lumencam.domain.model.CameraCapabilities
import com.littlekenzy.lumencam.domain.model.CameraLens
import com.littlekenzy.lumencam.domain.model.CaptureMode
import com.littlekenzy.lumencam.domain.model.DeviceProfile
import com.littlekenzy.lumencam.domain.model.DeviceTier
import com.littlekenzy.lumencam.domain.model.FlashMode
import com.littlekenzy.lumencam.domain.model.FloatSpan
import com.littlekenzy.lumencam.domain.model.HybridZoomSplit
import com.littlekenzy.lumencam.domain.model.LensFacing
import com.littlekenzy.lumencam.domain.model.LensKind
import com.littlekenzy.lumencam.domain.model.LookState
import com.littlekenzy.lumencam.domain.model.ManualSettings
import com.littlekenzy.lumencam.domain.model.MediaItem
import com.littlekenzy.lumencam.domain.model.QualityProfile
import com.littlekenzy.lumencam.domain.model.SessionConfig
import com.littlekenzy.lumencam.domain.model.StabilizationMode
import com.littlekenzy.lumencam.domain.model.VideoRange
import com.littlekenzy.lumencam.domain.model.TimerMode
import com.littlekenzy.lumencam.domain.model.ZoomMath
import com.littlekenzy.lumencam.feature.cleanshot.domain.CleanShotCaptureProgress
import com.littlekenzy.lumencam.feature.lutstudio.domain.LookTemplate
import com.littlekenzy.lumencam.feature.lutstudio.domain.StoredLutItem
import com.littlekenzy.lumencam.feature.superres.domain.SuperResBudget
import com.littlekenzy.lumencam.feature.superres.domain.SuperResProgress

enum class CameraPanel { NONE, FILTERS, ADJUST, CURVES, PRO, QUICK }

/** Immutable snapshot of everything the camera screen renders. */
data class CameraUiState(
    val loading: Boolean = true,
    val profile: DeviceProfile? = null,
    val settings: AppSettings = AppSettings(),
    val quality: QualityProfile = QualityProfile.forTier(DeviceTier.MID),
    val lens: CameraLens? = null,
    val caps: CameraCapabilities? = null,
    val modes: List<CaptureMode> = listOf(CaptureMode.PHOTO, CaptureMode.VIDEO),
    val mode: CaptureMode = CaptureMode.PHOTO,
    val flash: FlashMode = FlashMode.OFF,
    val timer: TimerMode = TimerMode.OFF,
    val hdr: Boolean = false,
    val dolby: Boolean = false,
    val zoom: Float = 1f,
    val unavailableUltraId: String? = null,
    // Transient wheel feedback only. Capture, stabilization and rendering use zoom.
    val zoomSelection: Float? = null,
    val zoomDial: Float? = null,
    val zoomEdge: Float = 0f,
    val look: LookState = LookState(),
    val manual: ManualSettings = ManualSettings.AUTO,
    val backend: CameraBackend = CameraBackend.CAMERAX,
    val session: CameraSessionState = CameraSessionState.Idle,
    val recording: RecordingState = RecordingState.Idle,
    val capturing: Boolean = false,
    val liveCapturing: Boolean = false,
    val burstCount: Int = 0,
    /** 短提示（如「电影模式 暂未加入」），展示一次后由 VM 清空。 */
    val toast: String? = null,
    val countdown: Int? = null,
    val lastMedia: MediaItem? = null,
    val message: String? = null,
    val focusPoint: Pair<Float, Float>? = null,
    val focusTick: Int = 0,
    val aeAfLocked: Boolean = false,
    val panel: CameraPanel = CameraPanel.NONE,
    val peaking: Boolean = false,
    val zebra: Boolean = false,
    val histogram: Boolean = false,
    val liveArmed: Boolean = false,
    val eisActive: Boolean = false,
    // Temporary video override. Never overwrite the user's standard stabilization preference.
    val actionRequested: Boolean = false,
    val actionActive: Boolean = false,
    val recordingPending: Boolean = false,
    val videoFinishing: Boolean = false,
    /** Rotation for icons so they stay upright while the UI is portrait-locked. */
    val iconRotation: Float = 0f,
    /** Live Clean Shot Mode burst progress & cleanliness heatmap overlay. */
    val cleanShotProgress: CleanShotCaptureProgress = CleanShotCaptureProgress(),
    /** Live Super-Resolution Zoom multi-frame burst & fusion progress. */
    val superResProgress: SuperResProgress = SuperResProgress(),
    /** Brief post-capture preview URI offering a one-tap "Erase" jump into Magic Eraser. */
    val quickEraseUri: String? = null,
    /** One-per-session lens smudge/haze warning banner when persistent haze is detected. */
    val lensDirtBanner: String? = null,
    /** LUT Studio quick shelves & scene suggestions integrated into the Camera filter strip. */
    val mostUsedTemplates: List<LookTemplate> = emptyList(),
    val studioTemplates: List<LookTemplate> = emptyList(),
    val importedLuts: List<StoredLutItem> = emptyList(),
    val smartSuggestions: List<LookTemplate> = emptyList(),
    val activeCustomLutName: String? = null,
    val showQuickSwitchWheel: Boolean = false,
    val showZoomSlider: Boolean = false,
) {
    val aspect: AspectRatioMode get() = settings.aspectRatio
    val activeExtension: String? get() = (session as? CameraSessionState.Ready)?.activeExtension
    val isRecording: Boolean get() = recording is RecordingState.Recording
    val canStopVideo: Boolean get() = !videoFinishing && (recordingPending || isRecording)
    val videoBusy: Boolean get() = canStopVideo || videoFinishing
    val shutterEnabled: Boolean get() = canStopVideo || (ready && !videoFinishing)
    val lensesForFacing: List<CameraLens>
        get() = profile?.lenses?.filter { it.facing == (lens?.facing ?: LensFacing.BACK) }.orEmpty()
    val canFlip: Boolean get() = profile?.let { p -> p.backLenses.isNotEmpty() && p.frontLenses.isNotEmpty() } == true
    val ready: Boolean get() = session is CameraSessionState.Ready && (lens == null || lens.cameraId == session.cameraId)

    // Some phones publish the ultra-wide as another camera with *native* zoom 1.
    // Keep the wheel in main-camera units across that physical handoff. Logical
    // cameras always go straight through their own zoom range, with no rebind.
    internal val widePair: WidePair? = standaloneWidePair()
    val minZoom: Float get() = widePair?.minimum ?: caps?.zoomRange?.lower ?: 1f
    val maxZoom: Float get() = widePair?.maximum ?: ZoomMath.effectiveMaxZoom(caps?.zoomRange, settings.force100xZoom)
    internal fun splitZoom(requested: Float): HybridZoomSplit =
        widePair?.split(requested) ?: ZoomMath.split(requested, caps?.zoomRange, settings.force100xZoom)
    val hardwareZoom: Float get() = splitZoom(zoom).hardwareZoom
    val extraDigitalZoom: Float get() = splitZoom(zoom).extraDigitalZoom
    val effectiveDigitalZoom: Float
        get() = SuperResBudget.computeEffectiveDigitalZoom(zoom, lens, lensesForFacing)
    val superResZoomArmed: Boolean
        get() = SuperResBudget.shouldActivate(
            mode = settings.superResZoomMode,
            captureMode = mode,
            effectiveDigitalZoom = effectiveDigitalZoom,
            flagEnabled = true,
        )

    /** Look actually sent to the GPU: synthetic bokeh only in Portrait without an OEM Bokeh extension. */
    fun effectiveLook(): LookState {
        val portraitOn = mode == CaptureMode.PORTRAIT && activeExtension != "BOKEH" && quality.portraitBlur
        val amount = when {
            !settings.enhancePhotos || mode.isVideo || mode == CaptureMode.PRO -> 0f
            mode == CaptureMode.NIGHT -> 1f
            else -> .55f
        }
        return look.copy(portrait = look.portrait.copy(enabled = portraitOn), photoEnhancement = amount)
    }
}


internal class WidePair(
    val main: CameraLens,
    val ultra: CameraLens,
    private val mainRange: FloatSpan,
    private val ultraRange: FloatSpan,
    private val force100x: Boolean,
    private val lockedCamera: String?,
) {
    val scale = ultra.equivalentFocalMm / main.equivalentFocalMm
    val minimum = if (lockedCamera == main.cameraId) 1f else scale
    val maximum = if (lockedCamera == ultra.cameraId && !force100x) ultraRange.upper * scale
        else ZoomMath.effectiveMaxZoom(mainRange, force100x)

    fun lensAt(display: Float) = if (lockedCamera == ultra.cameraId ||
        (lockedCamera == null && display < 1f)) ultra else main

    fun split(requested: Float): HybridZoomSplit {
        val display = requested.coerceIn(minimum, maximum)
        if (lensAt(display) == main) return ZoomMath.split(display, mainRange, force100x)
        val native = display / scale
        val hardware = ultraRange.clamp(native)
        return HybridZoomSplit(display, hardware, (native / hardware).coerceAtLeast(1f))
    }
}

private fun CameraUiState.standaloneWidePair(): WidePair? {
    val p = profile ?: return null
    val current = lens ?: return null
    if (current.facing != LensFacing.BACK || caps == null || caps.zoomRange.lower < 1f) return null
    val main = p.defaultLens?.takeIf { it.kind == LensKind.WIDE } ?: return null
    val mainCaps = p.capabilitiesFor(main) ?: return null
    if (mainCaps.zoomRange.lower < 1f) return null
    val ultra = p.lenses.firstOrNull { it.kind == LensKind.ULTRA_WIDE && it.facing == LensFacing.BACK &&
        it.cameraId != main.cameraId && it.cameraId != unavailableUltraId } ?: return null
    if (current.cameraId != main.cameraId && current.cameraId != ultra.cameraId) return null
    val scale = ultra.equivalentFocalMm / main.equivalentFocalMm
    if (scale !in .1f..0.95f) return null
    val uc = p.capabilitiesFor(ultra) ?: return null
    if (mode == CaptureMode.PRO && !uc.supportsManualExposure &&
        !uc.supportsManualFocus && !uc.supportsExposureCompensation) return null
    if (mode == CaptureMode.SLOW_MOTION && uc.maxAeFps < 60) return null
    return WidePair(main, ultra, mainCaps.zoomRange, uc.zoomRange, settings.force100xZoom,
        if (videoBusy || capturing) current.cameraId else null)
}

internal fun CameraUiState.withBoundMinZoom(minimum: Float?): CameraUiState {
    val active = caps ?: return this
    val original = profile?.capabilitiesFor(lens) ?: return this
    if (original.facing != LensFacing.BACK || original.zoomRange.lower >= 1f) return this
    val lower = minimum?.takeIf { it > 0f && it <= 1f } ?: original.zoomRange.lower
    if (active.zoomRange.lower == lower) return this
    val updated = active.copy(zoomRange = active.zoomRange.copy(lower = lower))
    val target = if (zoom < lower && lower == 1f) profile.defaultLens else lens
    return copy(caps = updated, lens = target, zoom = zoom.coerceAtLeast(lower))
}

internal fun supportsFrameRate(caps: CameraCapabilities?, fps: Int): Boolean = when (fps) {
    24 -> caps == null || caps.aeFpsRanges.isEmpty() || caps.aeFpsRanges.any { it.upper == 24 }
    60 -> caps == null || caps.supports60Fps || (caps.supportsHighSpeed && caps.maxHighSpeedFps >= 60)
    else -> fps == 30
}

internal fun CameraUiState.requestedVideoRate(): Int =
    settings.videoFps.takeIf { supportsFrameRate(caps, it) } ?: 30

/** Lens labels on one logical camera and torch changes are live controls, not session changes. */
internal fun SessionConfig?.matchesStream(other: SessionConfig?): Boolean =
    this != null && other != null && lens.cameraId == other.lens.cameraId && lens.facing == other.lens.facing &&
        copy(lens = other.lens, flash = other.flash) == other

internal fun CameraUiState.actionModeRequested() = mode == CaptureMode.VIDEO && actionRequested

/** Only a rear camera fixed to the phone shares the gyroscope's coordinate system. */
internal fun CameraUiState.canUseActionGyro(range: VideoRange?, available: Boolean) =
    mode == CaptureMode.VIDEO && range == VideoRange.SDR && available && lens?.facing == LensFacing.BACK

/** HDR/Dolby video goes straight to the native recorder and bypasses the GL stabilizer. */
internal fun useGyroForVideo(
    mode: CaptureMode,
    range: VideoRange,
    preference: StabilizationMode,
    actionRequested: Boolean,
    nativeAction: Boolean,
): Boolean = mode.isVideo && range == VideoRange.SDR && !nativeAction &&
    (preference == StabilizationMode.GYRO_EIS || (mode == CaptureMode.VIDEO && actionRequested))
