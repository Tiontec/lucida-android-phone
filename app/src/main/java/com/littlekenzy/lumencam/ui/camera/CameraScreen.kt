package com.littlekenzy.lumencam.ui.camera

import com.littlekenzy.lumencam.designsystem.glass.*
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.OrientationEventListener
import android.view.Surface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Grid3x3
import androidx.compose.material.icons.rounded.MotionPhotosOff
import androidx.compose.material.icons.rounded.MotionPhotosOn
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.littlekenzy.lumencam.designsystem.components.Badge
import com.littlekenzy.lumencam.designsystem.components.GlassChip
import com.littlekenzy.lumencam.designsystem.components.GlassIconButton
import com.littlekenzy.lumencam.designsystem.components.GlassPanel
import com.littlekenzy.lumencam.designsystem.components.ShutterButton
import com.littlekenzy.lumencam.designsystem.components.ShutterVisual
import com.littlekenzy.lumencam.designsystem.glass.GlassRegistry
import com.littlekenzy.lumencam.designsystem.glass.GlassSlider
import com.littlekenzy.lumencam.designsystem.glass.LiquidPicker
import com.littlekenzy.lumencam.designsystem.glass.LocalGlassRegistry
import com.littlekenzy.lumencam.designsystem.glass.liquidGlass
import com.littlekenzy.lumencam.designsystem.glass.liquidJellySpring
import com.littlekenzy.lumencam.designsystem.glass.liquidTouchStretch
import com.littlekenzy.lumencam.designsystem.glass.rememberReduceMotion
import com.littlekenzy.lumencam.designsystem.theme.CameraGlassTheme
import com.littlekenzy.lumencam.designsystem.theme.LumenColors
import com.littlekenzy.lumencam.domain.camera.CameraSessionState
import com.littlekenzy.lumencam.domain.camera.RecordingState
import com.littlekenzy.lumencam.domain.model.AspectRatioMode
import com.littlekenzy.lumencam.domain.model.CaptureMode
import com.littlekenzy.lumencam.domain.model.FlashMode
import com.littlekenzy.lumencam.domain.model.TimerMode
import com.littlekenzy.lumencam.domain.model.ZoomMath
import com.littlekenzy.lumencam.feature.cleanshot.ui.CleanShotCaptureOverlay
import com.littlekenzy.lumencam.rendering.GlassRegion
import com.littlekenzy.lumencam.rendering.GlassTint
import com.littlekenzy.lumencam.rendering.PreviewRect
import com.littlekenzy.lumencam.ui.permissions.CameraPermissionGate
import com.littlekenzy.lumencam.ui.permissions.Permissions
import com.littlekenzy.lumencam.util.ShutterSoundEngine
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun CameraRoute(
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenMagicEraser: (String) -> Unit = {},
    onOpenCleanShotReview: () -> Unit = {},
    onOpenLutStudio: () -> Unit = {},
    onOpenLiveToVideo: () -> Unit = {},
    viewModel: CameraViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    CameraPermissionGate {
        CameraGlassTheme(glassOpacity = settings.glassOpacity) {
            CameraScreen(viewModel, onOpenGallery, onOpenSettings, onOpenMagicEraser, onOpenCleanShotReview, onOpenLutStudio, onOpenLiveToVideo)
        }
    }
}

