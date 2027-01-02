package com.littlekenzy.lumencam.ui.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.view.Surface
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.littlekenzy.lumencam.camera.capability.CameraCapabilityDetector
import com.littlekenzy.lumencam.camera.util.CameraMath
import com.littlekenzy.lumencam.di.CameraPipelineFactory
import com.littlekenzy.lumencam.domain.camera.CameraController
import com.littlekenzy.lumencam.domain.camera.CameraControllerFactory
import com.littlekenzy.lumencam.domain.camera.CameraSessionState
import com.littlekenzy.lumencam.domain.camera.ExposureInfo
import com.littlekenzy.lumencam.domain.camera.RecordingSpec
import com.littlekenzy.lumencam.domain.model.ActiveLut3DRegistry
import com.littlekenzy.lumencam.domain.model.AspectRatioMode
import com.littlekenzy.lumencam.domain.model.CameraBackend
import com.littlekenzy.lumencam.domain.model.CameraLens
import com.littlekenzy.lumencam.domain.model.CaptureMode
import com.littlekenzy.lumencam.domain.model.DeviceTier
import com.littlekenzy.lumencam.domain.model.FeatureFlags
import com.littlekenzy.lumencam.domain.model.FilterPreset
import com.littlekenzy.lumencam.domain.model.FlashMode
import com.littlekenzy.lumencam.domain.model.LensFacing
import com.littlekenzy.lumencam.domain.model.LookAdjustments
import com.littlekenzy.lumencam.domain.model.ManualSettings
import com.littlekenzy.lumencam.domain.model.PhotoRequest
import com.littlekenzy.lumencam.domain.model.SessionConfig
import com.littlekenzy.lumencam.domain.model.VideoRange
import com.littlekenzy.lumencam.domain.camera.RecordingState
import com.littlekenzy.lumencam.domain.model.StabilizationMode
import com.littlekenzy.lumencam.domain.model.SuperResZoomMode
import com.littlekenzy.lumencam.domain.model.TimerMode
import com.littlekenzy.lumencam.domain.model.ToneCurve
import com.littlekenzy.lumencam.domain.model.VideoResolution
import com.littlekenzy.lumencam.domain.model.ZoomMath
import com.littlekenzy.lumencam.domain.repository.DeviceProfileRepository
import com.littlekenzy.lumencam.domain.repository.SettingsRepository
import com.littlekenzy.lumencam.domain.usecase.CapturePhotoUseCase
import com.littlekenzy.lumencam.domain.usecase.GetAvailableModesUseCase
import com.littlekenzy.lumencam.domain.usecase.ObserveGalleryUseCase
import com.littlekenzy.lumencam.domain.usecase.ResolveQualityProfileUseCase
import com.littlekenzy.lumencam.domain.usecase.SaveVideoUseCase
import com.littlekenzy.lumencam.feature.cleanshot.domain.CaptureBurstUseCase
import com.littlekenzy.lumencam.feature.cleanshot.domain.CleanShotCaptureProgress
import com.littlekenzy.lumencam.feature.eraser.ml.LiveLensHazeAnalyzer
import com.littlekenzy.lumencam.feature.lutstudio.data.LutStudioRepository
import com.littlekenzy.lumencam.feature.lutstudio.domain.ImportLutUseCase
import com.littlekenzy.lumencam.feature.lutstudio.domain.ParseLutUseCase
import com.littlekenzy.lumencam.feature.lutstudio.data.UsageRanker
import com.littlekenzy.lumencam.feature.lutstudio.domain.ApplyLookUseCase
import com.littlekenzy.lumencam.feature.lutstudio.domain.LookTemplate
import com.littlekenzy.lumencam.feature.lutstudio.domain.StoredLutItem
import com.littlekenzy.lumencam.feature.lutstudio.domain.TrackUsageUseCase
import com.littlekenzy.lumencam.feature.lutstudio.worker.RecordingGuard
import com.littlekenzy.lumencam.feature.superres.domain.CaptureSuperResZoomUseCase
import com.littlekenzy.lumencam.feature.superres.domain.SuperResBudget
import com.littlekenzy.lumencam.feature.superres.domain.SuperResProgress
import com.littlekenzy.lumencam.rendering.GlassRegion
import com.littlekenzy.lumencam.rendering.PreviewRect
import com.littlekenzy.lumencam.util.HardwareKeyBus
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import com.littlekenzy.lumencam.domain.model.AppSettings
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import kotlin.math.pow
import kotlin.math.roundToInt

/** One-shot UI side effects (sound / haptics / permission prompts). */
sealed interface CameraEvent {
    data object ShutterFeedback : CameraEvent
    data object RecordStartFeedback : CameraEvent
    data object RecordStopFeedback : CameraEvent
    data object RequestMicPermission : CameraEvent
    data object OpenCleanShotReview : CameraEvent
    data class LightHaptic(val strong: Boolean = false) : CameraEvent
}

/**
 * Orchestrates the camera screen: device profile → session config → controller
 * (CameraX or Camera2) → GPU renderer, plus capture, recording, Live Photo, EIS,
 * look/filters and manual controls.
 *
 * Session (re)configuration requests are funnelled through a CONFLATED channel and a
 * mutex, so rapid UI changes (mode swipes, lens taps) coalesce into at most one pending
 * rebind and never race each other.
 */
