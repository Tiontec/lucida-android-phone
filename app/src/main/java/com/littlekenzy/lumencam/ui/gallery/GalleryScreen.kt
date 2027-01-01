package com.littlekenzy.lumencam.ui.gallery

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.material.icons.rounded.KeyboardArrowDown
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

private class CardMask(private val frame:CardFrame):Shape {
    override fun createOutline(size:Size, layoutDirection:LayoutDirection, density:Density):Outline {
        val x=(size.width-frame.width)/2f
        val y=(size.height-frame.height)/2f
        return Outline.Rounded(RoundRect(x,y,size.width-x,size.height-y,frame.radius,frame.radius))
    }
}

private const val CARD_MS = 365
private val cardCurve = CubicBezierEasing(.23f,.78f,.22f,1f)

/**
 * Built-in gallery for the "液态相机" album: adaptive grid, LIVE / RAW / video badges,
 * long-press a Live Photo to play its motion inline, select mode for share/delete.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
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
    val display by vm.displayPreferences.state.collectAsStateWithLifecycle()
    AlbumPhotoWindow(display.hdr && state.items.isNotEmpty())
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    fun hasFullAccess() = Permissions.READ_MEDIA
        .filterNot { it == "android.permission.READ_MEDIA_VISUAL_USER_SELECTED" }
        .all { Permissions.granted(context, it) }
    var hasReadAccess by remember { mutableStateOf(hasFullAccess()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val grid = rememberLazyGridState()
    val years = rememberLazyListState()
    val months = rememberLazyListState()
    val collections = rememberLazyListState()
    val search = rememberLazyListState()
    var tab by rememberSaveable { mutableStateOf(0) }
    var period by rememberSaveable { mutableStateOf(2) }
    val filtered = state.items
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var sourceMenu by remember { mutableStateOf(false) }
    var returnTab by rememberSaveable { mutableStateOf(0) }
    var positioned by rememberSaveable { mutableStateOf(false) }
    val galleryLocation = remember { CardLocation() }
    val catalogRows = rememberSaveableStateHolder()
    var pending by remember { mutableStateOf<LibraryFilter?>(null) }
    var cardOrigin by remember { mutableStateOf<AlbumCardOrigin?>(null) }
    var zoom by remember { mutableStateOf<AlbumCardOrigin?>(null) }
    var exiting by remember { mutableStateOf<GalleryState?>(null) }

    // Do not open on the previous filter while the new index is being built.
    fun openCollection(filter:LibraryFilter, rect:Rect?) {
        if (tab==0 || pending!=null) return
        val parent=galleryLocation.rect()
        cardOrigin = if (rect==null || parent==null || rect.isEmpty || parent.isEmpty) null else
            AlbumCardOrigin(rect.center.x-parent.left,rect.center.y-parent.top,rect.width,rect.height,
                parent.width,parent.height,minOf(rect.width,rect.height)*.16f)
        pending=filter
        vm.browse(filter)
    }
    LaunchedEffect(pending,state.filter,state.loading) {
        if (pending!=null && pending==state.filter && !state.loading && tab!=0) {
            returnTab=tab
            pending=null
            zoom=cardOrigin
            if (filtered.isNotEmpty()) grid.requestScrollToItem(filtered.lastIndex)
            positioned=filtered.isNotEmpty()
            tab=0
            period=2
            selectionMode=false
        }
    }
    LaunchedEffect(tab,state.filter,filtered.isEmpty()) {
        if (tab==0 && filtered.isNotEmpty() && !positioned) {
            grid.requestScrollToItem(filtered.lastIndex)
            positioned = true
        }
    }
    fun browse(filter: LibraryFilter) {
        pending=null
        zoom=null
        if (tab != 0) returnTab = tab
        if (filter == LibraryFilter()) returnTab = 0
        positioned = false
        vm.browse(filter)
        tab = 0; period = 2; selectionMode = false
        if (filter == state.filter && filtered.isNotEmpty()) {
            grid.requestScrollToItem(filtered.lastIndex)
            positioned = true
        }
    }
    var focusId by rememberSaveable { mutableStateOf<Long?>(null) }
    fun changePeriod(next: Int, day: DayCover? = null) {
        if (next == period && day == null) return
        zoom=null
        val current = when (period) {
            0 -> state.timeline.years.getOrNull(years.firstVisibleItemIndex)?.covers?.firstOrNull()
            1 -> state.timeline.months.getOrNull(months.firstVisibleItemIndex)?.covers?.firstOrNull()
            else -> null
        }
        val visible = grid.layoutInfo.visibleItemsInfo
        val index = visible.getOrNull(visible.size/2)?.index ?: grid.firstVisibleItemIndex
        val source = if (period == 2) filtered.getOrNull(index)?.let { entry ->
            state.timeline.dates[entry.id]?.let { DayCover(it,index) }
        } else current
        val anchor = day ?: source
        focusId = anchor?.let { filtered.getOrNull(it.position)?.id }
        val date = anchor?.date ?: filtered.getOrNull(grid.firstVisibleItemIndex)?.let { state.timeline.dates[it.id] } ?: 0
        when (next) {
            0 -> years.requestScrollToItem(state.timeline.rowFor(0,date))
            1 -> months.requestScrollToItem(state.timeline.rowFor(1,date))
            else -> if (anchor != null) grid.requestScrollToItem(anchor.position)
        }
        period = next
    }
    var columns by rememberSaveable { mutableStateOf(4) }
    LifecycleResumeEffect(vm) {
        val next = hasFullAccess()
        // A limited library can change in system settings without changing its grant bit.
        if (hasReadAccess != next || !next) vm.refresh()
        hasReadAccess = next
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
        vm.importUris(uris.toList(), tab == 0 && returnTab == 1)
    }
    LaunchedEffect(Unit) {
        vm.deleteRequests.collect { deleteLauncher.launch(IntentSenderRequest.Builder(it).build()) }
    }
    val selecting = selectionMode || selection.isNotEmpty()
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val wide = LocalConfiguration.current.screenWidthDp >= 520
    val reduceMotion = com.littlekenzy.lumencam.designsystem.glass.rememberReduceMotion()
    val page = if (tab == 0) period else tab+2
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val pages = updateTransition(page,label="图库层级")
    LaunchedEffect(pages.currentState,pages.targetState) {
        if (pages.currentState == pages.targetState) {
            exiting=null
            zoom=null
        }
    }
    val top = insets.calculateTopPadding() + if (hasReadAccess) 72.dp else 120.dp
    val bottom = insets.calculateBottomPadding() + if (wide || selecting) 86.dp else 136.dp
    val contentPadding = PaddingValues(top=top,bottom=bottom)
    val dateText by remember(state.timeline,grid,filtered) {
        derivedStateOf {
            val i = grid.firstVisibleItemIndex
            val stamp = filtered.getOrNull(i)?.let { state.timeline.dates[it.id] }
            stamp?.let { DayCover(it,i).label }.orEmpty()
        }
    }
    fun leave() {
        when {
            selecting -> { selectionMode = false; vm.clearSelection() }
            pending != null -> { pending=null; vm.browse(state.filter) }
            tab != 0 -> { zoom=null; tab=0 }
            returnTab != 0 -> {
                // The old page must keep its exact cells and scroll offset while
                // the unfiltered library is being rebuilt behind the catalog.
                exiting=state
                zoom=cardOrigin
                tab=returnTab
                returnTab=0
                positioned=false
                period=2
                vm.browse(LibraryFilter())
            }
            period != 2 -> changePeriod(2)
            state.filter != LibraryFilter() -> browse(LibraryFilter())
            else -> onBack()
        }
    }
    BackHandler { leave() }
    LaunchedEffect(vm) {
        vm.errors.collect { android.widget.Toast.makeText(context,it,android.widget.Toast.LENGTH_SHORT).show() }
    }
    LaunchedEffect(filtered.isEmpty()) { if (filtered.isEmpty()) selectionMode = false }

    Box(Modifier.fillMaxSize().background(Color.Black)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        PhotoGlassHost(
            enabled = display.glass && state.groups.isNotEmpty(),
            recordForDock = true,
            background = Color.Black,
            photos = { recording ->
                SharedTransitionLayout(Modifier.fillMaxSize().onGloballyPositioned { galleryLocation.coords=it }.then(recording)) {
                pages.AnimatedContent(modifier=Modifier.fillMaxSize(),
                    transitionSpec={
                        if (reduceMotion) return@AnimatedContent EnterTransition.None togetherWith ExitTransition.None
                        if (zoom != null && (initialState >= 3) != (targetState >= 3)) {
                            return@AnimatedContent if (targetState < 3) {
                                (fadeIn(tween(145)) togetherWith fadeOut(tween(220,115))).apply { targetContentZIndex=1f }
                            } else {
                                (fadeIn(tween(175)) togetherWith fadeOut(tween(128,CARD_MS-128))).apply { targetContentZIndex=-1f }
                            }
                        }
                        val dir = albumSlideDirection(initialState, targetState, rtl)
                        if (dir != 0) {
                            return@AnimatedContent (slideInHorizontally(tween(345)) { dir*it/4 } + fadeIn(tween(275)))
                                .togetherWith(slideOutHorizontally(tween(345)) { -dir*it/4 } + fadeOut(tween(245)))
                        }
                        val deeper = targetState > initialState
                        val scale = if (initialState < 3 && targetState < 3) .88f else .975f
                        (fadeIn(tween(235)) + scaleIn(tween(330),initialScale=if (deeper) scale else 1f/scale))
                            .togetherWith(fadeOut(tween(170)) + scaleOut(tween(290),targetScale=if (deeper) 1f/scale else scale))
                    }) { target ->
                    val visibility = this
                    val origin = zoom
                    val progress = transition.animateFloat(transitionSpec={
                        if (origin!=null && !reduceMotion) tween(CARD_MS,easing=cardCurve) else androidx.compose.animation.core.snap()
                    },label="精选集卡片") { if (it==EnterExitState.Visible) 1f else 0f }
                    val cardTransform = if (origin!=null && !reduceMotion && target<3) {
                        Modifier.graphicsLayer {
                            if (size.width==origin.parentWidth && size.height==origin.parentHeight) {
                                val frame=origin.frame(progress.value)
                                translationX=frame.dx
                                translationY=frame.dy
                                scaleX=frame.scale
                                scaleY=frame.scale
                                shape=CardMask(frame)
                                clip=progress.value<1f
                            }
                        }
                    } else Modifier
                    val data = if (target<3 && page>=3) exiting ?: state else state
                    val filtered = data.items
                    val photo: @Composable (Long)->Modifier = { id ->
                        if (reduceMotion || target > 2 || (target == 2 && columns > 8)) Modifier
                        else Modifier.sharedElement(rememberSharedContentState(id),visibility,
                            boundsTransform={ _,_ -> tween(360) })
                    }
                    Box(Modifier.fillMaxSize().then(cardTransform).background(Color.Black)) {
                    when {
                        data.loading -> Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) { CircularProgressIndicator() }
                        data.groups.isEmpty() -> Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
                            EmptyGallery(!hasReadAccess,{ readLauncher.launch(Permissions.READ_MEDIA) })
                        }
                        target >= 3 -> catalogRows.SaveableStateProvider(target) {
                            AlbumCollections(data,target == 4,if (target == 4) search else collections,
                                PaddingValues(top=top,bottom=insets.calculateBottomPadding()+90.dp),::openCollection)
                        }
                        filtered.isEmpty() -> Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
                            TextButton(onClick={browse(LibraryFilter())}) { Text(if(state.filter.category=="由澄影拍摄") "未找到可识别的澄影作品 · 显示全部" else "没有匹配项 · 显示全部",color=ChengyingUi.Accent) }
                        }
                        target < 2 -> PeriodCards(data,target == 0,if (target == 0) years else months,
                            contentPadding, photo, focusId, open={ day -> changePeriod(target+1,day) },
                            filter={ day,level -> browse(state.filter.copy(date=day.date,precision=level)) })
                        else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    state = grid,
                    contentPadding = contentPadding,
                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                    modifier = Modifier.fillMaxSize().pointerInput(grid) {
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
                                        densityTarget = (densityTarget / factor).coerceIn(1f,24f)
                                        val next = galleryColumns(columns, densityTarget)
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
                            item = item, columns = columns, imageMotion = photo(item.id),
                            selected = item.id in selection,
                            selecting = selecting,
                            onClick = { if (selecting) vm.toggleSelection(item.id) else onOpen(item) },
                            onSelect = { vm.toggleSelection(item.id) },
                        )
                    }
                }
                    }
                    }
                }
                }
            },
        ) {
            Box(Modifier.fillMaxWidth().height(insets.calculateTopPadding()+80.dp)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(.92f),Color.Black.copy(.66f),Color.Transparent))))
            Row(Modifier.fillMaxWidth().padding(top=insets.calculateTopPadding()+6.dp,start=10.dp,end=8.dp),
                verticalAlignment=Alignment.CenterVertically) {
                if (tab == 0 && returnTab != 0 && !selecting) {
                    TextButton(modifier=Modifier.liquidGlass(RoundedCornerShape(24.dp)),onClick={ leave() }) {
                        Text(if (returnTab == 1) "‹ 精选集" else "‹ 搜索",color=ChengyingUi.Accent)
                    }
                } else GlassIconButton(Icons.Rounded.KeyboardArrowDown,"返回",{ leave() },overGpuGlass=false,tint=Color.White)
                if (!selecting && returnTab == 0) {
                    Spacer(Modifier.width(4.dp))
                    AlbumSettingsButton(display, vm.displayPreferences::save)
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f).clickable(enabled=!selecting && tab==0) {
                    sourceMenu = true
                }) {
                    androidx.compose.material3.DropdownMenu(modifier=Modifier.liquidGlass(RoundedCornerShape(20.dp)),shape=RoundedCornerShape(20.dp),containerColor=Color.Black.copy(.72f),expanded=sourceMenu,onDismissRequest={ sourceMenu=false }) {
                        for (label in listOf("全部照片","由澄影拍摄")) {
                            androidx.compose.material3.DropdownMenuItem(text={ Text(label) },onClick={
                                sourceMenu=false
                                when(label) {
                                    "全部照片" -> browse(LibraryFilter())
                                    "由澄影拍摄" -> browse(LibraryFilter(category=label))
                                }
                            })
                        }
                    }
                    Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(when {
                        selecting -> "已选 ${selection.size} 项"
                        tab == 1 -> "精选集"
                        tab == 2 -> "搜索"
                        else -> "${state.filter.title.ifEmpty { "图库" }} ${filtered.size}"
                    },modifier=Modifier.weight(1f,fill=false),fontSize=21.sp,lineHeight=26.sp,maxLines=1,overflow=TextOverflow.Ellipsis,
                        color=Color.White,fontWeight=FontWeight.Bold)
                    if (tab == 0 && !selecting) Text("⌄",Modifier.padding(start=4.dp).liquidGlass(RoundedCornerShape(16.dp)).padding(horizontal=6.dp),color=Color.White)
                    }
                    if (tab == 0 && period == 2 && !selecting) Text(dateText,fontSize=12.sp,
                        lineHeight=16.sp,color=Color.LightGray,maxLines=1)
                }
                if (tab == 0 && filtered.isNotEmpty()) {
                    Text(if (selecting) "取消" else "选择",Modifier.liquidGlass(RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp))
                        .background(Color.White.copy(.14f)).clickable {
                            if (selecting) { vm.clearSelection(); selectionMode=false }
                            else { if (period != 2) changePeriod(2); selectionMode=true }
                        }.padding(horizontal=10.dp,vertical=10.dp),color=Color.White,fontSize=15.sp)
                }
                Spacer(Modifier.width(5.dp))
                TextButton(modifier=Modifier.liquidGlass(RoundedCornerShape(24.dp)),onClick={importLauncher.launch(arrayOf("image/*","video/*"))}) {
                    Text("导入",color=ChengyingUi.Accent,fontWeight=FontWeight.SemiBold)
                }
            }
            if (!selecting) {
                AlbumDock(tab,period,{ next ->
                    if (tab==0 && next==returnTab && returnTab!=0) leave()
                    else {
                        if (pending!=null) { pending=null; vm.browse(state.filter) }
                        zoom=null
                        if (tab == 0 && next == 0) browse(LibraryFilter())
                        else tab = next
                    }
                },{ changePeriod(it) },Modifier.align(Alignment.BottomCenter)
                    .padding(bottom=insets.calculateBottomPadding()+4.dp))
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
            if (selection.isNotEmpty()) {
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
                            vm.clearSelection(); selectionMode=false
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
            confirmButton = { TextButton(onClick = { confirmDelete = false; selectionMode=false; vm.deleteSelected() }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun GalleryCell(
    item: MediaItem, columns: Int, imageMotion: Modifier,
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
    onSelect: () -> Unit,
) {
    val context = LocalContext.current
    val tile = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp *
        androidx.compose.ui.platform.LocalDensity.current.density / (if (columns >= 10) 10 else if (columns >= 4) 4 else columns)).toInt().coerceIn(64, 1024)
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
            .clip(RoundedCornerShape(2.dp))
            .then(if (item.inAppAlbum) Modifier.border(if (columns>=10) 1.dp else 2.dp,Color(0xFFFF8A3D),RoundedCornerShape(2.dp)) else Modifier)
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
            modifier = Modifier.fillMaxSize().then(imageMotion),
        )
        if (playingLive && item.isLive) {
            LivePhotoOverlay(item = item, playing = true, modifier = Modifier.fillMaxSize(), fillCrop = true)
        }
        if (columns < 10) {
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
        Text("还没有照片", style = MaterialTheme.typography.titleLarge, color = Color.White)
        Text(
            if (showPermissionHint) "允许访问全部照片和视频后，可浏览手机相册。" else "手机相册中还没有可显示的照片或视频。",
            style = MaterialTheme.typography.bodyMedium, color = Color.LightGray,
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