@Composable
private fun CameraScreen(
    vm: CameraViewModel,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenMagicEraser: (String) -> Unit,
    onOpenCleanShotReview: () -> Unit,
    onOpenLutStudio: () -> Unit,
    onOpenLiveToVideo: () -> Unit = {},
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val rendererError by vm.rendererError.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // 功能面板里暂未加入的功能 → 轻提示
    androidx.compose.runtime.LaunchedEffect(state.toast) {
        state.toast?.let {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show()
            vm.onClearToast()
        }
    }

    // ---- lifecycle: camera open only while the screen is STARTED -------------------------
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> vm.onStart()
                Lifecycle.Event.ON_STOP -> vm.onStop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) vm.onStart()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(obs)
            vm.onStop()
        }
    }
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(configuration) {
        vm.onDisplayRotation(view.display?.rotation ?: Surface.ROTATION_0)
    }
    DisposableEffect(Unit) {
        val listener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                vm.onDeviceOrientation(((orientation + 45) / 90 * 90) % 360)
            }
        }
        if (listener.canDetectOrientation()) listener.enable()
        onDispose { listener.disable() }
    }

    // ---- feedback: customizable shutter sound + haptics ---------------------------------
    val sound = remember { ShutterSoundEngine(context) }
    DisposableEffect(Unit) { onDispose { sound.release() } }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val settingsState by rememberUpdatedState(state.settings)
    LaunchedEffect(Unit) {
        vm.events.collect { e ->
            val s = settingsState
            when (e) {
                CameraEvent.ShutterFeedback -> {
                    if (s.shutterSound) sound.playShutter(s.shutterSoundStyle, s.shutterVolume)
                    if (s.haptics) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                }
                CameraEvent.RecordStartFeedback -> if (s.shutterSound) sound.playRecordStart(s.shutterSoundStyle, s.shutterVolume)
                CameraEvent.RecordStopFeedback -> if (s.shutterSound) sound.playRecordStop(s.shutterSoundStyle, s.shutterVolume)
                CameraEvent.RequestMicPermission -> if (!Permissions.granted(context, Permissions.MIC)) micLauncher.launch(Permissions.MIC)
                CameraEvent.OpenCleanShotReview -> onOpenCleanShotReview()
                is CameraEvent.LightHaptic -> if (s.haptics) view.performHapticFeedback(
                    if (e.strong) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.CLOCK_TICK,
                )
            }
        }
    }

    // ---- liquid glass registry -> GL composite ------------------------------------------
    val registry = remember { GlassRegistry() }
    val surfaceOrigin = remember { mutableStateOf(Offset.Zero) }
    val scheme = androidx.compose.runtime.rememberUpdatedState(LocalScheme.current)
    LaunchedEffect(registry, vm) {
        vm.renderer.setGlassTint(GlassTint.DARK)
        snapshotFlow {
            val origin = surfaceOrigin.value
            registry.regions.values.map { lens ->
                val b = lens.bounds
                val v = lens.visible
                GlassRegion(
                    left = b.left - origin.x, top = b.top - origin.y,
                    width = b.width, height = b.height, cornerRadius = lens.cornerRadiusPx,
                    layer = lens.layer, tune = scheme.value.forZone(lens.zone),
                    clipLeft = v.left - origin.x, clipTop = v.top - origin.y,
                    clipRight = v.right - origin.x, clipBottom = v.bottom - origin.y,
                )
            }
        }.collect { vm.onGlassRegions(it) }
    }
    DisposableEffect(vm) { onDispose { vm.onGlassRegions(emptyList()) } }

    val iconRotation by animateFloatAsState(
        ((state.iconRotation + 540f) % 360f) - 180f,
        spring(0.7f, Spring.StiffnessLow), label = "iconRotation",
    )

    CompositionLocalProvider(LocalGlassRegistry provides registry) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            val insets = WindowInsets.safeDrawing.asPaddingValues()
            val layoutDir = LocalLayoutDirection.current
            val topInset = insets.calculateTopPadding()
            val bottomInset = insets.calculateBottomPadding()
            val landscape = maxWidth > maxHeight
            val preview = computePreviewRect(maxWidth, maxHeight, topInset, state.aspect, landscape)

            LaunchedEffect(preview, density) {
                with(density) {
                    vm.onPreviewLayout(PreviewRect(preview.x.toPx(), preview.y.toPx(), preview.w.toPx(), preview.h.toPx()))
                }
            }

            CameraSurface(vm.renderer, Modifier.fillMaxSize().onGloballyPositioned {
                surfaceOrigin.value = it.positionInRoot()
            })

            // Gesture + overlay layer aligned with the viewfinder.
            Box(
                Modifier
                    .offset(preview.x, preview.y)
                    .size(preview.w, preview.h)
                    .viewfinderGestures(
                        onTap = { x, y -> vm.onTapToFocus(x, y) },
                        onLongPress = { x, y -> vm.onLongPressLock(x, y) },
                        onZoom = vm::onZoomBy,
                        onSwipe = { dir ->
                            val idx = state.modes.indexOf(state.mode)
                            state.modes.getOrNull(idx + dir)?.let(vm::onModeSelected)
                        },
                    )
                    .semantics { contentDescription = "取景框。点按对焦，长按锁定曝光，双指变焦，横滑切换模式。" },
            ) {
                if (state.settings.showGrid) GridOverlay(Modifier.fillMaxSize())
                if (state.settings.showLevel) LevelIndicator(Modifier.fillMaxSize())
                FocusRing(
                    point = state.focusPoint,
                    tick = state.focusTick,
                    caps = state.caps,
                    evIndex = state.manual.evIndex,
                    onEv = vm::onExposureCompensation,
                    locked = state.aeAfLocked,
                    onToggleLock = vm::onToggleAeAfLock,
                )
                ZoomAimOverlay(
                    displayZoom = state.zoom,
                    hardwareZoom = state.hardwareZoom,
                    extraDigitalZoom = state.extraDigitalZoom,
                    modifier = Modifier.fillMaxSize(),
                )
                CountdownOverlay(state.countdown, Modifier.fillMaxSize())
                ModeHint(state, Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
                if (state.burstCount > 0) {
                    Text(
                        "${state.burstCount}",
                        style = MaterialTheme.typography.displaySmall,
                        color = Color.White,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                CleanShotCaptureOverlay(
                    progress = state.cleanShotProgress,
                    onStopEarly = vm::onStopCleanShotEarly,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            if (state.settings.showPerformanceHud) {
                val stats by vm.renderStats.collectAsStateWithLifecycle()
                val uiFps = rememberUiFps(true)
                PerformanceHud(
                    stats, uiFps, state.eisActive, state.backend.name,
                    Modifier.padding(start = 12.dp, top = topInset + 104.dp),
                )
            }

            val options = remember(state.isRecording, state.mode) { mutableStateOf(false) }
            // 澄影风格顶部栏：左上参数胶囊、右上三圆钮
            TopBar(
                state = state,
                iconRotation = iconRotation,
                onFlash = vm::onCycleFlash,
                onHdr = vm::onToggleHdr,
                onDolby = vm::onToggleDolby,
                onLive = vm::onToggleLivePhoto,
                onOptions = { options.value = !options.value },
                onToggleBakeLut = vm::onToggleBakeLutIntoVideo,
                onTimer = vm::onCycleTimer,
                onSettings = onOpenSettings,
                onToggleGridQuick = vm::onToggleGrid,
                onStopRecording = vm::onStopRecording,
                onTogglePauseRecording = vm::onPauseResumeRecording,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = topInset + 8.dp, start = 12.dp, end = 12.dp),
            )

            AeAfLockBanner(
                locked = state.aeAfLocked,
                onUnlock = vm::onToggleAeAfLock,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = topInset + 72.dp),
            )

            SuperResCaptureBanner(
                progress = state.superResProgress,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = topInset + if (state.aeAfLocked) 110.dp else 72.dp),
            )

            LiveCaptureBanner(
                active = state.liveCapturing,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(
                        top = topInset + when {
                            state.aeAfLocked && state.superResProgress.active -> 162.dp
                            state.aeAfLocked || state.superResProgress.active -> 120.dp
                            else -> 72.dp
                        },
                    ),
            )

            MessageBanner(
                state.message,
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(
                        top = topInset + when {
                            state.aeAfLocked && state.superResProgress.active -> 166.dp
                            state.aeAfLocked || state.liveCapturing || state.superResProgress.active -> 124.dp
                            else -> 70.dp
                        },
                    ),
            )

            state.lensDirtBanner?.let { dirtMsg ->
                GlassChip(
                    text = dirtMsg,
                    selected = false,
                    onClick = vm::dismissLensDirtBanner,
                    overGpuGlass = true,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = topInset + 116.dp, start = 16.dp, end = 16.dp),
                )
            }

            state.quickEraseUri?.let { recentUri ->
                if (!state.isRecording && !state.cleanShotProgress.active) {
                    GlassChip(
                        text = "✨ 擦除",
                        selected = true,
                        onClick = {
                            vm.dismissQuickErase()
                            onOpenMagicEraser(recentUri)
                        },
                        overGpuGlass = true,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 24.dp, bottom = bottomInset + 104.dp),
                    )
                }
            }

            // 底部控制栏：左相册缩略图、中快门、右功能面板入口+切换镜头
            val bottomModifier = Modifier
                .align(if (landscape) Alignment.CenterEnd else Alignment.BottomCenter)
                .padding(
                    bottom = bottomInset + 12.dp,
                    end = if (landscape) insets.calculateEndPadding(layoutDir) + 12.dp else 0.dp,
                )
            // Keep the lower chrome out of both Compose and GL until the
            // exiting card (including its own shutter and picker) has gone.
            val cardVisibility = remember { MutableTransitionState(false) }
            cardVisibility.targetState = state.panel != CameraPanel.NONE
            if (state.panel == CameraPanel.NONE && cardVisibility.isIdle && !cardVisibility.currentState) {
                BottomControls(
                    vm = vm,
                    state = state,
                    iconRotation = iconRotation,
                    landscape = landscape,
                    onOpenGallery = onOpenGallery,
                    onOpenLutStudio = onOpenLutStudio,
                    modifier = bottomModifier,
                )
            }

            // 融合 3.11.1：卡片层（调色盘/滤镜/曲线/专业/功能面板）从底部非线性弹出，点外收回；
            // 展开时接管重置/翻转/快门/模式选择（在 BottomControls 之上，组合树中后者居上）
            CameraCardLayer(
                visibility = cardVisibility,
                vm = vm,
                state = state,
                iconRotation = iconRotation,
                maxBodyHeight = minOf(maxHeight * .50f, (maxHeight - topInset - bottomInset - 158.dp).coerceAtLeast(72.dp)),
                bottomInset = bottomInset,
                onOpenLutStudio = onOpenLutStudio,
                onOpenLiveToVideo = onOpenLiveToVideo,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxSize().padding(top = topInset),
            )

            if (options.value && !state.isRecording && !LocalBook.current.editing) {
                CaptureOptions(state, vm, topInset, bottomInset) { options.value = false }
            }
            if (LocalBook.current.editing) GlassStudio(LocalBook.current)
            val session = state.session
            if (rendererError != null || (session is CameraSessionState.Error && !session.recoverable) ||
                (state.profile != null && state.profile?.lenses.isNullOrEmpty())
            ) {
                FatalState(
                    message = rendererError ?: (session as? CameraSessionState.Error)?.message ?: "没有可用的相机",
                    onRetry = { vm.onStop(); vm.onStart() },
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
    }
}