@HiltViewModel
class CameraViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val profileRepo: DeviceProfileRepository,
    private val settingsRepo: SettingsRepository,
    private val controllerFactory: CameraControllerFactory,
    pipelineFactory: CameraPipelineFactory,
    private val flags: FeatureFlags,
    private val resolveQuality: ResolveQualityProfileUseCase,
    private val availableModes: GetAvailableModesUseCase,
    private val capturePhoto: CapturePhotoUseCase,
    private val saveVideo: SaveVideoUseCase,
    observeGallery: ObserveGalleryUseCase,
    private val keyBus: HardwareKeyBus,
    private val detector: CameraCapabilityDetector,
    private val captureCleanShotBurst: CaptureBurstUseCase,
    private val captureSuperResZoom: CaptureSuperResZoomUseCase,
    private val lutStudioRepo: LutStudioRepository,
    private val applyLook: ApplyLookUseCase,
    private val trackLutUsage: TrackUsageUseCase,
    private val parseLut: ParseLutUseCase,
    private val importLut: ImportLutUseCase,
) : ViewModel() {

    val renderer = pipelineFactory.createRenderer()
    private val recorder = pipelineFactory.createRecorder(renderer)
    private val live = pipelineFactory.createLivePhoto(renderer)
    private val stabilizer = pipelineFactory.createStabilizer()

    private val _state = MutableStateFlow(CameraUiState())
    val state: StateFlow<CameraUiState> = _state.asStateFlow()
    val renderStats = renderer.stats
    val histogram = renderer.histogram
    val rendererError = renderer.error
    private val _exposure = MutableStateFlow<ExposureInfo?>(null)
    /** Live AE/AF readout (5 Hz) kept out of the main UI state to avoid full recompositions. */
    val exposure: StateFlow<ExposureInfo?> = _exposure.asStateFlow()

    private val _events = MutableSharedFlow<CameraEvent>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** 设置流（公开给 UI：玻璃透明度等在主题层读取）。 */
    val settings: StateFlow<AppSettings> = settingsRepo.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val events: SharedFlow<CameraEvent> = _events

    private var controller: CameraController? = null
    private val zoomAnimator = ZoomAnimator(::applyDisplayZoom)
    private var eisFocalRatios: Pair<Float, Float>? = null
    private val controllerJobs = mutableListOf<Job>()
    private val sessionMutex = Mutex()
    private val bindRequests = Channel<Unit>(Channel.CONFLATED)
    private var lastBound: SessionConfig? = null
    private var actionMonitor: Job? = null
    private var started = false
    private var deviceOrientation = 0
    private var displayRotation = Surface.ROTATION_0
    private var burstJob: Job? = null
    private var cleanShotJob: Job? = null
    private var quickEraseJob: Job? = null
    private var timerJob: Job? = null
    private var messageJob: Job? = null
    private var lookPersistJob: Job? = null
    private var recordingStartMs = 0L
    private var cameraPrefsRestored = false
    private val lensHazeAnalyzer = LiveLensHazeAnalyzer()

    init {
        viewModelScope.launch {
            val initialSettings = async { settingsRepo.settings.first() }
            val profile = runCatching { profileRepo.profile() }.getOrElse {
                showMessage("无法读取当前设备的相机信息。")
                return@launch
            }
            if (profile.lenses.isEmpty()) {
                _state.update { it.copy(loading = false, profile = profile, session = CameraSessionState.Error("本机没有可用的相机。", false)) }
                return@launch
            }
            val settings = initialSettings.await()
            val lens = profile.defaultLens
            val caps = profile.capabilitiesFor(lens)
            val modes = availableModes(flags, caps)
            val restoredMode = if (settings.lastCaptureMode in modes) settings.lastCaptureMode else CaptureMode.PHOTO
            // Never cold-start with the flashlight torch blazing unexpectedly; preserve OFF/AUTO/ON.
            val restoredFlash = if (settings.flashMode == FlashMode.TORCH) FlashMode.OFF else settings.flashMode
            cameraPrefsRestored = true
            _state.update {
                it.copy(
                    loading = false,
                    profile = profile,
                    settings = settings,
                    lens = lens,
                    caps = caps,
                    zoom = lens?.zoomRatio ?: 1f,
                    quality = resolveQuality(profile, settings, flags),
                    modes = modes,
                    mode = restoredMode,
                    flash = if (restoredMode.isVideo) FlashMode.OFF else restoredFlash,
                    timer = if (restoredMode.isVideo) TimerMode.OFF else settings.timerMode,
                    hdr = settings.hdrEnabled,
                    peaking = settings.focusPeaking,
                    zebra = settings.zebraStripes,
                    histogram = settings.histogramEnabled,
                    look = it.look.copy(
                        filter = FilterPreset.byId(settings.lastFilterId),
                        filterIntensity = settings.filterIntensity,
                        adjustments = settings.lookAdjustments,
                        curve = settings.toneCurve,
                        portrait = it.look.portrait.copy(strength = settings.portraitStrength),
                    ),
                )
            }
            requestBind()
        }

        viewModelScope.launch {
            settingsRepo.settings.collect { s ->
                val before = _state.value
                _state.update { st ->
                    val restoredLook = if (!cameraPrefsRestored) {
                        st.look.copy(
                            filter = FilterPreset.byId(s.lastFilterId),
                            filterIntensity = s.filterIntensity,
                            adjustments = s.lookAdjustments,
                            curve = s.toneCurve,
                            portrait = st.look.portrait.copy(strength = s.portraitStrength),
                        )
                    } else st.look
                    st.copy(
                        settings = s,
                        hdr = s.hdrEnabled,
                        look = restoredLook,
                        quality = st.profile?.let { resolveQuality(it, s, flags) } ?: st.quality,
                    )
                }
                keyBus.isListening = started && s.volumeKeyShutter
                if (before.settings.force100xZoom != s.force100xZoom) cancelZoom()
                val after = _state.value
                renderer.setQuality(after.quality)
                renderer.setGlassReflectivity(s.glassReflectivity)
                renderer.setGlassOpacity(s.glassOpacity, s.adaptiveGlass)
                if (before.settings.force100xZoom != s.force100xZoom && !s.force100xZoom) {
                    val split = after.splitZoom(after.zoom)
                    if (split.displayZoom != after.zoom) {
                        _state.update { it.copy(zoom = split.displayZoom) }
                    }
                    controller?.setZoomRatio(split.hardwareZoom)
                    renderer.setExtraDigitalZoom(split.extraDigitalZoom)
                }
                if (before.settings.aspectRatio != s.aspectRatio || before.quality != after.quality ||
                    before.settings.saveRawWithJpeg != s.saveRawWithJpeg || before.settings.preferCamera2 != s.preferCamera2 ||
                    before.settings.videoResolution != s.videoResolution || before.settings.videoFps != s.videoFps ||
                    before.settings.stabilization != s.stabilization || before.settings.livePhoto != s.livePhoto ||
                    before.settings.jpegQuality != s.jpegQuality || before.hdr != s.hdrEnabled
                ) requestBind()
                updateLivePhoto()
            }
        }

        viewModelScope.launch { for (r in bindRequests) bindSession() }

        viewModelScope.launch {
            // Avoid competing with first preview for album IO and thumbnail decoding.
            kotlinx.coroutines.withTimeoutOrNull(1600L) { _state.first { it.ready } }
            observeGallery(appOnly = true).collect { list -> _state.update { it.copy(lastMedia = list.firstOrNull()) } }
        }
        viewModelScope.launch {
            recorder.state.collect { rs ->
                // The GL recorder must never reset the native HDR ticker or a finishing take.
                if (nativeRecorder == null && !_state.value.videoFinishing) publishRecording(rs)
            }
        }
        viewModelScope.launch {
            lutStudioRepo.ensureSeeded()
            val launchTpl = lutStudioRepo.getLaunchTemplate()
            if (launchTpl != null) {
                val tier = _state.value.settings.tierOverride ?: _state.value.profile?.detectedTier ?: DeviceTier.MID
                applyLook.applyTemplate(launchTpl, tier)
            }
        }
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(
                lutStudioRepo.observeMostUsedTemplates(8),
                lutStudioRepo.templates,
                lutStudioRepo.luts,
                ActiveLut3DRegistry.active,
            ) { mostUsed, tpls, luts, active3D ->
                Triple(mostUsed, tpls, luts to active3D)
            }.collect { (mostUsed, tpls, pair) ->
                val (luts, active3D) = pair
                val shelfLimit = _state.value.settings.lutMostUsedShelfSize.coerceIn(4, 8)
                _state.update {
                    it.copy(
                        mostUsedTemplates = mostUsed.take(shelfLimit),
                        studioTemplates = tpls,
                        importedLuts = luts,
                        activeCustomLutName = active3D?.takeIf { p -> p.isValid && p.intensity > 0.001f }?.title,
                    )
                }
                if (active3D != null) renderer.requestRender()
            }
        }
        viewModelScope.launch { keyBus.shutter.collect { onShutter() } }
        viewModelScope.launch {
            _state.map { it.effectiveLook() }.distinctUntilChanged().collect { renderer.setLook(it) }
        }
        viewModelScope.launch {
            _state.map { Triple(it.peaking, it.zebra, (it.histogram || it.settings.lensDirtWarning) && it.quality.histogram) }.distinctUntilChanged()
                .collect { (p, z, h) -> renderer.setAssists(p, z, h) }
        }
        viewModelScope.launch {
            renderer.histogram.collect { bins ->
                val st = _state.value
                if (st.settings.lutSmartSuggestions && st.studioTemplates.isNotEmpty()) {
                    val hint = UsageRanker.classifySceneFromHistogram(
                        histogram = bins,
                        isPortraitMode = st.mode == CaptureMode.PORTRAIT,
                        isHdr = st.hdr,
                        isActionFps60 = st.settings.videoFps >= 60,
                    )
                    val suggestions = UsageRanker.suggestForScene(
                        templates = st.studioTemplates,
                        scene = hint,
                        events = emptyList(),
                        nowMs = System.currentTimeMillis(),
                        limit = 3,
                    )
                    if (suggestions != st.smartSuggestions) {
                        _state.update { it.copy(smartSuggestions = suggestions) }
                    }
                }
                if (!st.settings.lensDirtWarning || !started || st.isRecording || st.cleanShotProgress.active) return@collect
                if (lensHazeAnalyzer.onHistogram(bins)) {
                    _state.update { it.copy(lensDirtBanner = "镜头看起来有脏污，擦拭后画面更清晰。") }
                }
            }
        }
    }

    // ------------------------------------------------------------------ lifecycle

    /** Camera screen visible (ON_START) and camera permission granted. */
    fun onStart() {
        started = true
        keyBus.isListening = _state.value.settings.volumeKeyShutter
        requestBind()
    }

    /** ON_STOP: release the camera so other apps can use it; finish any recording. */
    fun onStop(afterRelease: (() -> Unit)? = null) {
        if (!started) return
        started = false
        cancelZoom()
        keyBus.isListening = false
        burstJob?.cancel()
        cleanShotJob?.cancel()
        quickEraseJob?.cancel()
        timerJob?.cancel()
        actionMonitor?.cancel()
        if (lookPersistJob?.isActive == true) persistLookDebounced(delayMs = 0L)
        _state.update { it.copy(countdown = null, burstCount = 0, cleanShotProgress = CleanShotCaptureProgress(), quickEraseUri = null) }
        viewModelScope.launch {
            stopRecording(feedback = false)
            recordingStopJob?.join()
            sessionMutex.withLock {
                live.disarm()
                stabilizer.stop()
                renderer.setStabilizer(null)
                controller?.stop()
                lastBound = null
                _state.update { it.copy(liveArmed = false, eisActive = false, actionActive = false, aeAfLocked = false, focusPoint = null) }
            }
            afterRelease?.invoke()
        }
    }

    fun onDisplayRotation(surfaceRotation: Int) {
        if (displayRotation == surfaceRotation) return
        displayRotation = surfaceRotation
        renderer.displayRotationDeg = CameraMath.surfaceRotationToDegrees(surfaceRotation)
        controller?.setDisplayRotation(surfaceRotation)
    }

    fun onDeviceOrientation(degrees: Int) {
        if (degrees == deviceOrientation) return
        deviceOrientation = degrees
        _state.update { it.copy(iconRotation = -degrees.toFloat()) }
    }

    private val renderedFrameRotation: Int
        get() = (deviceOrientation + CameraMath.surfaceRotationToDegrees(displayRotation)) % 360

    // --------------------------------------------------------------- session binding

    private fun requestBind() {
        bindRequests.trySend(Unit)
    }

    private fun chooseBackend(st: CameraUiState): CameraBackend {
        val lens = st.lens ?: return CameraBackend.CAMERAX
        // HDR / 杜比视界录像要用 CameraX 的系统录制器
        if (st.mode == CaptureMode.VIDEO && (st.dolby || (st.hdr && hdrKey(st) != noHdrVideoConfig))) return CameraBackend.CAMERAX
        // Use Camera2 TEMPLATE_RECORD for ALL Video mode recording (both 30 fps and 60 fps,
        // 1080p and 4K) so toggling 30 <-> 60 fps never tears down Camera2 <-> CameraX and
        // CONTROL_AE_TARGET_FPS_RANGE locks cleanly to [30, 30] or [60, 60] without OEM CameraX
        // Preview overrides.
        val wantsVideoCamera2 = st.mode == CaptureMode.VIDEO ||
            (st.mode.isVideo && st.settings.videoResolution == VideoResolution.UHD)
        val wantsProCamera2 = st.mode == CaptureMode.PRO &&
            ((st.settings.saveRawWithJpeg && flags.rawCapture && st.caps?.supportsRaw == true) || st.settings.preferCamera2)
        val wantsCamera2 = flags.camera2Backend && (wantsVideoCamera2 || wantsProCamera2)
        return if (wantsCamera2 && controllerFactory.isBackendAvailable(CameraBackend.CAMERA2, lens.cameraId)) CameraBackend.CAMERA2
        else CameraBackend.CAMERAX
    }

    private fun buildConfig(st: CameraUiState): SessionConfig? {
        val lens = st.lens ?: return null
        val caps = st.caps
        val fps = when (st.mode) {
            CaptureMode.VIDEO -> st.requestedVideoRate()
            CaptureMode.SLOW_MOTION -> caps?.maxAeFps ?: 30
            else -> 30
        }
        val range = when {
            st.mode != CaptureMode.VIDEO -> VideoRange.SDR
            st.dolby -> VideoRange.DOLBY_VISION
            st.hdr && hdrKey(st) != noHdrVideoConfig -> VideoRange.HLG
            else -> VideoRange.SDR
        }
        return SessionConfig(
            // A logical lens's label is an anchor (e.g. 0.5×), not the live ratio (e.g. 0.86×).
            lens = lens.copy(zoomRatio = st.hardwareZoom),
            mode = st.mode,
            actionMode = st.actionModeRequested(),
            aspect = st.aspect,
            quality = st.quality,
            flash = st.flash,
            captureRaw = st.mode == CaptureMode.PRO && st.settings.saveRawWithJpeg && caps?.supportsRaw == true && flags.rawCapture,
            stabilization = st.settings.stabilization,
            targetFps = fps,
            videoResolution = st.settings.videoResolution,
            useExtensions = flags.cameraXExtensions,
            hdr = st.hdr,
            livePhoto = st.mode == CaptureMode.PHOTO && st.settings.livePhoto,
            jpegQuality = st.settings.jpegQuality,
            videoRange = range,
            gyroAction = st.actionModeRequested() && st.canUseActionGyro(range, flags.gyroEis && stabilizer.isAvailable),
        )
    }

    private suspend fun bindSession() = sessionMutex.withLock {
        if (!started || _state.value.isRecording || _state.value.videoFinishing) return@withLock
        val st = _state.value
        val config = buildConfig(st) ?: return@withLock
        val backend = chooseBackend(st)
        val current = controller
        val sameBackend = current?.backend == backend
        if (sameBackend && lastBound.matchesStream(config) &&
            current != null && current.state.value is CameraSessionState.Ready
        ) return@withLock

        actionMonitor?.cancel()
        if (st.actionActive) _state.update { it.copy(actionActive = false) }
        if (lastBound?.gyroAction == true) {
            renderer.setStabilizer(null)
            stabilizer.stop()
        }
        if (!sameBackend) {
            current?.stop()
            controllerJobs.forEach { it.cancel() }
            controllerJobs.clear()
            val c = controllerFactory.create(backend)
            controller = c
            controllerJobs += viewModelScope.launch {
                c.state.collect { s ->
                    _state.update { it.copy(session = s) }
                    if (s is CameraSessionState.Error) showMessage(s.message)
                    if (s is CameraSessionState.Ready && s.actionRejected &&
                        lastBound.matchesStream(buildConfig(_state.value))) {
                        // Do not change framing in the middle of an existing take.
                        rejectActionMode()
                    }
                }
            }
            controllerJobs += viewModelScope.launch {
                c.exposureInfo.collect { info ->
                    _exposure.value = info
                    // Exact per-frame EIS timing: live exposure time + rolling-shutter readout skew.
                    if (info != null) stabilizer.updateFrameTiming(info.exposureTimeNs, info.rollingShutterSkewNs)
                }
            }
        }
        val c = controller!!
        c.setDisplayRotation(displayRotation)
        renderer.setQuality(config.quality)
        renderer.setMaxSceneLongEdge(
            if (config.mode.isVideo) config.videoResolution.longEdge else config.quality.previewMaxLongEdge,
        )
        c.setManualSettings(st.manual)
        c.start(config, renderer)
        lastBound = config
        // A quick reversal can select the other ID before this asynchronous open
        // finishes. Never send the new lens's native ratio to the old stream.
        if (_state.value.lens?.cameraId != config.lens.cameraId) return@withLock
        if (config.actionMode && c.state.value is CameraSessionState.Error && _state.value.actionModeRequested()) {
            rejectActionMode()
            return@withLock
        }
        if (config.videoRange != VideoRange.SDR && (!c.nativeHdrVideo || c.state.value is CameraSessionState.Error)) {
            if (config.videoRange == VideoRange.DOLBY_VISION) {
                _state.update { it.copy(dolby = false) }
                showMessage("本机相机不支持杜比视界录制")
                requestBind()
            } else {
                noHdrVideoConfig = hdrKey(st)
                showMessage("此镜头或当前规格不支持 HDR，改用普通录像")
                requestBind()
            }
            return@withLock
        }
        val pair = st.widePair
        if (c.state.value is CameraSessionState.Error && pair != null && config.lens.cameraId == pair.ultra.cameraId) {
            cancelZoom()
            val mainCaps = st.profile?.capabilitiesFor(pair.main)
            _state.update { it.copy(lens = pair.main, caps = mainCaps, modes = availableModes(flags, mainCaps),
                unavailableUltraId = pair.ultra.cameraId, zoom = 1f) }
            renderer.setExtraDigitalZoom(1f)
            showMessage("当前模式无法打开超广角，已切回主摄")
            requestBind()
            return@withLock
        }
        _state.update { it.copy(backend = backend, aeAfLocked = false, focusPoint = null) }
        if (c.state.value is CameraSessionState.Ready) {
            val minimum = c.boundMinZoom
            val before = _state.value
            val live = before.withBoundMinZoom(minimum)
            if (before !== live) {
                _state.value = live
                cancelZoom()
            }
            val split = live.splitZoom(live.zoom)
            c.setZoomRatio(split.hardwareZoom)
            renderer.setExtraDigitalZoom(split.extraDigitalZoom)
            c.setFlashMode(_state.value.flash)
        }
        updateStabilization()
        updateLivePhoto()
    }

    // ----------------------------------------------------------------- user intents

    fun onModeSelected(mode: CaptureMode) {
        val st = _state.value
        if (mode == st.mode || st.videoBusy) return
        cancelZoom()
        if (mode.isVideo && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            _events.tryEmit(CameraEvent.RequestMicPermission)
        }
        _state.update {
            it.copy(
                mode = mode,
                unavailableUltraId = null,
                actionRequested = false,
                actionActive = false,
                panel = if (mode == CaptureMode.PRO) CameraPanel.PRO else if (it.panel == CameraPanel.PRO) CameraPanel.NONE else it.panel,
                flash = if (mode.isVideo && it.flash != FlashMode.TORCH && it.flash != FlashMode.OFF) FlashMode.OFF else it.flash,
                timer = if (mode.isVideo) TimerMode.OFF else it.timer,
                manual = if (mode != CaptureMode.PRO) ManualSettings(evIndex = it.manual.evIndex) else it.manual,
            )
        }
        if (mode != CaptureMode.PRO) controller?.setManualSettings(_state.value.manual)
        viewModelScope.launch { settingsRepo.update { it.copy(lastCaptureMode = mode) } }
        _events.tryEmit(CameraEvent.LightHaptic())
        requestBind()
        updateLivePhoto()
    }

    fun onLensSelected(lens: CameraLens) {
        val st = _state.value
        if (st.videoBusy && lens.cameraId != st.lens?.cameraId) return
        val pair = st.widePair
        if (pair != null && (lens == pair.main || lens == pair.ultra)) {
            onZoomTo(if (lens == pair.ultra) pair.scale else 1f)
            _events.tryEmit(CameraEvent.LightHaptic())
            return
        }
        if (lens.cameraId == st.lens?.cameraId && lens.facing == st.lens?.facing) {
            onZoomTo(lens.zoomRatio)
            _events.tryEmit(CameraEvent.LightHaptic())
            return
        }
        cancelZoom()
        val caps = st.profile?.capabilities?.get(lens.cameraId)
        val switchedCamera = lens.cameraId != st.lens?.cameraId
        _state.update {
            it.copy(
                lens = lens,
                caps = caps,
                zoom = lens.zoomRatio,
                actionActive = false,
                modes = availableModes(flags, caps),
                aeAfLocked = if (switchedCamera) false else it.aeAfLocked,
                focusPoint = if (switchedCamera) null else it.focusPoint,
                showZoomSlider = if (switchedCamera) false else it.showZoomSlider,
            )
        }
        renderer.setExtraDigitalZoom(1f)
        if (_state.value.mode !in _state.value.modes) _state.update { it.copy(mode = CaptureMode.PHOTO) }
        requestBind()
        _events.tryEmit(CameraEvent.LightHaptic())
    }

    fun onFlip() {
        val st = _state.value
        val profile = st.profile ?: return
        if (st.videoBusy) return
        val target = if (st.lens?.facing == LensFacing.FRONT) profile.defaultLens else profile.frontLenses.firstOrNull()
        target?.let { onLensSelected(it) }
    }

    private fun cancelZoom() {
        zoomAnimator.reset()
        _state.update { it.copy(zoomSelection = null, zoomDial = null, zoomEdge = 0f) }
    }

    fun onZoomBy(factor: Float) {
        if (!started || !factor.isFinite() || factor <= 0) return
        val st = _state.value
        val boosted = if (st.settings.force100xZoom && st.zoom >= 6f) factor.pow(1.25f) else factor
        zoomAnimator.request(st, boosted.toDouble(), tracking = true, relative = true)
    }

    fun onZoomTo(ratio: Float) {
        if (started) zoomAnimator.request(_state.value, ratio.toDouble(), tracking = false)
    }

    fun onZoomDrag(ratio: Double, edge: Double) {
        if (started) zoomAnimator.request(_state.value, ratio, tracking = true, offset = edge)
    }

    fun onZoomLogFraction(fraction: Float) {
        val st = _state.value
        onZoomDrag(ZoomMath.logFractionToZoom(fraction, st.minZoom, st.maxZoom).toDouble(), 0.0)
    }

    fun onToggleZoomSlider(show: Boolean? = null) {
        _state.update { it.copy(showZoomSlider = show ?: !it.showZoomSlider) }
    }

    private fun applyDisplayZoom(requested: Float, selection: Float?, dial: Float?, edge: Float) {
        val st = _state.value
        if (st.caps == null) return
        val split = st.splitZoom(requested)
        val destination = st.widePair?.lensAt(split.displayZoom)
        if (destination != null && destination.cameraId != st.lens?.cameraId) {
            // This is the only case that needs a new device. Keep the dial and
            // motion running in display units, with at most one pending bind.
            val caps = st.profile?.capabilitiesFor(destination) ?: return
            _state.update {
                it.copy(lens = destination, caps = caps, modes = availableModes(flags, caps),
                    zoom = split.displayZoom, zoomSelection = selection, zoomDial = dial, zoomEdge = edge,
                    aeAfLocked = false, focusPoint = null, actionActive = false)
            }
            requestBind()
            return
        }
        val hardwareChanged = split.hardwareZoom != st.hardwareZoom
        val lens = if (hardwareChanged) st.profile?.lenses?.lastOrNull {
            it.facing == st.lens?.facing && it.cameraId == st.lens?.cameraId &&
                split.hardwareZoom >= it.zoomRatio - .01f
        } else null
        _state.update {
            it.copy(zoom = split.displayZoom, lens = lens ?: it.lens,
                zoomSelection = selection, zoomDial = dial, zoomEdge = edge)
        }
        if (destination != null && (!st.ready || lastBound?.lens?.cameraId != destination.cameraId)) return
        if (hardwareChanged) {
            controller?.setZoomRatio(split.hardwareZoom)
            if (st.eisActive) eisFocalRatios?.let { (fw, fh) ->
                val eisZoom = split.hardwareZoom.coerceAtMost(8f)
                stabilizer.focalOverWidth = fw * eisZoom
                stabilizer.focalOverHeight = fh * eisZoom
            }
        }
        if (split.extraDigitalZoom != st.extraDigitalZoom) renderer.setExtraDigitalZoom(split.extraDigitalZoom)
    }

    fun onTapToFocus(viewX: Float, viewY: Float) {
        val prevEv = _state.value.manual.evIndex
        val (bx, by) = renderer.viewToBuffer(viewX, viewY)
        controller?.focusAndMeter(bx, by, lock = false)
        _state.update {
            it.copy(
                focusPoint = viewX to viewY,
                focusTick = it.focusTick + 1,
                aeAfLocked = false,
                manual = it.manual.copy(evIndex = 0),
                look = if (it.mode == CaptureMode.PORTRAIT) it.look.copy(portrait = it.look.portrait.copy(focusX = viewX, focusY = viewY)) else it.look,
            )
        }
        if (prevEv != 0) controller?.setManualSettings(_state.value.manual)
    }

    /** Long-press on the viewfinder: meters onto the tapped spot and locks AE/AF there. */
    fun onLongPressLock(viewX: Float, viewY: Float) {
        val prevEv = _state.value.manual.evIndex
        val (bx, by) = renderer.viewToBuffer(viewX, viewY)
        controller?.focusAndMeter(bx, by, lock = true)
        _state.update {
            it.copy(
                focusPoint = viewX to viewY,
                focusTick = it.focusTick + 1,
                aeAfLocked = true,
                manual = it.manual.copy(evIndex = 0),
                look = if (it.mode == CaptureMode.PORTRAIT) it.look.copy(portrait = it.look.portrait.copy(focusX = viewX, focusY = viewY)) else it.look,
            )
        }
        if (prevEv != 0) controller?.setManualSettings(_state.value.manual)
        _events.tryEmit(CameraEvent.LightHaptic(strong = true))
    }

    /** Toggles AE/AF Lock on the current metering point (button on FocusRing or AE/AF LOCK banner). */
    fun onToggleAeAfLock() {
        val st = _state.value
        val nextLocked = !st.aeAfLocked
        controller?.setAeAfLock(nextLocked)
        _state.update {
            it.copy(
                aeAfLocked = nextLocked,
                focusPoint = if (nextLocked) (it.focusPoint ?: (0.5f to 0.5f)) else null,
                focusTick = it.focusTick + 1,
                manual = if (nextLocked) it.manual else it.manual.copy(evIndex = 0),
            )
        }
        if (!nextLocked) controller?.setManualSettings(_state.value.manual)
        _events.tryEmit(CameraEvent.LightHaptic(strong = nextLocked))
    }

    fun onExposureCompensation(index: Int) {
        _state.update { it.copy(manual = it.manual.copy(evIndex = index)) }
        controller?.setManualSettings(_state.value.manual)
    }

    fun onCycleFlash() {
        val st = _state.value
        if (st.caps?.hasFlash != true) return
        val next = if (st.mode.isVideo) {
            if (st.flash == FlashMode.TORCH) FlashMode.OFF else FlashMode.TORCH
        } else when (st.flash) {
            FlashMode.OFF -> FlashMode.AUTO
            FlashMode.AUTO -> FlashMode.ON
            FlashMode.ON -> FlashMode.TORCH
            FlashMode.TORCH -> FlashMode.OFF
        }
        _state.update { it.copy(flash = next) }
        controller?.setFlashMode(next)
        viewModelScope.launch { settingsRepo.update { it.copy(flashMode = next) } }
    }

    fun onCycleTimer() {
        val next = when (_state.value.timer) {
            TimerMode.OFF -> TimerMode.THREE
            TimerMode.THREE -> TimerMode.TEN
            TimerMode.TEN -> TimerMode.OFF
        }
        _state.update { it.copy(timer = next) }
        viewModelScope.launch { settingsRepo.update { it.copy(timerMode = next) } }
    }

    fun canSelectRaw(st: CameraUiState): Boolean =
        flags.camera2Backend && flags.proMode && flags.rawCapture && st.caps?.supportsRaw == true &&
            st.lens?.let { controllerFactory.isBackendAvailable(CameraBackend.CAMERA2, it.cameraId) } == true

    fun updateSpec(change: (AppSettings) -> AppSettings) {
        if (_state.value.videoBusy || _state.value.capturing) return
        viewModelScope.launch { settingsRepo.update(change) }
    }

    fun onCycleAspect() {
        val next = when (_state.value.aspect) {
            AspectRatioMode.RATIO_4_3 -> AspectRatioMode.RATIO_16_9
            AspectRatioMode.RATIO_16_9 -> AspectRatioMode.RATIO_1_1
            AspectRatioMode.RATIO_1_1 -> AspectRatioMode.FULL
            AspectRatioMode.FULL -> AspectRatioMode.RATIO_4_3
        }
        viewModelScope.launch { settingsRepo.update { it.copy(aspectRatio = next) } }
    }

    fun onToggleHdr() {
        if (_state.value.videoBusy || _state.value.capturing) return
        val next = !_state.value.hdr
        if (next) noHdrVideoConfig = null
        _state.update { it.copy(hdr = next, settings = it.settings.copy(hdrEnabled = next)) }
        viewModelScope.launch { settingsRepo.update { it.copy(hdrEnabled = next) } }
        requestBind()
    }

    fun onToggleDolby() {
        if (_state.value.videoBusy) return
        _state.update { it.copy(dolby = !it.dolby) }
        requestBind()
    }

    fun onToggleLivePhoto() {
        viewModelScope.launch { settingsRepo.update { it.copy(livePhoto = !it.livePhoto) } }
    }

    /** 主界面右上角网格按钮：快捷开关取景网格线。 */
    fun onToggleGrid() {
        viewModelScope.launch {
            val cur = settingsRepo.settings.first().showGrid
            settingsRepo.update { it.copy(showGrid = !cur) }
        }
    }

    /** 模式条右侧镜像按钮：切换前置照片镜像。 */
    fun onToggleMirrorFront() {
        viewModelScope.launch {
            val cur = settingsRepo.settings.first().mirrorFrontPhotos
            settingsRepo.update { it.copy(mirrorFrontPhotos = !cur) }
        }
    }

    /** 功能面板「编辑」保存按钮顺序。 */
    fun onUpdatePanelOrder(order: String) {
        viewModelScope.launch { settingsRepo.update { it.copy(panelOrder = order) } }
    }

    /** 功能面板通用设置更新。 */
    fun onUpdateSetting(transform: (com.littlekenzy.lumencam.domain.model.AppSettings) -> com.littlekenzy.lumencam.domain.model.AppSettings) {
        viewModelScope.launch { settingsRepo.update(transform) }
    }

    /** 暂未加入的功能（皮肤 / 电影模式）：提示而不是静默。 */
    fun onUnavailableFeature(name: String) {
        _state.update { it.copy(toast = "$name 暂未加入，敬请期待") }
    }

    /** 提示展示后清空，避免重复弹出。 */
    fun onClearToast() {
        _state.update { if (it.toast == null) it else it.copy(toast = null) }
    }

    fun onToggleSuperResZoom() {
        val next = if (_state.value.settings.superResZoomMode == SuperResZoomMode.OFF) {
            SuperResZoomMode.AUTO
        } else {
            SuperResZoomMode.OFF
        }
        _state.update { it.copy(settings = it.settings.copy(superResZoomMode = next)) }
        viewModelScope.launch { settingsRepo.update { it.copy(superResZoomMode = next) } }
        _events.tryEmit(CameraEvent.LightHaptic())
        showMessage(if (next == SuperResZoomMode.OFF) "超分变焦已关闭" else "已开启自动超分变焦")
    }

    fun onToggleVideoFps() {
        val next = if (_state.value.settings.videoFps >= 60) 30 else 60
        _state.update { it.copy(settings = it.settings.copy(videoFps = next)) }
        requestBind()
        viewModelScope.launch { settingsRepo.update { it.copy(videoFps = next) } }
        _events.tryEmit(CameraEvent.LightHaptic())
    }

    fun onTogglePanel(panel: CameraPanel) {
        _state.update {
            it.copy(
                panel = if (it.panel == panel) CameraPanel.NONE else panel,
                showQuickSwitchWheel = false,
                showZoomSlider = false,
            )
        }
    }

    fun onFilterSelected(filter: FilterPreset) {
        ActiveLut3DRegistry.clear()
        _state.update { it.copy(look = it.look.copy(filter = filter), activeCustomLutName = null) }
        viewModelScope.launch { settingsRepo.update { it.copy(lastFilterId = filter.id, activeLutStudioTemplateId = "", activeLutStudioName = "") } }
        _events.tryEmit(CameraEvent.LightHaptic())
    }

    fun onApplyStudioTemplate(template: LookTemplate) = viewModelScope.launch {
        val st = _state.value
        val tier = st.settings.tierOverride ?: st.profile?.detectedTier ?: DeviceTier.MID
        val res = applyLook.applyTemplate(template, tier)
        _state.update {
            it.copy(
                look = it.look.copy(
                    filter = FilterPreset.byId(template.builtInFilterId),
                    filterIntensity = template.lutIntensity,
                    adjustments = template.adjustments.copy(
                        vignette = maxOf(template.adjustments.vignette, template.vignette),
                        grain = maxOf(template.adjustments.grain, template.filmGrain),
                        sharpen = maxOf(template.adjustments.sharpen, template.sharpness),
                    ),
                    curve = template.toneCurve,
                ),
                hdr = if (template.applyScope == com.littlekenzy.lumencam.feature.lutstudio.domain.TemplateApplyScope.EVERYTHING) {
                    template.hdrMode != "OFF"
                } else it.hdr,
                showQuickSwitchWheel = false,
            )
        }
        renderer.requestRender()
        showMessage(res.summaryText)
        _events.tryEmit(CameraEvent.LightHaptic(strong = true))
    }

    fun onApplyImportedLut(item: StoredLutItem) = viewModelScope.launch {
        val st = _state.value
        val tier = st.settings.tierOverride ?: st.profile?.detectedTier ?: DeviceTier.MID
        val res = applyLook.applySingleLut(item, tier)
        _state.update {
            it.copy(
                look = it.look.copy(filter = FilterPreset.ORIGINAL, filterIntensity = st.settings.lutDefaultIntensity),
                activeCustomLutName = item.title,
                showQuickSwitchWheel = false,
            )
        }
        renderer.requestRender()
        showMessage(res.summaryText)
        _events.tryEmit(CameraEvent.LightHaptic())
    }

    fun onToggleBakeLutIntoVideo() = viewModelScope.launch {
        val next = !_state.value.settings.lutBakeIntoVideo
        settingsRepo.update { it.copy(lutBakeIntoVideo = next) }
        val cur = ActiveLut3DRegistry.current
        if (cur != null) {
            ActiveLut3DRegistry.set(
                com.littlekenzy.lumencam.domain.model.CustomLut3DPayload(
                    id = cur.id, title = cur.title, contentHash = cur.contentHash, size = cur.size,
                    rgbData = cur.rgbData, domainMin = cur.domainMin, domainMax = cur.domainMax,
                    intensity = cur.intensity, inputSpace = cur.inputSpace, outputSpace = cur.outputSpace,
                    hdrMode = cur.hdrMode, hdrActive = cur.hdrActive, preferTetrahedral = cur.preferTetrahedral,
                    preferFloat16 = cur.preferFloat16, dither8Bit = cur.dither8Bit, bakeIntoVideo = next,
                    halation = cur.halation, bloom = cur.bloom, chromaticAberration = cur.chromaticAberration,
                    edgeSoftness = cur.edgeSoftness, gateWeave = cur.gateWeave, skinToneProtect = cur.skinToneProtect,
                    hueSatWeights = cur.hueSatWeights, letterboxAspect = cur.letterboxAspect,
                    splitViewRatio = cur.splitViewRatio, falseColorOverlay = cur.falseColorOverlay,
                    revision = System.nanoTime(),
                ),
            )
        }
        showMessage(if (next) "视频 LUT：已烘焙" else "视频调色仅用于预览，录制时保留低对比度或 Log 原片")
    }

    fun onShowQuickSwitchWheel(show: Boolean) {
        _state.update { it.copy(showQuickSwitchWheel = show && it.mostUsedTemplates.isNotEmpty()) }
        if (show) _events.tryEmit(CameraEvent.LightHaptic(strong = true))
    }

    fun onFilterIntensity(v: Float) {
        _state.update { it.copy(look = it.look.copy(filterIntensity = v)) }
        val cur = ActiveLut3DRegistry.current
        if (cur != null) {
            ActiveLut3DRegistry.set(
                com.littlekenzy.lumencam.domain.model.CustomLut3DPayload(
                    id = cur.id, title = cur.title, contentHash = cur.contentHash, size = cur.size,
                    rgbData = cur.rgbData, domainMin = cur.domainMin, domainMax = cur.domainMax,
                    intensity = v, inputSpace = cur.inputSpace, outputSpace = cur.outputSpace,
                    hdrMode = cur.hdrMode, hdrActive = cur.hdrActive, preferTetrahedral = cur.preferTetrahedral,
                    preferFloat16 = cur.preferFloat16, dither8Bit = cur.dither8Bit, bakeIntoVideo = cur.bakeIntoVideo,
                    halation = cur.halation, bloom = cur.bloom, chromaticAberration = cur.chromaticAberration,
                    edgeSoftness = cur.edgeSoftness, gateWeave = cur.gateWeave, skinToneProtect = cur.skinToneProtect,
                    hueSatWeights = cur.hueSatWeights, letterboxAspect = cur.letterboxAspect,
                    splitViewRatio = cur.splitViewRatio, falseColorOverlay = cur.falseColorOverlay,
                    revision = System.nanoTime(),
                ),
            )
        }
        persistLookDebounced()
    }

    fun onAdjustments(a: LookAdjustments) {
        _state.update { it.copy(look = it.look.copy(adjustments = a)) }
        persistLookDebounced()
    }

    fun onCurve(c: ToneCurve) {
        _state.update { it.copy(look = it.look.copy(curve = c)) }
        persistLookDebounced()
    }

    fun onPortraitStrength(v: Float) {
        _state.update { it.copy(look = it.look.copy(portrait = it.look.portrait.copy(strength = v))) }
        persistLookDebounced()
    }

    fun onResetLook() {
        _state.update { it.copy(look = it.look.copy(adjustments = LookAdjustments(), curve = ToneCurve.IDENTITY, filterIntensity = 1f)) }
        persistLookDebounced(delayMs = 0L)
    }

    private fun persistLookDebounced(delayMs: Long = 220L) {
        lookPersistJob?.cancel()
        lookPersistJob = viewModelScope.launch {
            if (delayMs > 0L) delay(delayMs)
            val l = _state.value.look
            settingsRepo.update {
                it.copy(
                    lastFilterId = l.filter.id,
                    filterIntensity = l.filterIntensity,
                    portraitStrength = l.portrait.strength,
                    lookAdjustments = l.adjustments,
                    toneCurve = l.curve,
                )
            }
        }
    }

    fun onManualSettings(m: ManualSettings) {
        _state.update { it.copy(manual = m) }
        controller?.setManualSettings(m)
    }

    fun onToggleAssist(peaking: Boolean? = null, zebra: Boolean? = null, histogram: Boolean? = null) {
        _state.update {
            it.copy(
                peaking = peaking ?: it.peaking,
                zebra = zebra ?: it.zebra,
                histogram = histogram ?: it.histogram,
            )
        }
        val st = _state.value
        viewModelScope.launch {
            settingsRepo.update {
                it.copy(
                    focusPeaking = st.peaking,
                    zebraStripes = st.zebra,
                    histogramEnabled = st.histogram,
                )
            }
        }
    }

    fun onToggleRaw() {
        viewModelScope.launch { settingsRepo.update { it.copy(saveRawWithJpeg = !it.saveRawWithJpeg) } }
    }

    fun onPreviewLayout(rect: PreviewRect) = renderer.setPreviewRect(rect)
    fun onGlassRegions(regions: List<GlassRegion>) = renderer.setGlassRegions(regions)

    fun consumeMessage() = _state.update { it.copy(message = null) }
    fun dismissLensDirtBanner() = _state.update { it.copy(lensDirtBanner = null) }
    fun dismissQuickErase() = _state.update { it.copy(quickEraseUri = null) }
    fun onStopCleanShotEarly() = captureCleanShotBurst.requestStopEarly()

    // -------------------------------------------------------------------- shutter

    fun onShutter() {
        val st = _state.value
        // Stop wins over session availability, including a transient reconfiguration.
        if (st.canStopVideo) {
            onStopRecording()
            return
        }
        if (st.videoFinishing) return
        if (!st.ready || st.countdown != null) {
            if (st.countdown != null) cancelTimer()
            return
        }
        if (st.cleanShotProgress.active) {
            captureCleanShotBurst.requestStopEarly()
            return
        }
        when {
            st.mode.isVideo -> startRecording()
            st.mode == CaptureMode.CLEAN_SHOT -> startCleanShotCapture()
            st.timer != TimerMode.OFF -> startTimer(st.timer.seconds)
            else -> takePhoto()
        }
    }

    private fun startCleanShotCapture() {
        val st = _state.value
        val c = controller ?: return
        if (cleanShotJob?.isActive == true) return
        cleanShotJob = viewModelScope.launch {
            _state.update { it.copy(capturing = true) }
            _events.tryEmit(CameraEvent.ShutterFeedback)
            val outcome = captureCleanShotBurst(
                controller = c,
                tier = st.settings.tierOverride ?: st.profile?.detectedTier ?: com.littlekenzy.lumencam.domain.model.DeviceTier.MID,
                settings = st.settings,
                look = st.effectiveLook(),
                displayRotation = renderedFrameRotation,
                mirrorFront = st.lens?.facing == LensFacing.FRONT && st.settings.mirrorFrontPhotos,
                onProgress = { p -> _state.update { it.copy(cleanShotProgress = p) } },
            )
            _state.update { it.copy(capturing = false, cleanShotProgress = CleanShotCaptureProgress()) }
            when (outcome) {
                is CaptureBurstUseCase.Outcome.Success -> _events.tryEmit(CameraEvent.OpenCleanShotReview)
                is CaptureBurstUseCase.Outcome.Failed -> showMessage(outcome.message)
            }
        }
    }

    private fun startTimer(seconds: Int) {
        timerJob = viewModelScope.launch {
            for (s in seconds downTo 1) {
                _state.update { it.copy(countdown = s) }
                _events.tryEmit(CameraEvent.LightHaptic())
                delay(1000)
            }
            _state.update { it.copy(countdown = null) }
            takePhoto()
        }
    }

    private fun cancelTimer() {
        timerJob?.cancel()
        _state.update { it.copy(countdown = null) }
    }

    private fun takePhoto(fromBurst: Boolean = false) = viewModelScope.launch { capture(fromBurst) }

    private suspend fun capture(fromBurst: Boolean) {
        val st = _state.value
        val c = controller ?: return
        if (st.capturing && !fromBurst) return
        val liveActive = !fromBurst && live.isArmed.value
        val useSuperRes = !fromBurst &&
            SuperResBudget.shouldActivate(st.settings.superResZoomMode, st.mode, st.effectiveDigitalZoom, flags.superResZoom) &&
            !(st.mode == CaptureMode.PRO && c.backend == CameraBackend.CAMERA2 && st.settings.saveRawWithJpeg)
        _state.update { it.copy(capturing = true, liveCapturing = liveActive) }
        // Fire shutter sound/haptic/blink at the exact moment sensor exposure starts (after AF
        // settles) so the user never moves/lowers the phone mid-exposure from a premature click.
        val feedbackFired = AtomicBoolean(false)
        val emitShutterFeedback = {
            if (feedbackFired.compareAndSet(false, true)) {
                _events.tryEmit(CameraEvent.ShutterFeedback)
                renderer.triggerShutterFlash()
            }
        }
        try {
            val saved = if (useSuperRes) {
                val tier = st.settings.tierOverride ?: st.profile?.detectedTier ?: DeviceTier.MID
                val res = captureSuperResZoom(
                    controller = c,
                    request = PhotoRequest(
                        deviceOrientationDegrees = deviceOrientation,
                        renderedFrameRotation = renderedFrameRotation,
                        captureRaw = false,
                        jpegQuality = st.settings.jpegQuality,
                        burst = false,
                        onCaptureStarted = emitShutterFeedback,
                    ),
                    look = st.effectiveLook(),
                    settings = st.settings,
                    quality = st.quality,
                    tier = tier,
                    digitalZoom = st.effectiveDigitalZoom,
                    displayZoom = st.zoom,
                    extraDigitalZoom = st.extraDigitalZoom,
                    hasFlash = st.caps?.hasFlash == true,
                    flash = st.flash,
                    wasAeAfLocked = st.aeAfLocked,
                    liveRecorder = if (liveActive) live else null,
                    onProgress = { p -> _state.update { it.copy(superResProgress = p) } },
                )
                res.metrics?.takeIf { it.fusedFrames >= 2 }?.let { m ->
                    showMessage("超分变焦 ${formatZoom(st.zoom)} · ${m.fusedFrames} 帧（${m.outputWidth}×${m.outputHeight}）")
                }
                res.saved
            } else {
                capturePhoto(
                    controller = c,
                    request = PhotoRequest(
                        deviceOrientationDegrees = deviceOrientation,
                        renderedFrameRotation = renderedFrameRotation,
                        captureRaw = c.backend == CameraBackend.CAMERA2 && st.settings.saveRawWithJpeg,
                        jpegQuality = st.settings.jpegQuality,
                        burst = fromBurst,
                        onCaptureStarted = emitShutterFeedback,
                    ),
                    look = st.effectiveLook(),
                    settings = st.settings,
                    quality = st.quality,
                    mode = st.mode,
                    nightExtensionActive = st.activeExtension == "NIGHT",
                    liveRecorder = if (liveActive) live else null,
                    flash = st.flash,
                    extraDigitalZoom = st.extraDigitalZoom,
                )
            }
            emitShutterFeedback()
            if (!fromBurst) {
                showQuickErasePreview(saved.uri)
                val activeId = st.settings.activeLutStudioTemplateId
                if (activeId.isNotBlank()) {
                    viewModelScope.launch {
                        trackLutUsage(activeId, isTemplate = !activeId.startsWith("lut_"), isCapture = true)
                    }
                }
            }
        } catch (t: Throwable) {
            showMessage(t.message ?: "拍摄失败")
        } finally {
            _state.update { it.copy(capturing = false, liveCapturing = false, superResProgress = SuperResProgress()) }
        }
    }

    private fun showQuickErasePreview(uri: String) {
        _state.update { it.copy(quickEraseUri = uri) }
        quickEraseJob?.cancel()
        quickEraseJob = viewModelScope.launch {
            delay(5000)
            _state.update { if (it.quickEraseUri == uri) it.copy(quickEraseUri = null) else it }
        }
    }

    /** Press-and-hold shutter in Photo mode = burst (max 20 frames). */
    fun onBurstStart() {
        val st = _state.value
        if (st.mode.isVideo || !st.ready || st.mode == CaptureMode.NIGHT) return
        burstJob?.cancel()
        burstJob = viewModelScope.launch {
            var n = 0
            while (isActive && n < 20) {
                capture(fromBurst = true)
                n++
                _state.update { it.copy(burstCount = n) }
            }
        }
    }

    fun onBurstEnd() {
        burstJob?.cancel()
        burstJob = null
        val n = _state.value.burstCount
        _state.update { it.copy(burstCount = 0) }
        if (n > 0) showMessage("已保存 ${n} 张连拍照片")
    }

    // ------------------------------------------------------------------ recording

    private var recordingStartJob: Job? = null
    private var recordingStopJob: Job? = null

    private fun startRecording() {
        if (_state.value.videoBusy || !started) return
        _state.update { it.copy(recordingPending = true) }
        recordingStartJob = viewModelScope.launch {
            try {
                prepareRecording()
            } finally {
                _state.update { it.copy(recordingPending = false) }
            }
        }
    }

    private suspend fun prepareRecording() {
        // If user tapped 30/60 fps and immediately hit Record, wait for any in-flight camera
        // rebind to finish so the sensor AE FPS matches the requested recording FPS.
        if (_state.value.videoFinishing || _state.value.isRecording) return
        // Wait for any pending HDR / Dolby switch and its fallback, not only FPS changes.
        fun matchesVideoConfig(st: CameraUiState) =
            lastBound.matchesStream(buildConfig(st))
        for (attempt in 1..3) {
            val current = _state.value
            if (current.videoFinishing) return
            if (current.mode != CaptureMode.VIDEO || matchesVideoConfig(current)) break
            bindSession()
        }
        val st = _state.value
        if (!started || !st.mode.isVideo || st.isRecording || st.videoFinishing) return
        if (st.mode == CaptureMode.VIDEO && (!matchesVideoConfig(st) ||
                controller?.state?.value !is CameraSessionState.Ready)) {
            showMessage("正在切换录像规格，请稍后重试")
            return
        }
        if (st.actionModeRequested() && !st.actionActive) {
            showMessage("正在验证运动防抖，请稍后开始录像")
            return
        }
        val (w, h) = renderer.sceneSize
        if (w == 0 || h == 0) {
            showMessage("相机仍在启动")
            return
        }
        val caps = st.caps
        val readyFps = (st.session as? CameraSessionState.Ready)?.maxFps?.takeIf { it > 0 }
        val captureFps = when (st.mode) {
            CaptureMode.VIDEO -> minOf(st.requestedVideoRate(), readyFps ?: st.requestedVideoRate())
            CaptureMode.SLOW_MOTION -> readyFps ?: lastBound?.targetFps ?: 30
            else -> 30
        }
        val speed = when (st.mode) {
            CaptureMode.SLOW_MOTION -> (30f / captureFps).coerceAtMost(1f)
            CaptureMode.TIME_LAPSE -> 15f
            else -> 1f
        }
        val fpsOut = if (speed == 1f) captureFps else 30
        val bitrate = (w.toLong() * h * fpsOut * 0.14).toLong().coerceIn(3_000_000L, 80_000_000L).toInt()
        val file = File(context.cacheDir, "rec_${System.currentTimeMillis()}.mp4")
        live.disarm()
        _state.update { it.copy(liveArmed = false) }
        val native = controller?.takeIf { st.mode == CaptureMode.VIDEO && it.nativeHdrVideo }
        if (native != null) {
            val audio = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (runCatching { native.startNativeRecording(file, audio, deviceOrientation) }.getOrDefault(false)) {
                nativeRecorder = native
                recordingStartMs = System.currentTimeMillis()
                startNativeTicker()
                _events.tryEmit(CameraEvent.RecordStartFeedback)
                showMessage(if (st.dolby) "杜比视界录制中，滤镜不写入成片" else "HDR 录制中，滤镜不写入成片")
            } else showMessage("无法开始 HDR 录像")
            return
        }
        try {
            recorder.start(
                RecordingSpec(
                    output = file,
                    width = w,
                    height = h,
                    bitrate = bitrate,
                    captureFps = captureFps,
                    speed = speed,
                    recordAudio = st.mode == CaptureMode.VIDEO &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
                    orientationHint = renderedFrameRotation,
                    preferHevc = false,
                ),
            )
            recordingStartMs = System.currentTimeMillis()
            publishRecording(recorder.state.value)
            _events.tryEmit(CameraEvent.RecordStartFeedback)
            if (caps?.supportsHighSpeed == true && st.mode == CaptureMode.SLOW_MOTION && captureFps < 120) {
                showMessage("慢动作每秒 ${captureFps} 帧（高速拍摄需要 Camera2 支持）")
            }
        } catch (t: Throwable) {
            showMessage("无法开始录像：${t.message}")
        }
    }

    fun onStopRecording() = stopRecording(feedback = true)

    private fun stopRecording(feedback: Boolean) {
        if (!_state.value.canStopVideo) return
        // Latch the first stop even when MediaCodec is still starting. All other
        // stop controls, the volume key and ON_STOP share this one finalization.
        _state.update { it.copy(videoFinishing = true) }
        recordingStopJob = viewModelScope.launch {
            try {
                recordingStartJob?.join()
                if (_state.value.isRecording || nativeRecorder != null || recorder.state.value is RecordingState.Recording) {
                    if (feedback) _events.tryEmit(CameraEvent.RecordStopFeedback)
                    finishAndSaveRecording(recordingStartMs)
                }
            } finally {
                publishRecording(RecordingState.Idle)
                _state.update { it.copy(videoFinishing = false) }
                // An independent ultra-wide may have zoomed past 1× while recording.
                // Now it is safe to return to the main sensor at that framing.
                val end = _state.value
                if (started && end.widePair?.ultra?.cameraId == end.lens?.cameraId &&
                    end.widePair != null && end.zoom >= 1f) {
                    cancelZoom()
                    applyDisplayZoom(end.zoom, null, null, 0f)
                }
                if (started) requestBind()
                updateLivePhoto()
            }
        }
    }

    private fun hdrKey(st: CameraUiState) =
        Triple(st.lens?.cameraId, st.settings.videoResolution, st.requestedVideoRate())
    private var noHdrVideoConfig: Triple<String?, VideoResolution, Int>? = null
    private var nativeRecorder: CameraController? = null
    private var nativeTicker: Job? = null

    private fun publishRecording(rs: RecordingState) {
        RecordingGuard.isRecordingVideo = rs is RecordingState.Recording
        _state.update { it.copy(recording = rs) }
    }

    private fun startNativeTicker() {
        nativeTicker?.cancel()
        publishRecording(RecordingState.Recording(0L))
        nativeTicker = viewModelScope.launch {
            var elapsed = 0L
            while (true) {
                delay(500)
                if (nativeRecorder?.nativeRecordingFinished == true) {
                    onStopRecording()
                    break
                }
                val rs = _state.value.recording as? RecordingState.Recording ?: break
                if (!rs.paused) {
                    elapsed += 500
                    publishRecording(RecordingState.Recording(elapsed))
                }
            }
        }
    }

    private suspend fun finishAndSaveRecording(timestampMs: Long) {
        val native = nativeRecorder
        val file = if (native != null) {
            nativeRecorder = null
            nativeTicker?.cancel()
            publishRecording(RecordingState.Idle)
            runCatching { native.stopNativeRecording() }.getOrNull()
        } else runCatching { recorder.stop() }.getOrNull()
        if (file == null) {
            showMessage("录制内容为空")
            return
        }
        runCatching { saveVideo(file, timestampMs) }
            .onFailure { showMessage("无法保存视频：${it.message}") }
    }

    fun onPauseResumeRecording() {
        if (_state.value.videoFinishing) return
        val rs = _state.value.recording
        if (rs is com.littlekenzy.lumencam.domain.camera.RecordingState.Recording) {
            val native = nativeRecorder
            if (native != null) {
                native.pauseNativeRecording(!rs.paused)
                publishRecording(rs.copy(paused = !rs.paused))
            } else if (rs.paused) recorder.resume() else recorder.pause()
        }
    }

    // ------------------------------------------------------------- EIS / Live Photo

    fun onToggleActionMode() {
        val st = _state.value
        if (!started || st.mode != CaptureMode.VIDEO || st.videoBusy || !st.ready) return
        if (!st.actionRequested && !st.canUseActionGyro(lastBound?.videoRange, flags.gyroEis && stabilizer.isAvailable)) {
            if (st.caps?.supportsPreviewStabilization != true) {
                showMessage("此镜头或当前录像规格不支持运动模式")
                return
            }
            if (st.settings.stabilization == StabilizationMode.STANDARD &&
                (controller?.backend != CameraBackend.CAMERA2 || ((st.session as? CameraSessionState.Ready)?.maxFps ?: 0) < 60)
            ) {
                showMessage("当前规格已请求标准防抖，无法进一步增强")
                return
            }
        }
        _state.update { it.copy(actionRequested = !st.actionRequested, actionActive = false) }
        _events.tryEmit(CameraEvent.LightHaptic())
        requestBind()
    }

    private fun rejectActionMode() {
        if (!_state.value.actionModeRequested()) return
        _state.update { it.copy(actionRequested = false, actionActive = false, eisActive = false) }
        showMessage("未能确认运动防抖已生效，已退出运动模式")
        // Do not change framing during an ongoing take. stopRecording requests a fresh bind.
        if (!_state.value.isRecording && !_state.value.videoFinishing) requestBind()
    }

    private fun updateStabilization() {
        val st = _state.value
        val config = lastBound ?: return
        val lens = st.lens
        val ready = controller?.state?.value as? CameraSessionState.Ready
        val action = config.actionMode && st.actionModeRequested()
        val native = action && !config.gyroAction
        val bound = controller
        val cleanInput: (() -> Boolean)? = if (action && config.gyroAction) {
            { bound?.actionStabilization == true }
        } else null
        val wantEis = started && ready != null && !ready.actionRejected &&
            useGyroForVideo(st.mode, config.videoRange, st.settings.stabilization, action, native) &&
            flags.gyroEis && stabilizer.isAvailable && lens != null && lens.facing != LensFacing.FRONT &&
            runCatching { stabilizer.start(cleanInput) }.getOrDefault(false)
        if (wantEis) {
            eisFocalRatios = detector.focalRatios(lens.cameraId)
            eisFocalRatios?.let { (fw, fh) ->
                val eisZoom = st.hardwareZoom.coerceAtMost(8f)
                stabilizer.focalOverWidth = fw * eisZoom
                stabilizer.focalOverHeight = fh * eisZoom
            }
            detector.sensorAspect(lens.cameraId)?.let { asp ->
                stabilizer.sensorPhysicalAspect = asp
            }
            renderer.setStabilizer(stabilizer)
        } else {
            renderer.setStabilizer(null)
            stabilizer.stop()
        }
        _state.update { it.copy(eisActive = wantEis && !action, actionActive = false) }
        if (!action) return
        if (bound == null || ready == null || ready.actionRejected || (!native && !wantEis)) {
            rejectActionMode()
            return
        }
        // The GL path must deliver real sensor-aligned frames, not just register a listener.
        // Only poll while Action is requested; never drive Compose at camera frame rate.
        actionMonitor = viewModelScope.launch {
            var misses = 0
            var announced = false
            while (isActive && started && lastBound === config && _state.value.actionModeRequested()) {
                val session = bound.state.value as? CameraSessionState.Ready
                val active = session != null && !session.actionRejected &&
                    bound.actionStabilization && (native || stabilizer.hasActionFrame)
                if (_state.value.actionActive != active) {
                    _state.update { it.copy(actionActive = active, eisActive = active && !native) }
                }
                if (active) {
                    misses = 0
                    if (!announced) showMessage(if (native) "已确认系统预览防抖" else "已开启运动模式，使用陀螺仪逐行防抖")
                    announced = true
                } else if (++misses >= 20 || session?.actionRejected == true) {
                    rejectActionMode()
                    break
                }
                delay(100)
            }
        }
    }

    private fun updateLivePhoto() {
        val st = _state.value
        val want = started && st.mode == CaptureMode.PHOTO && st.settings.livePhoto && !st.isRecording
        if (!want) {
            if (live.isArmed.value) live.disarm()
            _state.update { it.copy(liveArmed = false) }
            return
        }
        val targetFps = if (st.quality.allow60FpsVideo) 60 else 30
        if (live.isArmed.value) {
            // Re-arm cleanly if quality tier switched between 30 fps and 60 fps CFR.
            val currentFps = (live as? com.littlekenzy.lumencam.rendering.encoder.LivePhotoRingRecorder)?.currentFps ?: targetFps
            if (currentFps == targetFps) return
        }
        viewModelScope.launch {
            // Wait for the renderer to know the scene size (first camera frame).
            repeat(30) {
                val (w, h) = renderer.sceneSize
                if (w > 0 && h > 0) {
                    live.arm(w, h, targetFps)
                    _state.update { it.copy(liveArmed = live.isArmed.value) }
                    if (!live.isArmed.value) {
                        // 编码器初始化失败（部分低端机 HEVC/H264 组合问题）：明确提示，不再静默
                        showMessage("实况初始化失败，已按普通照片拍摄")
                    }
                    return@launch
                }
                delay(100)
            }
            showMessage("实况初始化超时，已按普通照片拍摄")
        }
    }

    // ------------------------------------------------------------------- helpers

    /** LUT 快捷条 */
    val quickLuts = lutStudioRepo.luts

    fun onImportLutUri(uri: android.net.Uri) = viewModelScope.launch {
        val summary = runCatching { importLut(parseLut.parseUri(uri)) }.getOrNull()
        showMessage(
            when {
                summary == null -> "LUT 导入失败"
                summary.importedCount > 0 -> "已导入 ${summary.importedCount} 个 LUT"
                summary.duplicateCount > 0 -> "这个 LUT 已经导入过"
                else -> "没有识别到可用的 LUT 文件"
            },
        )
    }

    private fun showMessage(msg: String) {
        _state.update { it.copy(message = msg) }
        messageJob?.cancel()
        messageJob = viewModelScope.launch {
            delay(2800)
            _state.update { if (it.message == msg) it.copy(message = null) else it }
        }
    }

    /** Zoom ratio formatted for the zoom pill ("0.5×", "2.3×", "10×", "100×"). */
    fun formatZoom(z: Float): String {
        if (z >= 9.95f) return "${z.roundToInt()}×"
        val r = (z * 10).roundToInt() / 10f
        return if (r == r.toInt().toFloat()) "${r.toInt()}×" else "$r×"
    }

    override fun onCleared() {
        zoomAnimator.reset()
        keyBus.isListening = false
        live.disarm()
        stabilizer.stop()
        val c = controller
        val r = recorder
        // Run teardown outside viewModelScope (already cancelled).
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
            runCatching { r.stop() }
            runCatching { c?.stop() }
            renderer.release()
        }
        super.onCleared()
    }
}
