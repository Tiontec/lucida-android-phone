package com.littlekenzy.lumencam.camera.camerax

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.ColorSpaceTransform
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.DynamicRange
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import com.littlekenzy.lumencam.domain.model.VideoRange
import com.littlekenzy.lumencam.domain.model.VideoResolution
import kotlinx.coroutines.CompletableDeferred
import java.io.File
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.concurrent.futures.await
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.Observer
import com.littlekenzy.lumencam.camera.util.ActionResponse
import com.littlekenzy.lumencam.camera.util.CameraMath
import com.littlekenzy.lumencam.camera.util.StreamZoom
import com.littlekenzy.lumencam.camera.util.canOverrideZoom
import com.littlekenzy.lumencam.camera.util.CameraMath.toRange
import com.littlekenzy.lumencam.domain.camera.CameraController
import com.littlekenzy.lumencam.domain.camera.CameraOperationException
import com.littlekenzy.lumencam.domain.camera.CameraSessionState
import com.littlekenzy.lumencam.domain.camera.CapturedPhoto
import com.littlekenzy.lumencam.domain.camera.ExposureInfo
import com.littlekenzy.lumencam.domain.camera.PreviewTarget
import com.littlekenzy.lumencam.domain.model.AspectRatioMode
import com.littlekenzy.lumencam.domain.model.CameraBackend
import com.littlekenzy.lumencam.domain.model.CameraCapabilities
import com.littlekenzy.lumencam.domain.model.CaptureMode
import com.littlekenzy.lumencam.domain.model.FlashMode
import com.littlekenzy.lumencam.domain.model.LensFacing
import com.littlekenzy.lumencam.domain.model.ManualSettings
import com.littlekenzy.lumencam.domain.model.PhotoRequest
import com.littlekenzy.lumencam.domain.model.SessionConfig
import com.littlekenzy.lumencam.domain.model.StabilizationMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "CameraXController"

/**
 * Primary camera backend built on CameraX.
 *
 *  - Preview is delivered into the GPU pipeline through a custom SurfaceProvider (no
 *    PreviewView), so the renderer owns presentation.
 *  - CameraX Extensions provide OEM Night / Bokeh / HDR when the device ships them.
 *  - Manual ISO / shutter / focus / white balance go through Camera2Interop on devices
 *    with MANUAL_SENSOR; everything else silently stays automatic.
 *  - The controller owns a private LifecycleOwner so the ViewModel decides exactly when
 *    the camera is open (start = RESUMED, stop = CREATED -> CameraX closes the device).
 */
