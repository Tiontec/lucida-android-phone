package com.littlekenzy.lumencam.ui.gallery

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import com.littlekenzy.lumencam.designsystem.glass.albumDockLens
import com.littlekenzy.lumencam.designsystem.glass.rememberReduceMotion
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.littlekenzy.lumencam.designsystem.glass.liquidGlass
import com.littlekenzy.lumencam.designsystem.theme.ChengyingUi
import com.littlekenzy.lumencam.domain.model.MediaItem

private val pill = RoundedCornerShape(50)
private val shade = Color.Black.copy(alpha = .52f)
private val light = Color.White.copy(alpha = .14f)

@Composable
internal fun AlbumThumbnail(item: MediaItem, width: Dp, modifier: Modifier, fit: Boolean = false) {
    val context = LocalContext.current
    val pixels = with(LocalDensity.current) { width.roundToPx().coerceIn(96, 1440) }
    val request = remember(item.uri, item.sizeBytes, item.dateTakenMs, pixels, fit) {
        ImageRequest.Builder(context).data(item.uri)
            .size(pixels,pixels).precision(Precision.INEXACT)
            .memoryCacheKey("album:${item.uri}:${item.dateTakenMs}:${item.sizeBytes}:$pixels:$fit")
            .scale(if (fit) coil.size.Scale.FIT else coil.size.Scale.FILL)
            .crossfade(false).build()
    }
    AsyncImage(request, item.displayName, modifier, contentScale = if (fit) ContentScale.Fit else ContentScale.Crop)
}

