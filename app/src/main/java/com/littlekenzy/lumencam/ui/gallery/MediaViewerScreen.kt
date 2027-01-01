package com.littlekenzy.lumencam.ui.gallery

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.rounded.Adjust
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.littlekenzy.lumencam.designsystem.components.Badge
import com.littlekenzy.lumencam.designsystem.components.GlassIconButton
import com.littlekenzy.lumencam.designsystem.glass.PhotoGlassHost
import com.littlekenzy.lumencam.designsystem.glass.liquidGlass
import com.littlekenzy.lumencam.designsystem.glass.liquidTouchStretch
import com.littlekenzy.lumencam.designsystem.theme.CameraGlassTheme
import com.littlekenzy.lumencam.designsystem.theme.LumenColors
import com.littlekenzy.lumencam.domain.model.MediaItem
import com.littlekenzy.lumencam.domain.model.MediaType

/** Full-screen pager: zoomable photos, Live Photo motion on long-press, video playback. */
@Composable
fun MediaViewerScreen(
    mediaId: Long,
    onBack: () -> Unit,
    onEdit: (MediaItem) -> Unit,
    onErase: (MediaItem) -> Unit = {},
    onExportAsVideo: (MediaItem, Double?) -> Unit = { _, _ -> },
    vm: GalleryViewModel = hiltViewModel(),
) {
    var restoredId by rememberSaveable(mediaId) { mutableStateOf(mediaId) }
    var resumed by remember { mutableStateOf(false) }
    androidx.lifecycle.compose.LifecycleResumeEffect(vm) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val items = state.items
    val context = LocalContext.current
    if (state.loading) return
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val start = remember(items) { items.indexOfFirst { it.id == restoredId }.coerceAtLeast(0) }
    val pager = rememberPagerState(initialPage = start) { items.size }
    var chromeVisible by remember { mutableStateOf(true) }
    var playingLive by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    var showVideoMenu by remember { mutableStateOf(false) }
    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { }
    LaunchedEffect(Unit) { vm.deleteRequests.collect { deleteLauncher.launch(IntentSenderRequest.Builder(it).build()) } }
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val pageIndex = pager.currentPage.coerceIn(0,items.lastIndex)
    val current = items.getOrNull(pageIndex)
    val display by vm.displayPreferences.state.collectAsStateWithLifecycle()
    AlbumPhotoWindow(display.hdr && current?.type == MediaType.PHOTO)
    var scrub by remember(items) { mutableStateOf<Int?>(null) }
    var playOnce by remember(current?.id, scrub == null, resumed, pager.isScrollInProgress) { mutableStateOf(0) }
    val reduce = com.littlekenzy.lumencam.designsystem.glass.rememberReduceMotion()
    LaunchedEffect(current?.id) {
        playingLive = false
        current?.let { restoredId = it.id }
    }

    CameraGlassTheme {
        Box(Modifier.fillMaxSize().background(Color.Black)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
            PhotoGlassHost(
                enabled = display.glass && current?.type == MediaType.PHOTO && !playingLive && chromeVisible,
                background = Color.Black,
                photos = { recording ->
                    Box(Modifier.fillMaxSize().then(recording)) {
                    HorizontalPager(
                        state = pager,
                        userScrollEnabled = !playingLive && scrub == null,
                        modifier = Modifier.fillMaxSize(),
                        key = { items[it].id },
                    ) { page ->
                        val item = items[page]
                        when (item.type) {
                            MediaType.VIDEO -> VideoPlayer(item.uri, Modifier.fillMaxSize()
                                .padding(bottom=if (chromeVisible) insets.calculateBottomPadding()+138.dp else 0.dp),
                                hdr = display.hdr,
                                autoPlay = page == pager.settledPage && scrub == null && resumed && !pager.isScrollInProgress)
                            MediaType.PHOTO -> ZoomablePhoto(
                                item = item,
                                isCurrentPage = page == pager.settledPage && scrub == null && resumed && !pager.isScrollInProgress,
                                autoPreview = display.autoPreview && !reduce, onDismiss = onBack,
                                hdr = display.hdr,
                                playOnce = if (page == pager.currentPage) playOnce else 0,
                                onTap = { chromeVisible = !chromeVisible },
                                onLivePlayingChanged = { if (page == pager.currentPage) playingLive = it },
                            )
                        }
                    }
                    scrub?.let { index ->
                        items.getOrNull(index)?.let { entry ->
                            AlbumThumbnail(entry,300.dp,Modifier.fillMaxSize().background(Color.Black),fit=true)
                        }
                    }
                    }
                },
            ) {
                if (chromeVisible && current != null) {
                    AlbumFilmstrip(items,pageIndex,Modifier.align(Alignment.BottomCenter)
                        .padding(bottom=insets.calculateBottomPadding()+76.dp),preview={ scrub = it },settle={ index ->
                        if (index in items.indices) pager.requestScrollToPage(index)
                        scrub = null
                    })
                    if (scrub == null) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = insets.calculateTopPadding() + 8.dp, start = 12.dp, end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack, overGpuGlass = false)
                        Spacer(Modifier.weight(1f))
                        if (current.isLive) {
                            Row(Modifier.background(Color.Black.copy(.72f),RoundedCornerShape(24.dp))
                                .clickable { playOnce++ }.padding(horizontal=12.dp,vertical=10.dp),
                                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.Adjust,null,tint=Color(0xFFFFB812))
                                Text("实况",color=Color(0xFFFFB812),fontWeight=FontWeight.SemiBold,fontSize=15.sp)
                            }
                        }
                        if (current.isRaw) Badge("RAW", color = LumenColors.Gold, textColor = Color.Black)
                    }
                    Row(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = insets.calculateBottomPadding() + 16.dp)
                            .liquidTouchStretch(maxTranslateDp = 4.dp, maxScaleDelta = 0.03f)
                            .liquidGlass(RoundedCornerShape(28.dp), rimWidth = 1.25.dp)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        GlassIconButton(Icons.Rounded.Share, "分享", { shareMedia(context, listOf(current)) }, overGpuGlass = false)
                        if (current.type == MediaType.PHOTO && !current.mimeType.contains("dng")) {
                            GlassIconButton(Icons.Rounded.AutoFixHigh, "魔法橡皮擦", { onErase(current) }, overGpuGlass = false)
                            GlassIconButton(Icons.Rounded.Edit, "编辑", { onEdit(current) }, overGpuGlass = false)
                        }
                        if (current.isLive || (current.type == MediaType.VIDEO && current.durationMs in 1L..15_000L)) {
                            Box {
                                GlassIconButton(Icons.Rounded.MovieCreation, "导出为视频", { showVideoMenu = true }, overGpuGlass = false)
                                DropdownMenu(expanded = showVideoMenu, onDismissRequest = { showVideoMenu = false }) {
                                    DropdownMenuItem(
                                        text = { Text("导出为视频（编辑器）") },
                                        onClick = { showVideoMenu = false; onExportAsVideo(current, null) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("快速循环 3 秒") },
                                        onClick = { showVideoMenu = false; onExportAsVideo(current, 3.0) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("快速循环 5 秒") },
                                        onClick = { showVideoMenu = false; onExportAsVideo(current, 5.0) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("快速循环 10 秒") },
                                        onClick = { showVideoMenu = false; onExportAsVideo(current, 10.0) },
                                    )
                                }
                            }
                        }
                        GlassIconButton(Icons.Rounded.Info, "详情", { showInfo = true }, overGpuGlass = false)
                        GlassIconButton(Icons.Rounded.Delete, "删除", { confirmDelete = true }, overGpuGlass = false)
                    }
                    }
                }
            }
        }
    }

    if (confirmDelete && current != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("确定删除这${if (current.type == MediaType.VIDEO) "段视频" else "张照片"}吗？") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete(listOf(current)) }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }
    if (showInfo && current != null) MediaDetails(current) { showInfo = false }
}