private data class PreviewBox(val x: Dp, val y: Dp, val w: Dp, val h: Dp)

/** Places the viewfinder: below the top bar for 4:3 / 1:1, centred for 16:9, full-bleed for FULL. */
private fun computePreviewRect(maxW: Dp, maxH: Dp, topInset: Dp, aspect: AspectRatioMode, landscape: Boolean): PreviewBox {
    if (aspect == AspectRatioMode.FULL) return PreviewBox(0.dp, 0.dp, maxW, maxH)
    val wOverH = if (landscape) 1f / aspect.widthOverHeight else aspect.widthOverHeight
    var w = maxW
    var h = w / wOverH
    if (h > maxH) {
        h = maxH
        w = h * wOverH
    }
    if (landscape) return PreviewBox((maxW - w) / 2, (maxH - h) / 2, w, h)
    val belowBar = topInset + 60.dp
    val y = when {
        aspect == AspectRatioMode.RATIO_16_9 -> ((maxH - h) / 2).coerceAtLeast(0.dp)
        belowBar + h <= maxH -> belowBar
        else -> ((maxH - h) / 2).coerceAtLeast(0.dp)
    }
    return PreviewBox((maxW - w) / 2, y, w, h)
}

/**
 * One gesture detector for the viewfinder:
 *  - tap = focus & meter (shows EV slider + Lock button),
 *  - press-and-hold (450 ms) = immediate AE/AF Lock on that spot,
 *  - two fingers = pinch zoom,
 *  - horizontal fling = change mode.
 * Respects child consumption so tapping the Lock button or dragging the EV slider never re-triggers focus.
 */