@Composable
internal fun AlbumDock(tab: Int, period: Int, onTab: (Int)->Unit, onPeriod: (Int)->Unit, modifier: Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
        val wide = maxWidth >= 520.dp
        val levels: @Composable () -> Unit = {
            if (tab == 0) DockStrip(period,onPeriod,Modifier.width(192.dp).height(44.dp),4.dp) {
                listOf("年","月","全部").forEachIndexed { i,label ->
                    Box(Modifier.weight(1f).fillMaxHeight().clip(pill)

                        .semantics { selected = period == i }
                        .clickable { onPeriod(i) },contentAlignment=Alignment.Center) {
                        Text(label,color=Color.White,fontSize=14.sp,fontWeight=FontWeight.SemiBold,maxLines=1)
                    }
                }
            }
        }
        val tabs: @Composable () -> Unit = {
            DockStrip(tab,onTab,Modifier.width(258.dp).height(64.dp),5.dp) {
                val icons = listOf(Icons.Rounded.PhotoLibrary,Icons.Rounded.Collections,Icons.Rounded.Search)
                listOf("图库","精选集","搜索").forEachIndexed { i,label ->
                    val color = if (tab == i) ChengyingUi.Accent else Color.White
                    Column(Modifier.weight(1f).fillMaxHeight().clip(pill)

                        .semantics { selected = tab == i }
                        .clickable { onTab(i) },
                        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                        Icon(icons[i],null,tint=color,modifier=Modifier.size(22.dp))
                        Text(label,color=color,fontSize=11.sp,lineHeight=14.sp,maxLines=1,fontWeight=FontWeight.SemiBold)
                    }
                }
            }
        }
        if (wide) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            if (tab==0) levels() else Spacer(Modifier.width(192.dp))
            tabs()
        } else Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)) {
            levels(); tabs()
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PeriodCards(
    data: GalleryState, annual: Boolean, list: LazyListState, padding: PaddingValues,
    photo: @Composable (Long)->Modifier, focusId: Long?, open: (DayCover)->Unit, filter: (DayCover,Int)->Unit,
) {
    val focused = remember(data.items,focusId) {
        val position = if (focusId == null) -1 else data.items.indexOfFirst { it.id == focusId }
        if (position < 0) null else data.timeline.dates[focusId]?.let { DayCover(it,position) }
    }
    val cards = if (annual) data.timeline.years else data.timeline.months
    if (cards.isEmpty()) {
        Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) { Text("暂无可用日期", color=Color.LightGray) }
        return
    }
    LazyColumn(Modifier.fillMaxSize(),state=list,contentPadding=padding,
        horizontalAlignment = Alignment.CenterHorizontally) {
        items(cards,key={it.covers.first().date}) { row ->
            Column(Modifier.widthIn(max=580.dp).fillMaxWidth().padding(horizontal=18.dp)) {
                val first = row.covers.first()
                if (row.heading) {
                    Text(first.monthLabel,modifier = Modifier.fillMaxWidth()
                        .clickable { filter(first,1) }.padding(top=16.dp,bottom=9.dp),
                        color=Color.White,fontSize=21.sp,fontWeight=FontWeight.Bold)
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val gap = 3.dp
                    val side = (maxWidth-2*gap)/3
                    val large = side*2+gap
                    val full = maxWidth
                    val n = row.covers.size
                    val tile: @Composable (Int,Dp,Dp) -> Unit = { index,w,h ->
                        val original = row.covers[index]
                        val day = focused?.takeIf { if (annual) it.year == original.year else it.date == original.date } ?: original
                        val entry = data.items[day.position]
                        Box(Modifier.size(w,h).clip(RoundedCornerShape(if (annual) 13.dp else 8.dp))
                            .background(Color(0xFF222225)).combinedClickable(
                                onClickLabel=if (annual) "查看月份" else "定位到当天",
                                onClick={ open(day) },onLongClickLabel=if (annual) "筛选全年" else "筛选当天",
                                onLongClick={ filter(day,if (annual) 0 else 2) })) {
                            AlbumThumbnail(entry,maxOf(w,h),Modifier.fillMaxSize().then(photo(entry.id)))
                            Box(Modifier.fillMaxWidth().height(if (annual) 98.dp else 54.dp)
                                .background(Brush.verticalGradient(listOf(shade,Color.Transparent))))
                            Text(if (annual) day.yearLabel else "${day.day}日",
                                Modifier.padding(if (annual) 17.dp else 7.dp),color=Color.White,
                                fontWeight=FontWeight.Bold,fontSize=if (annual) 25.sp else 15.sp)
                        }
                    }
                    val band: @Composable (Int,Int)->Unit = { start,count ->
                        Row(horizontalArrangement=Arrangement.spacedBy(gap)) {
                            repeat(count) { tile(start+it,(full+gap)/count-gap,side) }
                        }
                    }
                    Column(verticalArrangement=Arrangement.spacedBy(gap)) {
                        when (n) {
                            1 -> tile(0,full,if (annual) full*.75f else large)
                            2 -> band(0,2)
                            4 -> { tile(0,full,large); band(1,3) }
                            else -> {
                                Row(horizontalArrangement=Arrangement.spacedBy(gap)) {
                                    Column(verticalArrangement=Arrangement.spacedBy(gap)) {
                                        tile(0,side,side); tile(1,side,side)
                                    }
                                    tile(2,large,large)
                                }
                                if (n > 3) band(3,n-3)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(if (annual) 26.dp else 3.dp))
            }
        }
    }
}

@Composable
internal fun AlbumCollections(data: GalleryState, search: Boolean, list: LazyListState,
                              padding: PaddingValues, apply: (LibraryFilter,Rect?)->Unit) {
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val keyboard = androidx.compose.ui.platform.LocalFocusManager.current
    fun find() {
        if (query.isNotBlank()) {
            keyboard.clearFocus()
            apply(LibraryFilter(query=query.trim()),null)
        }
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal=16.dp),state=list,contentPadding=padding,
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        if (search) item {
            OutlinedTextField(query,{query=it},singleLine=true,shape=pill,
                modifier=Modifier.fillMaxWidth(),placeholder={Text("日期、文件名、相簿或类型",maxLines=1)},
                colors=OutlinedTextFieldDefaults.colors(focusedTextColor=Color.White,unfocusedTextColor=Color.White,
                    unfocusedPlaceholderColor=Color.LightGray,focusedPlaceholderColor=Color.LightGray),
                trailingIcon={TextButton(onClick={find()}) { Text("搜索",color=ChengyingUi.Accent) }},
                keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(imeAction=androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions=androidx.compose.foundation.text.KeyboardActions(onSearch={find()}))
        }
        val types = data.groups.filterNot { it.folder }
        val albums = data.groups.filter { it.folder }
        fun LazyListScope.covers(title:String, groups:List<CollectionGroup>) {
            if (groups.isEmpty()) return
            item { Text(title,color=Color.White,fontSize=21.sp,fontWeight=FontWeight.Bold) }
            item {
                LazyRow(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    items(groups,key={it.name}) { g ->
                        val cover = remember { CardLocation() }
                        Box(Modifier.size(134.dp,158.dp).onGloballyPositioned { cover.coords=it }.clip(RoundedCornerShape(21.dp))
                            .background(light).clickable {
                                apply(if (g.folder) LibraryFilter(folder=g.name) else LibraryFilter(category=g.name),cover.rect())
                            }) {
                            AlbumThumbnail(g.cover,158.dp,Modifier.fillMaxSize())
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(.86f)))))
                            Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                                Icon(if (g.folder) Icons.Rounded.Folder else Icons.Rounded.Collections,null,tint=Color.White)
                                Text(g.name,color=Color.White,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                                Text("${g.size} 项",color=Color.White,fontSize=12.sp)
                            }
                        }
                    }
                }
            }
        }
        covers("常用",types.take(4))
        covers("相簿",albums)
        if (types.size>4) item { Text("媒体类型",color=Color.White,fontSize=21.sp,fontWeight=FontWeight.Bold) }
        items(types.drop(4).chunked(2)) { pair ->
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                pair.forEach { g ->
                    val cover = remember { CardLocation() }
                    Row(Modifier.weight(1f).onGloballyPositioned { cover.coords=it }.clip(pill).background(Color.White.copy(.10f))
                        .clickable { apply(LibraryFilter(category=g.name),cover.rect()) }.padding(12.dp),
                        horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                        Text(g.name,Modifier.weight(1f),color=Color.White,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(g.size.toString(),color=Color.LightGray,fontSize=12.sp)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

internal class CardLocation {
    var coords:LayoutCoordinates? = null
    fun rect():Rect? = coords?.takeIf { it.isAttached }?.let { Rect(it.positionInRoot(),it.size.toSize()) }
}

@Composable
private fun DockStrip(selected: Int, choose: (Int)->Unit, modifier: Modifier, inset:Dp,
                      content: @Composable RowScope.()->Unit) {
    val latest by rememberUpdatedState(choose)
    val current by rememberUpdatedState(selected)
    val reduce = rememberReduceMotion()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()
    var position by remember { mutableFloatStateOf(selected.toFloat()) }
    val focused = LocalWindowInfo.current.isWindowFocused
    var optical by remember { mutableStateOf(false) }
    val motion = remember { mutableStateOf<Job?>(null) }

    // One displayed position for taps, drags, cancellation and programmatic
    // changes. Never reveal a second animation still sitting at the old tab.
    fun settle(target:Int) {
        motion.value?.cancel()
        val plan = dockSettle(position,target,reduce)
        if (plan.duration==0) position=target.toFloat()
        else motion.value=scope.launch {
            animate(plan.from,plan.to.toFloat(),animationSpec=tween(plan.duration,easing=LinearOutSlowInEasing)) { value,_ ->
                position=value
            }
        }
    }
    LaunchedEffect(selected,reduce) { if (!optical) settle(selected) }
    Row(modifier.albumDockLens(inset,active={ optical }) { position }
        .liquidGlass(pill,refractBackdrop=false)
        .background(Color.Black.copy(.52f),pill).padding(inset)
        .drawBehind {
            // Selection is always below the real text and icons, even during
            // tap animations and the last few pixels of drag alignment.
            val w=size.width/3f
            val left=w*(if (rtl) 2f-position else position)
            val offset=Offset(left,0f)
            val bounds=Size(w,size.height)
            val radius=CornerRadius(bounds.minDimension/2f)
            drawRoundRect(Color.White.copy(.15f),offset,bounds,radius)
            drawRoundRect(Color.White.copy(.32f),offset,bounds,radius,style=Stroke(.8.dp.toPx()))
        }
        .pointerInput(rtl,reduce,focused) {
            if (!focused) return@pointerInput
            val slop=viewConfiguration.touchSlop
            val holdMillis=viewConfiguration.longPressTimeoutMillis
            awaitEachGesture {
                val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
                if (down.isConsumed) return@awaitEachGesture
                val touch=DockTouch(down.position.x,down.position.y,slop)
                var finger=down.position
                // Observe before the child clickable. Leave ordinary taps alone.
                val early=withTimeoutOrNull(holdMillis) {
                    while (touch.waiting) {
                        val event=awaitPointerEvent(PointerEventPass.Initial)
                        val c=event.changes.singleOrNull()
                        if (c==null || c.id!=down.id || c.isConsumed || !c.pressed) {
                            if (c==null) event.changes.forEach { it.consume() }
                            return@withTimeoutOrNull true
                        }
                        finger=c.position
                        touch.move(finger.x,finger.y)
                        if (!touch.waiting) c.consume()
                    }
                    true
                }
                if (early==null) touch.hold()
                if (!touch.refracts) return@awaitEachGesture
                motion.value?.cancel()
                optical=true
                val width=size.width
                position=if (touch.dragging) dockPosition(finger.x,width,rtl)
                    else (dockPosition(finger.x,width,rtl)+.5f).toInt().toFloat()
                var cancelled=true
                val margin=44.dp.toPx()
                try {
                    while (true) {
                        val event=awaitPointerEvent(PointerEventPass.Initial)
                        val c=event.changes.singleOrNull()
                        if (c==null || c.id!=down.id || c.isConsumed) {
                            event.changes.forEach { it.consume() }
                            break
                        }
                        c.consume()
                        if (!c.pressed) {
                            cancelled=c.position.x !in -margin..(width+margin) ||
                                c.position.y !in -margin..(size.height+margin)
                            break
                        }
                        touch.move(c.position.x,c.position.y)
                        if (touch.dragging) position=dockPosition(c.position.x,width,rtl)
                    }
                } finally {
                    val target=touch.end(position,current,cancelled)
                    optical=false
                    if (target==current) settle(current) else latest(target)
                }
            }
        },content=content)
}