@Composable
private fun ZoomablePhoto(
    item: MediaItem,
    isCurrentPage: Boolean,
    autoPreview: Boolean, onDismiss: () -> Unit,
    hdr: Boolean,
    playOnce: Int,
    onTap: () -> Unit,
    onLivePlayingChanged: (Boolean) -> Unit,
) {
    var scale by remember(item.id) { mutableFloatStateOf(1f) }
    var offset by remember(item.id) { mutableStateOf(Offset.Zero) }
    var playLive by remember(item.id) { mutableStateOf(false) }
    val dismiss by rememberUpdatedState(onDismiss)
    var pull by remember(item.id) { mutableFloatStateOf(0f) }
    val release by androidx.compose.animation.core.animateFloatAsState(pull,
        animationSpec=if (pull > 0) androidx.compose.animation.core.snap() else androidx.compose.animation.core.tween(185),
        label="下拉返回")
    val currentItem by rememberUpdatedState(item)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnLiveChanged by rememberUpdatedState(onLivePlayingChanged)
    val haptics = LocalHapticFeedback.current
    val transform = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 6f)
        offset = if (scale > 1f) offset + pan else Offset.Zero
    }
    LaunchedEffect(isCurrentPage) {
        if (!isCurrentPage && playLive) playLive = false
    }
    LaunchedEffect(playLive) { currentOnLiveChanged(playLive) }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(item.id) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed=false)
                    if (scale > 1.01f || playLive) return@awaitEachGesture
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val c = event.changes.singleOrNull() ?: break
                            if (c.isConsumed || scale > 1.01f || playLive) break
                            val delta = c.position-down.position
                            if (!c.pressed) {
                                if (pull > minOf(124.dp.toPx(),size.height*.2f) ||
                                    (pull > 48.dp.toPx() && c.uptimeMillis-down.uptimeMillis < 220)) dismiss()
                                break
                            }
                            if (pull == 0f) {
                                if (delta.getDistance() < viewConfiguration.touchSlop) continue
                                if (delta.y <= kotlin.math.abs(delta.x)*1.25f) break
                            }
                            c.consume()
                            pull = delta.y.coerceAtLeast(0f)
                        }
                    } finally { pull = 0f }
                }
            }
            .pointerInput(item.id) {
                val holdSlop = 28.dp.toPx()
                val tapSlop = viewConfiguration.touchSlop
                var lastTapTime = 0L
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downPos = down.position
                    val downTime = System.currentTimeMillis()
                    var moved = 0f
                    var multi = false

                    val endedEarly = withTimeoutOrNull(240L) {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.size >= 2 || event.changes.any { it.isConsumed }) {
                                multi = true
                                return@withTimeoutOrNull true
                            }
                            val c = event.changes.firstOrNull() ?: return@withTimeoutOrNull true
                            moved = maxOf(moved, (c.position - downPos).getDistance())
                            if (!c.pressed) return@withTimeoutOrNull true
                            if (moved > holdSlop) return@withTimeoutOrNull true
                        }
                    }

                    if (endedEarly == null && !multi && moved <= holdSlop && scale <= 1.05f && currentItem.isLive) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        playLive = true
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                event.changes.forEach { it.consume() }
                                if (event.changes.none { it.pressed }) break
                            }
                        } finally {
                            playLive = false
                        }
                    } else if (!multi && moved <= tapSlop && System.currentTimeMillis() - downTime < 240L) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapTime < 280L) {
                            lastTapTime = 0L
                            if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                        } else {
                            lastTapTime = now
                            currentOnTap()
                        }
                    }
                }
            }
            .transformable(transform, canPan = { scale > 1f })
            .graphicsLayer {
                val progress = (release / size.height.coerceAtLeast(1f)).coerceIn(0f,1f)
                translationY = release
                scaleX = 1f-progress*.42f
                scaleY = scaleX
                alpha = 1f-progress*.55f
            },
        contentAlignment = Alignment.Center,
    ) {
        val viewerContext = LocalContext.current
        // Decode up to 4096px native resolution instead of screen viewport size (~1080px) so
        // zooming 2.5x-6x onto small text/numbers stays crisp instead of stretching a thumbnail.
        val fullResRequest = remember(item.uri, item.sizeBytes, item.dateTakenMs, hdr) {
            ImageRequest.Builder(viewerContext)
                .data(item.uri)
                .albumStill(item, hdr)
                .size(4096, 4096)
                .scale(Scale.FIT)
                .precision(Precision.INEXACT)
                .crossfade(false)
                .build()
        }
        AsyncImage(
            model = fullResRequest,
            contentDescription = item.displayName,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
        if (item.isLive && (isCurrentPage || playLive)) {
            LivePhotoOverlay(
                item = item,
                playing = playLive,
                preview = isCurrentPage && autoPreview,
                playOnce = playOnce,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
            )
        }
        if (item.mimeType.contains("dng")) {
            Text(
                "RAW 预览（内嵌渲染因设备而异）",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 154.dp),
            )
        }
    }
}