private fun Modifier.viewfinderGestures(
    onTap: (Float, Float) -> Unit,
    onLongPress: (Float, Float) -> Unit,
    onZoom: (Float) -> Unit,
    onSwipe: (Int) -> Unit,
): Modifier = pointerInput(Unit) {
    val swipeThreshold = 72.dp.toPx()
    val tapSlop = 12.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = true)
        val downPos = down.position
        val downTime = SystemClock.uptimeMillis()
        var dx = 0f
        var dy = 0f
        var multi = false
        var consumedByChild = false
        var longPressFired = false
        while (true) {
            val remaining = if (!longPressFired && !multi && !consumedByChild && abs(dx) < tapSlop && abs(dy) < tapSlop) {
                (450L - (SystemClock.uptimeMillis() - downTime)).coerceAtLeast(1L)
            } else {
                null
            }
            val event = if (remaining != null) {
                withTimeoutOrNull(remaining) { awaitPointerEvent() }
            } else {
                awaitPointerEvent()
            }
            if (event == null) {
                longPressFired = true
                onLongPress(downPos.x / size.width, downPos.y / size.height)
                continue
            }
            if (event.changes.any { it.isConsumed }) {
                consumedByChild = true
            }
            if (event.changes.size >= 2) {
                multi = true
                val z = event.calculateZoom()
                if (z != 1f) onZoom(z)
                event.changes.forEach { it.consume() }
            } else if (!multi) {
                val c = event.changes.first()
                val d: Offset = c.positionChange()
                dx += d.x
                dy += d.y
            }
            if (event.changes.none { it.pressed }) break
        }
        if (!multi && !consumedByChild && !longPressFired) {
            if (abs(dx) > swipeThreshold && abs(dx) > abs(dy) * 1.5f) {
                onSwipe(if (dx < 0) 1 else -1)
            } else {
                onTap(downPos.x / size.width, downPos.y / size.height)
            }
        }
    }
}

