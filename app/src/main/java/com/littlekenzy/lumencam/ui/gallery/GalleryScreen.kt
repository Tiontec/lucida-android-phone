package com.littlekenzy.lumencam.ui.gallery

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CircularProgressIndicator
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Adjust
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.littlekenzy.lumencam.designsystem.components.Badge
import com.littlekenzy.lumencam.designsystem.components.GlassIconButton
import com.littlekenzy.lumencam.designsystem.glass.PhotoGlassHost
import com.littlekenzy.lumencam.designsystem.glass.liquidGlass
import com.littlekenzy.lumencam.designsystem.theme.ChengyingUi
import com.littlekenzy.lumencam.designsystem.theme.LumenColors
import com.littlekenzy.lumencam.domain.model.MediaItem
import com.littlekenzy.lumencam.domain.model.MediaType
import com.littlekenzy.lumencam.ui.permissions.Permissions

/**
 * Built-in gallery for the "液态相机" album: adaptive grid, LIVE / RAW / video badges,
 * long-press a Live Photo to play its motion inline, select mode for share/delete.
 */
@Composable
fun GalleryScreen(
    onBack: () -> Unit,
    onOpen: (MediaItem) -> Unit,
    onMakeVideo: (List<MediaItem>) -> Unit = {},
    onOpenLiveToVideo: () -> Unit = {},
    vm: GalleryViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    fun hasFullAccess() = Permissions.READ_MEDIA
        .filterNot { it == "android.permission.READ_MEDIA_VISUAL_USER_SELECTED" }
        .all { Permissions.granted(context, it) }
    var hasReadAccess by remember { mutableStateOf(hasFullAccess()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val grid = rememberLazyGridState()
    var month by rememberSaveable { mutableStateOf("") }
    var dates by rememberSaveable { mutableStateOf(false) }
    val filtered = state.months[month] ?: state.items
    LaunchedEffect(state.months, month) {
        if (!state.loading && month.isNotEmpty() && month !in state.months) month = ""
    }
    if (dates) {
        val labels = listOf("") + state.months.keys
        AlertDialog(
            onDismissRequest = { dates = false },
            title = { Text("按月份查看") },
            text = {
                LazyColumn(Modifier.fillMaxWidth()) {
                    items(labels.size, key = { labels[it] }) { index ->
                        val key = labels[index]
                        val count = state.months[key]?.size ?: state.items.size
                        Text("${key.ifBlank { "全部照片和视频" }} · $count 项",
                            modifier = Modifier.fillMaxWidth().clickable {
                                month = key
                                dates = false
                                grid.requestScrollToItem(0)
                            }.padding(vertical = 13.dp),
                            color = if (key == month) ChengyingUi.Accent else MaterialTheme.colorScheme.onSurface)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { dates = false }) { Text("关闭") } },
        )
    }
    var columns by rememberSaveable { mutableStateOf(4) }
    LifecycleResumeEffect(vm) {
        hasReadAccess = hasFullAccess()
        vm.refresh()
        onPauseOrDispose { }
    }
    val readLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasReadAccess = hasFullAccess()
        vm.refresh()
    }
    LaunchedEffect(Unit) {
        val prefs = context.getSharedPreferences("galleryPermissions", android.content.Context.MODE_PRIVATE)
        if (!hasReadAccess && !asked && !prefs.getBoolean("prompted",false)) {
            asked = true
            prefs.edit().putBoolean("prompted",true).apply()
            readLauncher.launch(Permissions.READ_MEDIA)
        }
    }
    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.importUris(uris.toList())
    }
    LaunchedEffect(Unit) {
        vm.deleteRequests.collect { deleteLauncher.launch(IntentSenderRequest.Builder(it).build()) }
    }
    val selecting = selection.isNotEmpty()
    val insets = WindowInsets.safeDrawing.asPaddingValues()

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (state.loading) CircularProgressIndicator(Modifier.align(Alignment.Center))
        if (!state.loading && state.items.isEmpty()) {
            EmptyGallery(
                showPermissionHint = !hasReadAccess,
                onGrant = { readLauncher.launch(Permissions.READ_MEDIA) },
                modifier = Modifier.align(Alignment.Center),
            )
        }
        PhotoGlassHost(
            enabled = state.items.isNotEmpty(),
            background = MaterialTheme.colorScheme.background,
            photos = { recording ->
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    state = grid,
                    contentPadding = PaddingValues(
                        start = 1.dp, end = 1.dp,
                        top = insets.calculateTopPadding() + (if (hasReadAccess) 68.dp else 116.dp),
                        bottom = insets.calculateBottomPadding() + 16.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                    modifier = Modifier.fillMaxSize().then(recording).pointerInput(grid) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            var pinch = false
                            var densityTarget = columns.toFloat()
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.changes.count { it.pressed } >= 2) {
                                    pinch = true
                                    val factor = event.calculateZoom()
                                    if (factor.isFinite() && factor > 0f) {
                                        densityTarget = (densityTarget / factor).coerceIn(2f,6f)
                                        val next = pinchColumns(columns, densityTarget)
                                        if (next != columns) {
                                            val focus = event.calculateCentroid(useCurrent = true)
                                            val anchor = grid.layoutInfo.visibleItemsInfo.minByOrNull {
                                                val dx = it.offset.x + it.size.width / 2f - focus.x
                                                val dy = it.offset.y + it.size.height / 2f - focus.y
                                                dx*dx + dy*dy
                                            }
                                            columns = next
                                            if (anchor != null) {
                                                val top = anchor.offset.y + (anchor.size.height - size.width / next) / 2
                                                grid.requestScrollToItem(anchor.index, -top)
                                            }
                                        }
                                    }
                                }
                                if (pinch) event.changes.forEach { it.consume() }
                            } while (event.changes.any { it.pressed })
                        }
                    },
                ) {
                    items(filtered, key = { it.id }, contentType = { it.type }) { item ->
                        GalleryCell(
                            item = item,
                            selected = item.id in selection,
                            selecting = selecting,
                            onClick = { if (selecting) vm.toggleSelection(item.id) else onOpen(item) },
                            onSelect = { vm.toggleSelection(item.id) },
                        )
                    }
                }
            },
        ) {
            // 澄影风格顶栏：左圆返回 / 中「相册 N 项」/ 右 选择(白) 导入(黄)
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = insets.calculateTopPadding() + 6.dp, start = 12.dp, end = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassIconButton(
                        Icons.AutoMirrored.Rounded.ArrowBack, "返回相机",
                        { if (selecting) vm.clearSelection() else onBack() },
                        overGpuGlass = false, tint = Color.White,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (selecting) "已选 ${selection.size} 项" else "${month.ifBlank { "相册" }} · ${filtered.size} 项 ▾",
                        modifier = Modifier.weight(1f).clickable(enabled = !selecting) { dates = true },
                        maxLines = 2, fontSize = 14.sp,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                    if (selecting) {
                        TextButton(onClick = { vm.clearSelection() }) {
                            Text("取消", color = Color.White)
                        }
                    } else {
                        TextButton(onClick = {
                            filtered.firstOrNull()?.let { vm.toggleSelection(it.id) }
                        }) {
                            Text("选择", color = Color.White)
                        }
                    }
                    TextButton(onClick = { importLauncher.launch(arrayOf("image/*", "video/*")) }) {
                        Text("导入", color = ChengyingUi.Accent, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (!hasReadAccess) {
                Row(Modifier.fillMaxWidth().padding(top=insets.calculateTopPadding()+60.dp)
                    .background(Color.Black.copy(alpha=0.86f)).height(48.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
                    TextButton(onClick={readLauncher.launch(Permissions.READ_MEDIA)}) {
                        Text("管理照片和视频访问权限",color=ChengyingUi.Accent)
                    }
                    TextButton(onClick={Permissions.openAppSettings(context)}) { Text("系统设置",color=Color.White) }
                }
            }
            // 选择模式底部操作栏：分享 / 生成视频 / 删除
            if (selecting) {
                Row(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = insets.calculateBottomPadding() + 12.dp)
                        .liquidGlass(RoundedCornerShape(24.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassIconButton(Icons.Rounded.Share, "分享所选", {
                        shareMedia(context, state.items.filter { it.id in selection })
                    }, overGpuGlass = false, tint = Color.White)
                    GlassIconButton(Icons.Rounded.MovieCreation, "生成视频", {
                        val ordered = state.items.associateBy { it.id }.let { index -> selection.mapNotNull(index::get) }
                        if (ordered.isNotEmpty()) {
                            vm.clearSelection()
                            onMakeVideo(ordered)
                        }
                    }, overGpuGlass = false, tint = Color.White)
                    GlassIconButton(Icons.Rounded.Delete, "删除所选", { confirmDelete = true }, overGpuGlass = false, tint = Color.White)
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除所选 ${selection.size} 项？") },
            text = { Text("RAW 和实况照片的配套文件也会一并删除。") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteSelected() }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun GalleryCell(
    item: MediaItem,
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
    onSelect: () -> Unit,
) {
    val context = LocalContext.current
    val tile = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp *
        androidx.compose.ui.platform.LocalDensity.current.density / 2).toInt().coerceIn(160, 512)
    // Reuse the same bounded, cropped cache entry as the user changes grid density.
    val request = remember(item.uri, item.sizeBytes, item.dateTakenMs, tile) {
        coil.request.ImageRequest.Builder(context).data(item.uri)
            .memoryCacheKey("grid:${item.uri}:${item.sizeBytes}:${item.dateTakenMs}:$tile")
            .size(tile, tile).precision(coil.size.Precision.INEXACT).scale(coil.size.Scale.FILL)
            .crossfade(false).build()
    }
    var playingLive by remember(item.id) { mutableStateOf(false) }
    val currentItem by rememberUpdatedState(item)
    val currentSelecting by rememberUpdatedState(selecting)
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val haptics = LocalHapticFeedback.current
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xFF1A1C20))
            .semantics {
                contentDescription = buildString {
                    append(if (item.type == MediaType.VIDEO) "视频" else "照片")
                    if (item.isLive) append("，实况")
                    if (item.isRaw) append("，RAW")
                }
                stateDescription = if (selected) "已选" else ""
            }
            .pointerInput(item.id) {
                val holdSlop = 24.dp.toPx()
                val tapSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (down.isConsumed) return@awaitEachGesture
                    val downPos = down.position
                    val downTime = System.currentTimeMillis()
                    var moved = 0f

                    val endedEarly = withTimeoutOrNull(240L) {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.size != 1 || event.changes.any { it.isConsumed }) {
                                moved = Float.MAX_VALUE
                                return@withTimeoutOrNull true
                            }
                            val c = event.changes.first()
                            moved = maxOf(moved, (c.position - downPos).getDistance())
                            if (!c.pressed || moved > holdSlop) return@withTimeoutOrNull true
                        }
                    }

                    if (endedEarly == null && moved <= holdSlop) {
                        if (currentItem.isLive && !currentSelecting) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            playingLive = true
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    event.changes.forEach { it.consume() }
                                    if (event.changes.none { it.pressed }) break
                                }
                            } finally {
                                playingLive = false
                            }
                        } else {
                            // Non-live item (or already selecting): long-press selects.
                            val lifted = withTimeoutOrNull(200L) {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    if (event.changes.size != 1 || event.changes.any { it.isConsumed }) {
                                moved = Float.MAX_VALUE
                                return@withTimeoutOrNull true
                            }
                                    val c = event.changes.first()
                                    moved = maxOf(moved, (c.position - downPos).getDistance())
                                    if (!c.pressed || moved > holdSlop) return@withTimeoutOrNull true
                                }
                            }
                            if (lifted == null && moved <= holdSlop) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                currentOnSelect()
                                while (true) {
                                    val event = awaitPointerEvent()
                                    event.changes.forEach { it.consume() }
                                    if (event.changes.none { it.pressed }) break
                                }
                            }
                        }
                    } else if (moved <= tapSlop && System.currentTimeMillis() - downTime < 240L) {
                        currentOnClick()
                    }
                }
            },
    ) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (playingLive && item.isLive) {
            LivePhotoOverlay(item = item, playing = true, modifier = Modifier.fillMaxSize(), fillCrop = true)
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(0.65f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.45f))),
        )
        // 实况角标：左上同心圆图标（图9）
        if (item.isLive) {
            Icon(
                Icons.Rounded.Adjust,
                contentDescription = "实况",
                tint = if (playingLive) ChengyingUi.Accent else Color.White.copy(alpha = 0.9f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp)
                    .size(14.dp)
                    .background(Color.Black.copy(alpha = 0.25f), CircleShape)
                    .padding(1.dp),
            )
        }
        Row(
            Modifier.align(Alignment.BottomStart).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (item.isRaw) Badge("RAW", color = LumenColors.Gold.copy(alpha = 0.85f), textColor = Color.Black)
        }
        if (item.type == MediaType.VIDEO) {
            Row(Modifier.align(Alignment.BottomEnd).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.PlayCircle, null, tint = Color.White, modifier = Modifier.size(14.dp))
                Text(" ${formatDuration(item.durationMs)}", style = MaterialTheme.typography.labelSmall, color = Color.White)
            }
        }
        if (selecting) {
            Icon(
                Icons.Rounded.CheckCircle,
                null,
                tint = if (selected) ChengyingUi.Accent else Color.White.copy(alpha = 0.5f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .background(Color.Black.copy(alpha = 0.3f), CircleShape),
            )
        }
    }
}

@Composable
private fun EmptyGallery(showPermissionHint: Boolean, onGrant: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Rounded.PhotoLibrary, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
        Text("还没有照片", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
        Text(
            if (showPermissionHint) "允许访问全部照片和视频后，可浏览手机相册。" else "手机相册中还没有可显示的照片或视频。",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (showPermissionHint) {
            TextButton(onClick = onGrant) { Text("允许访问照片和视频") }
        }
    }
}

fun formatDuration(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}