@OptIn(ExperimentalCamera2Interop::class)
class CameraXController(
    private val context: Context,
    private val capabilitiesProvider: (String) -> CameraCapabilities?,
) : CameraController {

    override val backend = CameraBackend.CAMERAX

    private val _state = MutableStateFlow<CameraSessionState>(CameraSessionState.Idle)
    override val state: StateFlow<CameraSessionState> = _state.asStateFlow()
    @Volatile private var streamZoom: StreamZoom? = null
    @Volatile private var action: ActionResponse? = null
    override val actionStabilization: Boolean get() = action?.rejected == false

    private val _exposure = MutableStateFlow<ExposureInfo?>(null)
    override val exposureInfo: StateFlow<ExposureInfo?> = _exposure.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainExecutor = ContextCompat.getMainExecutor(context)
    private val captureExecutor = Executors.newSingleThreadExecutor()
    private val owner = ControllerLifecycleOwner()

    private var provider: ProcessCameraProvider? = null
    private var extensions: ExtensionsManager? = null
    private var camera: Camera? = null
    private var preview: Preview? = null
    private var imageCapture: ImageCapture? = null
    private var config: SessionConfig? = null
    private var stateObserver: Observer<CameraState>? = null
    private var manual = ManualSettings.AUTO
    private var flash = FlashMode.OFF
    private var lastExposureUpdate = 0L
    private var aeAfLocked = false
    private var evRelockTemporarilyUnlocked = false
    private var hasManualInterop = false
    private var lastMeterPoint: Pair<Float, Float>? = null
    private var aeLockJob: Job? = null
    private var lastAppliedEvIndex: Int? = null
    @Volatile private var lastAfState: Int? = null
    @Volatile private var displayRotation = android.view.Surface.ROTATION_0

    override fun setDisplayRotation(surfaceRotation: Int) {
        displayRotation = surfaceRotation
        preview?.targetRotation = surfaceRotation
    }

    private var videoCapture: VideoCapture<Recorder>? = null
    private var nativeRecording: Recording? = null
    private var nativeDone: CompletableDeferred<Boolean>? = null
    private var nativeFile: File? = null

    override val nativeHdrVideo: Boolean get() = videoCapture != null

    /** 设备声明支持才返回对应的动态范围；杜比视界只有带杜比编码器的机型才有 */
    private fun nativeRange(p: ProcessCameraProvider, selector: CameraSelector, config: SessionConfig): DynamicRange? {
        if (config.mode != CaptureMode.VIDEO) return null
        val wanted = when (config.videoRange) {
            VideoRange.SDR -> return null
            VideoRange.HLG -> DynamicRange.HLG_10_BIT
            VideoRange.DOLBY_VISION -> DynamicRange.DOLBY_VISION_10_BIT
        }
        val supported = runCatching {
            val info = selector.filter(p.availableCameraInfos).first()
            wanted in Recorder.getVideoCapabilities(info).supportedDynamicRanges
        }.getOrDefault(false)
        return if (supported) wanted else null
    }

    override val nativeRecordingFinished: Boolean get() = nativeDone?.isCompleted == true

    @SuppressLint("MissingPermission")
    override fun startNativeRecording(file: File, audio: Boolean, orientationDegrees: Int): Boolean {
        val capture = videoCapture ?: return false
        if (nativeRecording != null) return false
        // The activity is portrait-locked. Record in the physical orientation at shutter time.
        capture.targetRotation = CameraMath.surfaceRotationForOrientation(orientationDegrees)
        var pending = capture.output.prepareRecording(context, FileOutputOptions.Builder(file).build())
        if (audio) pending = pending.withAudioEnabled()
        val done = CompletableDeferred<Boolean>()
        nativeRecording = pending.start(mainExecutor) { event ->
            if (event is VideoRecordEvent.Finalize) {
                // A failed codec may leave an MP4 header but no usable frames.
                done.complete(!event.hasError() && event.recordingStats.recordedDurationNanos > 0L)
            }
        }
        nativeDone = done
        nativeFile = file
        return true
    }

    override fun pauseNativeRecording(paused: Boolean) {
        if (paused) nativeRecording?.pause() else nativeRecording?.resume()
    }

    override suspend fun stopNativeRecording(): File? {
        val active = nativeRecording ?: return null
        // Snapshot this recording before suspending. A later take must never replace its file.
        val file = nativeFile ?: return null
        val done = nativeDone ?: return null
        nativeRecording = null
        nativeFile = null
        nativeDone = null
        active.stop()
        val ok = withTimeoutOrNull(15_000L) { done.await() } == true
        if (!ok || file.length() == 0L) {
            file.delete()
            return null
        }
        return file
    }

    override suspend fun start(config: SessionConfig, target: PreviewTarget) = withContext(Dispatchers.Main.immediate) {
        releaseStreamControls()
        _state.value = CameraSessionState.Opening
        try {
            val p = provider ?: ProcessCameraProvider.getInstance(context).await().also { provider = it }
            val caps = capabilitiesProvider(config.lens.cameraId)
            val baseSelector = selectorFor(config.lens.cameraId)
            if (!p.hasCamera(baseSelector)) throw CameraOperationException("此镜头不可用")

            val extensionMode = extensionModeFor(config)
            var ext: String? = null
            var selector = baseSelector
            if (extensionMode != null) {
                val em = extensions ?: runCatching { ExtensionsManager.getInstanceAsync(context, p).await() }
                    .getOrNull()?.also { extensions = it }
                if (em != null && runCatching { em.isExtensionAvailable(baseSelector, extensionMode) }.getOrDefault(false)) {
                    selector = em.getExtensionEnabledCameraSelector(baseSelector, extensionMode)
                    ext = extensionName(extensionMode)
                }
            }

            // Try with extension first, then without, then with conservative defaults.
            val attempts = buildList {
                add(Triple(selector, ext, true))
                if (ext != null) add(Triple(baseSelector, null, true))
                add(Triple(baseSelector, null, false))
            }
            // HDR 录像组合绑定失败时，最后一轮退回普通录像
            var hdrRange = nativeRange(p, baseSelector, config)
            val recorderStabilization = config.actionMode && hdrRange != null && runCatching {
                val info = baseSelector.filter(p.availableCameraInfos).first()
                Recorder.getVideoCapabilities(info).isStabilizationSupported
            }.getOrDefault(false)
            var bound: Camera? = null
            var usedExt: String? = null
            var lastError: Throwable? = null
            val rounds = if (hdrRange != null) attempts + attempts else attempts
            for ((index, attempt) in rounds.withIndex()) {
                val (sel, e, tuned) = attempt
                if (index == attempts.size) hdrRange = null
                try {
                    p.unbindAll()
                    val useCases = buildUseCases(config, caps, target, tuned = tuned && e == null,
                        range = hdrRange, recorderStabilization = recorderStabilization && hdrRange != null)
                    bound = p.bindToLifecycle(owner, sel, *useCases.toTypedArray())
                    usedExt = e
                    break
                } catch (t: Throwable) {
                    Log.w(TAG, "bind attempt failed (ext=$e tuned=$tuned)", t)
                    lastError = t
                }
            }
            val cam = bound ?: throw CameraOperationException(CameraMath.friendlyError(lastError ?: IllegalStateException("bind failed")), lastError)
            camera = cam
            this@CameraXController.config = config
            owner.resume()
            observeState(cam, config, usedExt)

            val cadence = if (config.mode.isVideo) config.targetFps else caps?.maxAeFps ?: 60
            streamZoom = StreamZoom(Handler(Looper.getMainLooper()), cadence, Float.NaN) { ratio ->
                if (camera !== cam) return@StreamZoom
                val zs = cam.cameraInfo.zoomState.value
                val clamped = if (zs != null) ratio.coerceIn(zs.minZoomRatio, zs.maxZoomRatio) else ratio
                cam.cameraControl.setZoomRatio(clamped)
            }
            setZoomRatio(config.lens.zoomRatio)
            aeLockJob?.cancel()
            aeAfLocked = false
            evRelockTemporarilyUnlocked = false
            hasManualInterop = false
            lastMeterPoint = null
            lastAppliedEvIndex = null
            lastAfState = null
            flash = config.flash
            applyFlash()
            applyManual(manual)
            val res = preview?.resolutionInfo?.resolution
            _state.value = CameraSessionState.Ready(
                cameraId = config.lens.cameraId,
                backend = backend,
                activeExtension = usedExt,
                previewWidth = res?.width ?: 0,
                previewHeight = res?.height ?: 0,
                maxFps = config.targetFps,
            )
        } catch (t: Throwable) {
            releaseStreamControls()
            Log.e(TAG, "start failed", t)
            _state.value = CameraSessionState.Error(
                (t as? CameraOperationException)?.message ?: CameraMath.friendlyError(t),
            )
        }
    }

    private fun buildUseCases(
        config: SessionConfig, caps: CameraCapabilities?, target: PreviewTarget, tuned: Boolean,
        range: DynamicRange?, recorderStabilization: Boolean,
    ): List<UseCase> {
        val ratio = when (config.aspect) {
            AspectRatioMode.RATIO_16_9, AspectRatioMode.FULL -> AspectRatio.RATIO_16_9
            else -> AspectRatio.RATIO_4_3
        }
        val aspectStrategy = AspectRatioStrategy(ratio, AspectRatioStrategy.FALLBACK_RULE_AUTO)

        val longEdge = if (config.mode.isVideo) {
            minOf(config.videoResolution.longEdge, config.quality.maxVideoLongEdge)
        } else config.quality.previewMaxLongEdge
        val shortEdge = if (ratio == AspectRatio.RATIO_16_9) longEdge * 9 / 16 else longEdge * 3 / 4
        val previewSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(aspectStrategy)
            .setResolutionStrategy(ResolutionStrategy(Size(longEdge, shortEdge), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
            .build()

        val previewBuilder = Preview.Builder()
            .setResolutionSelector(previewSelector)
            .setTargetRotation(displayRotation)

        val extender = Camera2Interop.Extender(previewBuilder)
        val inAction = config.mode == CaptureMode.VIDEO && config.actionMode
        val nativeAction = tuned && inAction && caps != null &&
            (caps.supportsPreviewStabilization || caps.supportsVideoStabilization)
        val stabilizeRecorder = nativeAction && recorderStabilization && caps?.supportsVideoStabilization == true
        action = if (nativeAction) ActionResponse() else null
        extender.setSessionCaptureCallback(exposureCallback(action))
        val ch = if (tuned) characteristicsFor(config.lens.cameraId) else null
        if (tuned && caps != null) {
            val fpsRange = when (config.mode) {
                CaptureMode.NIGHT -> CameraMath.pickFpsRange(caps.aeFpsRanges, 30, lowLight = true)
                CaptureMode.SLOW_MOTION -> CameraMath.pickFpsRange(caps.aeFpsRanges, caps.maxAeFps)
                CaptureMode.VIDEO, CaptureMode.TIME_LAPSE -> CameraMath.pickFpsRange(caps.aeFpsRanges, config.targetFps)
                CaptureMode.PHOTO -> if (config.livePhoto) CameraMath.pickSmoothPhotoFpsRange(caps.aeFpsRanges)
                    else CameraMath.pickPreviewFpsRange(caps.aeFpsRanges)
                else -> CameraMath.pickPreviewFpsRange(caps.aeFpsRanges)
            }
            fpsRange?.let {
                val range = it.toRange()
                // Set BOTH CameraX's target frame rate and Camera2 AE range so OEM HALs
                // don't override our 30/60 fps floor with a variable 7-30 fps preview range.
                previewBuilder.setTargetFrameRate(range)
                extender.setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, range)
            }
            if (config.mode.isVideo) {
                if (config.mode == CaptureMode.VIDEO && Build.VERSION.SDK_INT >= 34 &&
                    ch?.canOverrideZoom() == true
                ) {
                    extender.setCaptureRequestOption(CaptureRequest.CONTROL_SETTINGS_OVERRIDE,
                        CameraMetadata.CONTROL_SETTINGS_OVERRIDE_ZOOM)
                }
                // Switch the hardware ISP to its low-latency video pipeline (avoids heavy still-ISP stalls).
                extender.setCaptureRequestOption(
                    CaptureRequest.CONTROL_CAPTURE_INTENT,
                    CameraMetadata.CONTROL_CAPTURE_INTENT_VIDEO_RECORD,
                )
            } else {
                // Enable 50/60 Hz antibanding for backlit laptop screens / indoor lighting.
                // (Never set CONTROL_AF_MODE via Camera2Interop.Extender — ALWAYS_OVERRIDE would
                // clobber FocusMeteringControl tap-to-focus and Pro manual focus; CameraX already
                // defaults still sessions to CONTROL_AF_MODE_CONTINUOUS_PICTURE.)
                val antibanding = ch?.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_ANTIBANDING_MODES) ?: intArrayOf()
                if (CameraMetadata.CONTROL_AE_ANTIBANDING_MODE_AUTO in antibanding) {
                    extender.setCaptureRequestOption(
                        CaptureRequest.CONTROL_AE_ANTIBANDING_MODE,
                        CameraMetadata.CONTROL_AE_ANTIBANDING_MODE_AUTO,
                    )
                }
            }
            // Hardware Preview EIS + OIS for STANDARD: on Android 13+ (API 33+), PREVIEW_STABILIZATION
            // actually stabilizes the Preview SurfaceTexture stream that our GL recorder captures.
            // In GYRO_EIS mode both hardware EIS and OIS are explicitly disabled so our 3D quaternion
            // gyro stabilizer has a clean, uncompensated optical stream (zero double-correction).
            if (config.mode.isVideo && (caps.supportsPreviewStabilization || caps.supportsVideoStabilization)) {
                val wantNative = nativeAction || config.stabilization == StabilizationMode.STANDARD
                val usePreviewStab = wantNative && !stabilizeRecorder &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    caps.supportsPreviewStabilization
                // Preview OFF overrides a VideoCapture ON. Leave Preview unspecified when
                // the system recorder supports a dedicated, higher-quality EIS stream.
                if (!stabilizeRecorder) previewBuilder.setPreviewStabilizationEnabled(usePreviewStab)
                val hwMode = when {
                    usePreviewStab -> CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION
                    wantNative && caps.supportsVideoStabilization -> CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
                    else -> CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF
                }
                extender.setCaptureRequestOption(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, hwMode)
            }
            if (caps.supportsOis) {
                val wantOis = if (config.mode.isVideo) {
                    !inAction && config.stabilization == StabilizationMode.STANDARD
                } else {
                    config.stabilization != StabilizationMode.OFF
                }
                extender.setCaptureRequestOption(
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                    if (wantOis) CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
                    else CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF,
                )
            }
        }
        if (!tuned && inAction && caps != null) {
            // The conservative bind is a potential software fallback, never stack it with OIS.
            if (caps.supportsOis) extender.setCaptureRequestOption(
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF)
            if (caps.supportsPreviewStabilization || caps.supportsVideoStabilization) {
                extender.setCaptureRequestOption(
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
            }
        }
        // 取景保持 SDR（滤镜管线是 8 位），只有录像流走 10 位
        if (range != null) previewBuilder.setDynamicRange(DynamicRange.SDR)
        val pv = previewBuilder.build()
        val mirrored = config.lens.facing == LensFacing.FRONT
        pv.setSurfaceProvider(mainExecutor) { request -> provideSurface(request, target, mirrored) }
        preview = pv

        val useCases = mutableListOf<UseCase>(pv)
        imageCapture = null
        videoCapture = null
        if (range != null) {
            val quality = when (config.videoResolution) {
                VideoResolution.UHD -> Quality.UHD
                VideoResolution.FHD -> Quality.FHD
                VideoResolution.HD -> Quality.HD
            }
            val recorder = Recorder.Builder()
                .setQualitySelector(QualitySelector.from(quality, FallbackStrategy.lowerQualityOrHigherThan(quality)))
                .build()
            val capture = VideoCapture.Builder(recorder)
                .apply { if (stabilizeRecorder) setVideoStabilizationEnabled(true) }
                .setDynamicRange(range)
                .setTargetFrameRate(android.util.Range(config.targetFps, config.targetFps))
                .setTargetRotation(displayRotation)
                .build()
            useCases.add(capture)
            videoCapture = capture
        }
        if (!config.mode.isVideo) {
            val targetAspectFloat = if (ratio == AspectRatio.RATIO_16_9) 16f / 9f else 4f / 3f
            val captureSelector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(aspectStrategy)
                .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                .setResolutionFilter { sizes, _ -> CameraMath.rankStillAndroidSizes(sizes, targetAspectFloat) }
                .build()
            val icBuilder = ImageCapture.Builder()
                // Always maximize still image quality: enables CameraX AfTask + full OEM multi-frame
                // ISP detail/sharpening instead of MINIMIZE_LATENCY's skipped AF & fast single-frame path.
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setResolutionSelector(captureSelector)
                .setTargetRotation(displayRotation)
                .setJpegQuality(config.jpegQuality.coerceIn(70, 100))
            if (tuned && caps != null) {
                val icExt = Camera2Interop.Extender(icBuilder)
                val edgeModes = ch?.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES) ?: intArrayOf()
                if (CameraMetadata.EDGE_MODE_HIGH_QUALITY in edgeModes) {
                    icExt.setCaptureRequestOption(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_HIGH_QUALITY)
                }
                val nrModes = ch?.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES) ?: intArrayOf()
                if (CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY in nrModes) {
                    icExt.setCaptureRequestOption(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY)
                }
                val shadingModes = ch?.get(CameraCharacteristics.SHADING_AVAILABLE_MODES) ?: intArrayOf()
                if (CameraMetadata.SHADING_MODE_HIGH_QUALITY in shadingModes) {
                    icExt.setCaptureRequestOption(CaptureRequest.SHADING_MODE, CameraMetadata.SHADING_MODE_HIGH_QUALITY)
                }
                val aberrationModes = ch?.get(CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES) ?: intArrayOf()
                if (CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY in aberrationModes) {
                    icExt.setCaptureRequestOption(
                        CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE,
                        CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY,
                    )
                }
                val antibanding = ch?.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_ANTIBANDING_MODES) ?: intArrayOf()
                if (CameraMetadata.CONTROL_AE_ANTIBANDING_MODE_AUTO in antibanding) {
                    icExt.setCaptureRequestOption(
                        CaptureRequest.CONTROL_AE_ANTIBANDING_MODE,
                        CameraMetadata.CONTROL_AE_ANTIBANDING_MODE_AUTO,
                    )
                }
                if (caps.supportsOis) {
                    val wantOis = config.stabilization != StabilizationMode.OFF
                    icExt.setCaptureRequestOption(
                        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                        if (wantOis) CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
                        else CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF,
                    )
                }
            }
            val ic = icBuilder.build()
            imageCapture = ic
            useCases.add(ic)
        }
        return useCases
    }

    /** Hands the renderer's SurfaceTexture to CameraX and forwards rotation updates. */
    private fun provideSurface(request: SurfaceRequest, target: PreviewTarget, mirrored: Boolean) {
        scope.launch {
            val res = request.resolution
            val input = try {
                target.acquireInput(res.width, res.height)
            } catch (t: Throwable) {
                request.willNotProvideSurface()
                _state.value = CameraSessionState.Error(t.message ?: "预览画面不可用", recoverable = false)
                return@launch
            }
            request.setTransformationInfoListener(mainExecutor) { info ->
                target.setStreamTransform(info.rotationDegrees, mirrored)
            }
            request.provideSurface(input.surface, mainExecutor) { target.releaseInput(input) }
        }
    }

    private fun exposureCallback(bound: ActionResponse?) = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            if (bound != null && bound === action &&
                bound.observe(result.get(CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE))
            ) {
                val ready = _state.value as? CameraSessionState.Ready
                if (ready != null) _state.compareAndSet(ready, ready.copy(actionRejected = true))
            }
            val afState = result.get(CaptureResult.CONTROL_AF_STATE)
            lastAfState = afState
            val now = System.currentTimeMillis()
            if (now - lastExposureUpdate < 200) return
            lastExposureUpdate = now
            _exposure.value = ExposureInfo(
                iso = result.get(CaptureResult.SENSOR_SENSITIVITY),
                exposureTimeNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME),
                focusDistanceDiopters = result.get(CaptureResult.LENS_FOCUS_DISTANCE),
                afLocked = afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                rollingShutterSkewNs = result.get(CaptureResult.SENSOR_ROLLING_SHUTTER_SKEW),
            )
        }
    }

    private fun characteristicsFor(cameraId: String): CameraCharacteristics? = runCatching {
        val mgr = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        mgr.getCameraCharacteristics(cameraId)
    }.getOrNull()

    private fun observeState(cam: Camera, config: SessionConfig, ext: String?) {
        stateObserver?.let { camera?.cameraInfo?.cameraState?.removeObserver(it) }
        val obs = Observer<CameraState> { s ->
            val err = s.error
            if (err != null) {
                _state.value = CameraSessionState.Error(messageFor(err.code), recoverable = err.type == CameraState.ErrorType.RECOVERABLE)
            } else if (s.type == CameraState.Type.OPEN && _state.value is CameraSessionState.Error) {
                val res = preview?.resolutionInfo?.resolution
                _state.value = CameraSessionState.Ready(config.lens.cameraId, backend, ext, res?.width ?: 0, res?.height ?: 0, config.targetFps)
            }
        }
        cam.cameraInfo.cameraState.observe(owner, obs)
        stateObserver = obs
    }

    private fun messageFor(code: Int): String = when (code) {
        CameraState.ERROR_CAMERA_IN_USE, CameraState.ERROR_MAX_CAMERAS_IN_USE -> "相机正被其他应用使用。"
        CameraState.ERROR_CAMERA_DISABLED -> "相机已被设备策略禁用。"
        CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED -> "请关闭勿扰模式后再使用相机。"
        CameraState.ERROR_STREAM_CONFIG -> "不支持此相机配置，请尝试其他模式。"
        CameraState.ERROR_CAMERA_FATAL_ERROR -> "相机意外停止，请重新打开应用。"
        else -> "相机暂时不可用。"
    }

    private fun releaseStreamControls() {
        streamZoom?.close()
        streamZoom = null
        action = null
        stateObserver?.let { camera?.cameraInfo?.cameraState?.removeObserver(it) }
        stateObserver = null
    }

    override suspend fun stop() = withContext(Dispatchers.Main.immediate) {
        releaseStreamControls()
        aeLockJob?.cancel()
        aeAfLocked = false
        evRelockTemporarilyUnlocked = false
        lastMeterPoint = null
        lastAppliedEvIndex = null
        lastAfState = null
        owner.pause()
        provider?.unbindAll()
        camera = null
        preview = null
        imageCapture = null
        videoCapture = null
        _state.value = CameraSessionState.Idle
    }

    override suspend fun capturePhoto(request: PhotoRequest): CapturedPhoto = withContext(Dispatchers.Main.immediate) {
        val ic = imageCapture ?: throw CameraOperationException("此模式下无法拍照")
        val cfg = config ?: throw CameraOperationException("相机未就绪")
        val cam = camera
        ic.targetRotation = CameraMath.surfaceRotationForOrientation(request.deviceOrientationDegrees)

        // When Flash is ON, light the LED IMMEDIATELY on shutter press (<20 ms) instead of
        // waiting through a dark 400-600 ms CameraX precapture lag, let AE settle briefly on
        // the flash-lit scene, capture the flash-lit JPEG, then switch the LED cleanly off.
        val instantFlash = flash == FlashMode.ON && cam?.cameraInfo?.hasFlashUnit() == true
        if (instantFlash && cam != null) {
            runCatching { withTimeoutOrNull(250) { cam.cameraControl.enableTorch(true).await() } }
            delay(180)
        }

        // Ensure autofocus has actually locked on close/detailed subjects (e.g. text/numbers on
        // a laptop screen) before taking the still. Zero wait when AF is already focused.
        val caps = capabilitiesProvider(cfg.lens.cameraId)
        ensureAutofocusReady(cam, preview, caps, request.burst)

        ic.flashMode = when (flash) {
            FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
            FlashMode.ON -> ImageCapture.FLASH_MODE_ON
            else -> ImageCapture.FLASH_MODE_OFF
        }
        val ts = System.currentTimeMillis()
        val file = File(context.cacheDir, "cap_$ts.jpg")
        val options = ImageCapture.OutputFileOptions.Builder(file)
            .setMetadata(ImageCapture.Metadata().apply { isReversedHorizontal = false })
            .build()
        val startedNotified = AtomicBoolean(false)
        try {
            suspendCancellableCoroutine { cont ->
                ic.takePicture(options, captureExecutor, object : ImageCapture.OnImageSavedCallback {
                    override fun onCaptureStarted() {
                        if (startedNotified.compareAndSet(false, true)) request.onCaptureStarted?.invoke()
                    }

                    override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                        if (startedNotified.compareAndSet(false, true)) request.onCaptureStarted?.invoke()
                        cont.resume(Unit)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        file.delete()
                        cont.resumeWithException(CameraOperationException(captureMessage(exception), exception))
                    }
                })
            }
        } finally {
            if (instantFlash && cam != null && flash != FlashMode.TORCH) {
                runCatching { cam.cameraControl.enableTorch(false) }
            }
        }
        CapturedPhoto(jpegFile = file, rawFile = null, timestampMs = ts, facing = cfg.lens.facing)
    }

    /**
     * Prevents out-of-focus still captures when continuous AF is mid-scan or settled unfocused
     * (common on backlit screens and close-up text). Returns immediately with 0 ms overhead if
     * the lens is already focused, locked by user, manual-focus, fixed-focus, or in burst mode.
     */
    private suspend fun ensureAutofocusReady(
        cam: Camera?,
        pv: Preview?,
        caps: CameraCapabilities?,
        burst: Boolean,
    ) {
        if (burst || cam == null || pv == null || aeAfLocked || manual.focusDiopters != null) return
        if ((caps?.minFocusDistanceDiopters ?: 0f) <= 0f) return

        fun isFocused(s: Int?) =
            s == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED || s == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED

        fun isScanning(s: Int?) =
            s == CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN || s == CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN

        if (isFocused(lastAfState)) return

        if (isScanning(lastAfState)) {
            val deadline = System.currentTimeMillis() + 600L
            while (System.currentTimeMillis() < deadline && isScanning(lastAfState)) {
                delay(25)
            }
            if (isFocused(lastAfState)) return
        }

        // AF is INACTIVE, PASSIVE_UNFOCUSED, or NOT_FOCUSED_LOCKED: trigger a crisp AF-only sweep
        // (FLAG_AF only so good exposure is untouched) before releasing the shutter.
        runCatching {
            val pt = lastMeterPoint ?: (0.5f to 0.5f)
            val afPoint = SurfaceOrientedMeteringPointFactory(1f, 1f, pv).createPoint(pt.first, pt.second, 0.08f)
            val action = FocusMeteringAction.Builder(afPoint, FocusMeteringAction.FLAG_AF)
                .setAutoCancelDuration(3, TimeUnit.SECONDS)
                .build()
            if (cam.cameraInfo.isFocusMeteringSupported(action)) {
                withTimeoutOrNull(850L) { cam.cameraControl.startFocusAndMetering(action).await() }
            }
        }.onFailure { Log.w(TAG, "pre-capture AF sweep failed", it) }
    }

    private fun captureMessage(e: ImageCaptureException) = when (e.imageCaptureError) {
        ImageCapture.ERROR_FILE_IO -> "Couldn't write the photo – is storage full?"
        ImageCapture.ERROR_CAMERA_CLOSED -> "拍照前相机已关闭。"
        ImageCapture.ERROR_CAPTURE_FAILED -> "拍摄失败，请重试。"
        else -> "Photo capture failed (${e.message})"
    }

    override fun setZoomRatio(ratio: Float) {
        streamZoom?.offer(ratio)
    }

    override fun focusAndMeter(bufferX: Float, bufferY: Float, lock: Boolean) {
        val cam = camera ?: return
        val pv = preview ?: return
        aeLockJob?.cancel()
        evRelockTemporarilyUnlocked = false
        lastMeterPoint = bufferX to bufferY
        // Always release AE lock briefly so the HAL meters down onto the newly tapped lamp first.
        aeAfLocked = false
        applyManual(manual)
        runCatching {
            val factory = SurfaceOrientedMeteringPointFactory(1f, 1f, pv)
            // Tight 8% AF spot locks accurately onto small text/numbers instead of background walls,
            // while a wider 16% AE box keeps scene exposure smooth.
            val afPoint = factory.createPoint(bufferX, bufferY, 0.08f)
            val aePoint = factory.createPoint(bufferX, bufferY, 0.16f)
            val builder = FocusMeteringAction.Builder(afPoint, FocusMeteringAction.FLAG_AF)
                .addPoint(aePoint, FocusMeteringAction.FLAG_AE)
            if (lock) {
                builder.disableAutoCancel()
            } else {
                builder.setAutoCancelDuration(6, TimeUnit.SECONDS)
            }
            val action = builder.build()
            if (cam.cameraInfo.isFocusMeteringSupported(action)) {
                cam.cameraControl.startFocusAndMetering(action)
            }
        }.onFailure { Log.w(TAG, "focus failed", it) }

        if (lock) {
            // Allow ~380 ms for AE to converge on the tapped light source before freezing CONTROL_AE_LOCK.
            aeLockJob = scope.launch {
                delay(380)
                aeAfLocked = true
                applyManual(manual)
            }
        }
    }

    override fun setAeAfLock(locked: Boolean) {
        val cam = camera ?: return
        aeLockJob?.cancel()
        evRelockTemporarilyUnlocked = false
        if (locked) {
            // Re-anchor the current metering point without auto-cancel, then immediately freeze AE/AWB lock
            // at the exposure that has already converged on screen.
            val pv = preview
            val pt = lastMeterPoint ?: (0.5f to 0.5f)
            if (pv != null) {
                runCatching {
                    val factory = SurfaceOrientedMeteringPointFactory(1f, 1f, pv)
                    val afPoint = factory.createPoint(pt.first, pt.second, 0.08f)
                    val aePoint = factory.createPoint(pt.first, pt.second, 0.16f)
                    val action = FocusMeteringAction.Builder(afPoint, FocusMeteringAction.FLAG_AF)
                        .addPoint(aePoint, FocusMeteringAction.FLAG_AE)
                        .disableAutoCancel()
                        .build()
                    if (cam.cameraInfo.isFocusMeteringSupported(action)) {
                        cam.cameraControl.startFocusAndMetering(action)
                    }
                }
            }
            aeAfLocked = true
            applyManual(manual)
        } else {
            cancelFocusAndMeter()
        }
    }

    override fun cancelFocusAndMeter() {
        val cam = camera ?: return
        aeLockJob?.cancel()
        aeAfLocked = false
        evRelockTemporarilyUnlocked = false
        lastMeterPoint = null
        applyManual(manual)
        runCatching { cam.cameraControl.cancelFocusAndMetering() }
    }

    override fun setFlashMode(mode: FlashMode) {
        flash = mode
        applyFlash()
    }

    private fun applyFlash() {
        val cam = camera ?: return
        if (!cam.cameraInfo.hasFlashUnit()) return
        cam.cameraControl.enableTorch(flash == FlashMode.TORCH)
        imageCapture?.flashMode = when (flash) {
            FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
            FlashMode.ON -> ImageCapture.FLASH_MODE_ON
            else -> ImageCapture.FLASH_MODE_OFF
        }
    }

    override fun setManualSettings(settings: ManualSettings) {
        val evChanged = settings.evIndex != manual.evIndex
        manual = settings
        if (aeAfLocked && evChanged) {
            // Camera2 HALs ignore EV compensation changes while CONTROL_AE_LOCK is true:
            // briefly unlock so the new brightness applies cleanly, then re-lock automatically.
            aeLockJob?.cancel()
            evRelockTemporarilyUnlocked = true
            applyManual(settings)
            aeLockJob = scope.launch {
                delay(420)
                evRelockTemporarilyUnlocked = false
                if (aeAfLocked) applyManual(manual)
            }
        } else {
            applyManual(settings)
        }
    }

    /** Manual sensor control through Camera2Interop; only keys the hardware supports are set. */
    @SuppressLint("UnsafeOptInUsageError")
    private fun applyManual(s: ManualSettings) {
        val cam = camera ?: return
        val caps = config?.let { capabilitiesProvider(it.lens.cameraId) }
        val evRange = cam.cameraInfo.exposureState.exposureCompensationRange
        if (cam.cameraInfo.exposureState.isExposureCompensationSupported) {
            val clampedEv = s.evIndex.coerceIn(evRange.lower, evRange.upper)
            if (clampedEv != lastAppliedEvIndex) {
                cam.cameraControl.setExposureCompensationIndex(clampedEv)
                lastAppliedEvIndex = clampedEv
            }
        }
        if (caps == null) return
        val c2 = Camera2CameraControl.from(cam.cameraControl)
        val b = CaptureRequestOptions.Builder()
        var any = false
        val manualExposure = caps.supportsManualExposure && (s.iso != null || s.exposureTimeNs != null)
        if (manualExposure) {
            val iso = caps.isoRange!!.clamp(s.iso ?: 400)
            val exp = caps.exposureTimeRangeNs!!.clamp(s.exposureTimeNs ?: 16_666_666L)
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            b.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso)
            b.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, exp)
            b.setCaptureRequestOption(CaptureRequest.SENSOR_FRAME_DURATION, maxOf(exp, 33_333_333L))
            any = true
        } else if (aeAfLocked && !evRelockTemporarilyUnlocked) {
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, true)
            if (s.whiteBalanceKelvin == null) {
                b.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, true)
            }
            any = true
        }
        val focus = s.focusDiopters
        if (caps.supportsManualFocus && focus != null) {
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            b.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, focus.coerceIn(0f, caps.minFocusDistanceDiopters))
            any = true
        }
        val kelvin = s.whiteBalanceKelvin
        if (caps.supportsManualWhiteBalance && kelvin != null) {
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF)
            b.setCaptureRequestOption(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
            b.setCaptureRequestOption(CaptureRequest.COLOR_CORRECTION_GAINS, CameraMath.kelvinToGains(kelvin))
            b.setCaptureRequestOption(CaptureRequest.COLOR_CORRECTION_TRANSFORM, IDENTITY_TRANSFORM)
            any = true
        }
        if (any) {
            c2.setCaptureRequestOptions(b.build())
            hasManualInterop = true
        } else if (hasManualInterop) {
            c2.clearCaptureRequestOptions()
            hasManualInterop = false
        }
    }

    private fun selectorFor(cameraId: String): CameraSelector = CameraSelector.Builder()
        .addCameraFilter { infos -> infos.filter { Camera2CameraInfo.from(it).cameraId == cameraId } }
        .build()

    private fun extensionModeFor(config: SessionConfig): Int? {
        if (!config.useExtensions) return null
        return when (config.mode) {
            CaptureMode.NIGHT -> ExtensionMode.NIGHT
            CaptureMode.PORTRAIT -> ExtensionMode.BOKEH
            CaptureMode.PHOTO -> if (config.hdr) ExtensionMode.HDR else null
            else -> null
        }
    }

    private fun extensionName(mode: Int) = when (mode) {
        ExtensionMode.NIGHT -> "NIGHT"
        ExtensionMode.BOKEH -> "BOKEH"
        ExtensionMode.HDR -> "HDR"
        else -> "AUTO"
    }

    /** Asks the extensions manager which OEM extensions exist for a camera id. */
    suspend fun probeExtensions(cameraId: String): Set<String> = withContext(Dispatchers.Main.immediate) {
        val p = provider ?: ProcessCameraProvider.getInstance(context).await().also { provider = it }
        val em = extensions ?: runCatching { ExtensionsManager.getInstanceAsync(context, p).await() }.getOrNull()?.also { extensions = it }
            ?: return@withContext emptySet()
        val sel = selectorFor(cameraId)
        if (!runCatching { p.hasCamera(sel) }.getOrDefault(false)) return@withContext emptySet()
        buildSet {
            listOf(ExtensionMode.HDR, ExtensionMode.NIGHT, ExtensionMode.BOKEH).forEach { m ->
                if (runCatching { em.isExtensionAvailable(sel, m) }.getOrDefault(false)) add(extensionName(m))
            }
        }
    }

    private class ControllerLifecycleOwner : LifecycleOwner {
        private val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.CREATED }
        override val lifecycle: Lifecycle get() = registry
        fun resume() { registry.currentState = Lifecycle.State.RESUMED }
        fun pause() { registry.currentState = Lifecycle.State.CREATED }
    }

    companion object {
        private val IDENTITY_TRANSFORM = ColorSpaceTransform(
            intArrayOf(1, 1, 0, 1, 0, 1, 0, 1, 1, 1, 0, 1, 0, 1, 0, 1, 1, 1),
        )
    }
}