@Composable
private fun ModeHint(state: CameraUiState, modifier: Modifier = Modifier) {
    val zoomRound = (state.zoom * 10f).roundToInt() / 10f
    val zoomLabel = if (zoomRound == zoomRound.toInt().toFloat()) "${zoomRound.toInt()}×" else "$zoomRound×"
    val text = when (state.mode) {
        CaptureMode.PHOTO -> when {
            state.extraDigitalZoom > 1.05f && !state.superResProgress.active ->
                if (state.superResZoomArmed) "超远变焦 $zoomLabel · 超分变焦" else "超远变焦 $zoomLabel"
            state.superResZoomArmed && !state.superResProgress.active ->
                "超分变焦 · $zoomLabel"
            else -> null
        }
        CaptureMode.NIGHT -> if (state.activeExtension == "NIGHT") "夜景 · 设备处理" else "夜景 · 请保持稳定"
        CaptureMode.CLEAN_SHOT -> "请保持稳定，移动的人物会被移除。"
        CaptureMode.PORTRAIT -> when {
            state.activeExtension == "BOKEH" -> "人像 · 设备虚化"
            state.quality.portraitBlur -> "人像 · 点按主体"
            else -> "当前画质档位已关闭人像虚化"
        }
        CaptureMode.SLOW_MOTION -> "慢动作"
        CaptureMode.TIME_LAPSE -> "延时摄影 15×"
        else -> null
    } ?: return
    Badge(
        text,
        modifier.liquidGlass(RoundedCornerShape(6.dp), overGpuGlass = true, pressLight = false),
        color = Color.Black.copy(alpha = 0.25f),
    )
}

@Composable
private fun TopBar(
    state: CameraUiState,
    iconRotation: Float,
    onFlash: () -> Unit,
    onHdr: () -> Unit,
    onDolby: () -> Unit,
    onLive: () -> Unit,
    onOptions: () -> Unit,
    onToggleBakeLut: () -> Unit,
    onTimer: () -> Unit,
    onSettings: () -> Unit,
    onToggleGridQuick: () -> Unit = {},
    onStopRecording: () -> Unit,
    onTogglePauseRecording: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rec = state.recording
    if (rec is RecordingState.Recording) {
        RecordingPill(
            elapsedMs = rec.elapsedMs,
            paused = rec.paused,
            onStop = onStopRecording,
            onTogglePause = onTogglePauseRecording,
            modifier = modifier.padding(top = 4.dp),
        )
        return
    }
    // 图1：左上参数胶囊 + 右上三颗圆形玻璃按钮（实况 / 网格 / 设置）
    Row(
        modifier
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassArea(Zone.TL) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SpecPill(specPillText(state), modifier = Modifier.weight(1f, fill = false), onClick = onOptions)
                if (state.mode == CaptureMode.VIDEO && !state.isRecording) {
                    SpecPill(if (state.dolby) "杜比视界 开" else "杜比视界", onClick = onDolby)
                }
            }
        }
        GlassArea(Zone.TR) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state.mode == CaptureMode.PHOTO) {
                // 实况钮常驻照片模式（参考图三颗钮都在）；自绘点阵环图标
                RoundGlassButton(
                    if (state.settings.livePhoto) Icons.Rounded.MotionPhotosOn else Icons.Rounded.MotionPhotosOff,
                    if (state.settings.livePhoto) "实况照片已开启" else "实况照片已关闭",
                    active = state.liveArmed || state.settings.livePhoto,
                    glassKey = "tb-live",
                    onClick = onLive,
                )
            } else if (state.caps?.hasFlash == true) {
                RoundGlassButton(
                    when (state.flash) {
                        FlashMode.OFF -> Icons.Rounded.FlashOff
                        FlashMode.AUTO -> Icons.Rounded.FlashAuto
                        FlashMode.ON, FlashMode.TORCH -> Icons.Rounded.FlashOn
                    },
                    when (state.flash) {
                        FlashMode.OFF -> "闪光灯关"
                        FlashMode.AUTO -> "闪光灯自动"
                        FlashMode.ON -> "闪光灯开"
                        FlashMode.TORCH -> "手电筒开"
                    },
                    active = state.flash != FlashMode.OFF,
                    glassKey = "tb-flash",
                    onClick = onFlash,
                )
            }
            RoundGlassButton(
                Icons.Rounded.Grid3x3,
                if (state.settings.showGrid) "网格线已开启" else "网格线已关闭",
                active = state.settings.showGrid,
                glassKey = "tb-grid",
                onClick = onToggleGridQuick,
            )
            RoundGlassButton(Icons.Rounded.Settings, "设置", glassKey = "tb-set", onClick = onSettings)
        }}

    }
}

/** 参数胶囊文案：画质 · 帧率 · 格式 · 画幅（图1 左上）。 */
private fun specPillText(state: CameraUiState): String {
    val parts = mutableListOf<String>()
    if (state.mode.isVideo) {
        parts.add(state.settings.videoResolution.label)
        parts.add("${state.requestedVideoRate()}")
    } else {
        if (state.mode == CaptureMode.PRO && state.settings.saveRawWithJpeg && state.caps?.supportsRaw == true) parts.add("RAW+JPEG") else parts.add("JPEG")
    }
    parts.add(state.aspect.label)
    if (state.settings.livePhoto && !state.mode.isVideo) parts.add("实况")
    if (state.timer != TimerMode.OFF) parts.add("${state.timer.seconds}s")
    if (state.hdr && state.mode == CaptureMode.PHOTO) parts.add("HDR")
    return parts.joinToString(" · ")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BottomControls(
    vm: CameraViewModel,
    state: CameraUiState,
    iconRotation: Float,
    landscape: Boolean,
    onOpenGallery: () -> Unit,
    onOpenLutStudio: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 360
    Column(
        modifier.widthIn(max = if (landscape) 420.dp else 640.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 融合 3.11.1：卡片层（调色盘 / 滤镜 / 曲线 / 专业 / 功能面板）从底部以非线性曲线弹出，
        // 点卡片外收回；卡片展开时主底栏收起，由 CameraCardLayer 接管重置/翻转/快门/模式选择。
        // （原 AnimatedVisibility 面板分支已整体迁入 CameraCard.kt —— CardPanelBody）
        val reduceMotion = rememberReduceMotion()

        if (state.showQuickSwitchWheel && !state.showZoomSlider && state.mostUsedTemplates.isNotEmpty()) {
            QuickSwitchPanel(vm, state, onOpenLutStudio, Modifier.padding(horizontal = 12.dp))
        }

        // 变焦滑动条（用户要求保留：双指变焦 + 点档位展开的 100× 对数滑条）

        // Expandable Liquid Glass 100× Logarithmic Zoom Slider (opens when tapping active zoom chip).
        GlassArea(Zone.ZOOM) {
        val minZoom = state.minZoom
        val maxZoom = state.maxZoom
        AnimatedVisibility(
            visible = state.showZoomSlider && maxZoom > minZoom + 0.05f,
            enter = if (reduceMotion) fadeIn(tween(120)) else slideInVertically(liquidJellySpring()) { it / 2 } + fadeIn(tween(150)),
            exit = if (reduceMotion) fadeOut(tween(100)) else slideOutVertically { it / 2 } + fadeOut(tween(120)),
        ) {
            GlassPanel(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth(),
                cornerRadius = 22.dp,
                overGpuGlass = true,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (state.extraDigitalZoom > 1.05f) {
                                "强制变焦 · ${vm.formatZoom(state.zoom)} (HW ${vm.formatZoom(state.hardwareZoom)})"
                            } else {
                                "变焦 · ${vm.formatZoom(state.zoom)}"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                        )
                        GlassChip(
                            text = "完成",
                            selected = false,
                            onClick = { vm.onToggleZoomSlider(false) },
                            overGpuGlass = true,
                            minWidth = 36.dp,
                        )
                    }
                    GlassSlider(
                        value = ZoomMath.zoomToLogFraction(state.zoomSelection ?: state.zoom, minZoom, maxZoom),
                        onValueChange = vm::onZoomLogFraction,
                        valueRange = 0f..1f,
                        activeTrackColor = LumenColors.Gold,
                        inactiveTrackColor = Color.White.copy(alpha = 0.24f),
                        modifier = Modifier.semantics { contentDescription = "变焦上限 ${vm.formatZoom(maxZoom)}" },
                    )
                    val quickStops = remember(minZoom, maxZoom) {
                        buildList {
                            if (minZoom < 1f) add(minZoom)
                            listOf(1f, 2f, 3f, 5f, 10f, 30f, 50f, 100f).forEach { stop ->
                                if (stop in minZoom..maxZoom) add(stop)
                            }
                            if (lastOrNull()?.let { abs(it - maxZoom) > 0.5f } == true) add(maxZoom)
                        }
                    }
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        state.profile?.lenses.orEmpty().filter { it.facing == state.lens?.facing }.forEach { lens ->
                            if ((lens.cameraId != state.lens?.cameraId || lens.zoomRatio >= minZoom) &&
                                lens != state.widePair?.main && lens != state.widePair?.ultra &&
                                lens.cameraId != state.unavailableUltraId &&
                                (!state.videoBusy || lens.cameraId == state.lens?.cameraId) &&
                                (lens.cameraId != state.lens?.cameraId || quickStops.none { abs(it-lens.zoomRatio)<.01f })) {
                                GlassChip(text="镜头 ${lens.label}×",selected=false,onClick={ vm.onLensSelected(lens) },overGpuGlass=true)
                            }
                        }
                        quickStops.forEach { stop ->
                            val isNear = abs((state.zoomSelection ?: state.zoom) - stop) / stop.coerceAtLeast(1f) < 0.08f
                            GlassChip(
                                text = vm.formatZoom(stop),
                                selected = isNear,
                                onClick = { vm.onZoomTo(stop) },
                                overGpuGlass = true,
                                minWidth = 36.dp,
                            )
                        }
                    }
                }
            }
        }

        if (maxZoom > minZoom + .05f) {
            androidx.compose.runtime.key(state.widePair?.main?.cameraId ?: state.lens?.cameraId, state.mode, minZoom, maxZoom) {
                ZoomWheel(vm, state, reduceMotion)
            }
        }

        }
        // 图1 底部：相册缩略图 / 快门 / 面板入口 + 切换镜头
        // 融合 3.11.1：卡片展开时主底栏收起（快门/翻转/模式选择由 CameraCardLayer 接管）
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            GlassArea(Zone.BL) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(54.dp), contentAlignment = Alignment.Center) {
                        if (state.videoBusy) {
                            val paused = (state.recording as? RecordingState.Recording)?.paused == true
                            GlassIconButton(
                                if (paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                if (paused) "继续录制" else "暂停录制",
                                vm::onPauseResumeRecording, size = 52.dp, glassKey = "gallery",
                                enabled = state.isRecording && !state.videoFinishing,
                            )
                        } else {
                            GalleryThumb(state.lastMedia?.uri, iconRotation, onOpenGallery)
                        }
                    }
                    if (state.mode == CaptureMode.VIDEO) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            ActionModeButton(
                                active = state.actionActive,
                                enabled = state.ready && !state.videoBusy,
                                rotation = iconRotation,
                                toggle = vm::onToggleActionMode,
                            )
                        }
                    }
                }
            }
        GlassArea(Zone.SHUTTER) {
        ShutterButton(
                visual = when {
                    state.videoFinishing -> ShutterVisual.BUSY
                    state.canStopVideo -> ShutterVisual.RECORDING
                    state.mode.isVideo -> ShutterVisual.VIDEO
                    state.capturing && state.burstCount == 0 -> ShutterVisual.BUSY
                    else -> ShutterVisual.PHOTO
                },
                onClick = if (state.canStopVideo) vm::onStopRecording else vm::onShutter,
                enabled = state.shutterEnabled,
                onLongPressStart = if (state.mode.isVideo) null else vm::onBurstStart,
                onLongPressEnd = if (state.mode.isVideo) null else vm::onBurstEnd,
                contentDescription = when {
                    state.videoFinishing -> "正在保存录像"
                    state.canStopVideo -> "停止录制"
                    state.mode.isVideo -> "开始录制"
                    else -> "拍照，长按连拍。"
                },
            )
            }
        GlassArea(Zone.BR) {
        Row(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassIconButton(
                    Icons.Rounded.Apps, "功能面板", { vm.onTogglePanel(CameraPanel.QUICK) },
                    size = if (narrow) 40.dp else 46.dp, iconRotation = iconRotation, glassKey = "quick-panel-entry",
                    active = state.panel == CameraPanel.QUICK, enabled = !state.videoBusy,
                )
                GlassIconButton(
                    Icons.Rounded.Cameraswitch, "切换镜头", vm::onFlip, size = if (narrow) 40.dp else 46.dp,
                    iconRotation = iconRotation, glassKey = "flip", enabled = state.canFlip && !state.videoBusy,
                )
            }}

        }
        GlassArea(Zone.MODE) {
        // 图1 模式条：视频/照片（选中黄字+胶囊）；右侧镜像(黄=开)与闪光灯圆钮
        if (state.videoBusy) {
            // Keep the stop target exactly where the record target was.
            androidx.compose.foundation.layout.Spacer(Modifier.height(44.dp))
        } else {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = if (narrow) 10.dp else 20.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f).padding(end = 6.dp), contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .height(44.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .matchParentSize()
                                .liquidGlass(CircleShape, overGpuGlass = true, rimWidth = 1.25.dp),
                        )
                        LiquidPicker(
                            items = state.modes.map { it.label },
                            selectedIndex = state.modes.indexOf(state.mode).coerceAtLeast(0),
                            onSelect = { index -> vm.onModeSelected(state.modes[index]) },
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlassIconButton(
                        Icons.Rounded.Flip,
                        if (state.settings.mirrorFrontPhotos) "前置镜像已开启" else "前置镜像已关闭",
                        { vm.onToggleMirrorFront() },
                        size = 40.dp,
                        active = state.settings.mirrorFrontPhotos && !state.mode.isVideo,
                        enabled = !state.mode.isVideo,
                    )
                    if (state.caps?.hasFlash == true) {
                        GlassIconButton(
                            when (state.flash) {
                                FlashMode.OFF -> Icons.Rounded.FlashOff
                                FlashMode.AUTO -> Icons.Rounded.FlashAuto
                                FlashMode.ON, FlashMode.TORCH -> Icons.Rounded.FlashOn
                            },
                            when (state.flash) {
                                FlashMode.OFF -> "闪光灯关"
                                FlashMode.AUTO -> "闪光灯自动"
                                FlashMode.ON -> "闪光灯开"
                                FlashMode.TORCH -> "手电筒开"
                            },
                            vm::onCycleFlash, size = 40.dp, active = state.flash != FlashMode.OFF,
                        )
                    }
                }
            }
        }

        }

    }
}

@Composable
private fun GalleryThumb(uri: String?, rotation: Float, onClick: () -> Unit) {
    Box(
        Modifier
            .size(54.dp)
            .liquidTouchStretch(maxTranslateDp = 4.5.dp, maxScaleDelta = 0.055f)
            .liquidGlass(RoundedCornerShape(14.dp), overGpuGlass = true, rimWidth = 1.25.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClickLabel = "打开相册", onClick = onClick)
            .semantics { contentDescription = "相册" },
        contentAlignment = Alignment.Center,
    ) {
        if (uri != null) {
            AsyncImage(
                model = uri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .rotate(rotation),
            )
        } else {
            Icon(Icons.Rounded.PhotoLibrary, null, tint = Color.White, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun FatalState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    GlassPanel(modifier = modifier.padding(24.dp), overGpuGlass = false) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("相机不可用", style = MaterialTheme.typography.titleLarge, color = Color.White)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f))
            Button(onClick = onRetry) { Text("重试") }
        }
    }
}
