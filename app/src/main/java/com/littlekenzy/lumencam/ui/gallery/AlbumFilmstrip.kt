package com.littlekenzy.lumencam.ui.gallery

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.littlekenzy.lumencam.domain.model.MediaItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** The list owns movement until native deceleration finishes. Only then move the full pager. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AlbumFilmstrip(
    entries: List<MediaItem>, current: Int, modifier: Modifier,
    preview: (Int)->Unit, settle: (Int)->Unit,
) {
    val strip = rememberLazyListState(initialFirstVisibleItemIndex=current)
    val show by rememberUpdatedState(preview)
    val end by rememberUpdatedState(settle)
    val center by remember(strip) {
        derivedStateOf {
            val layout = strip.layoutInfo
            val mid = (layout.viewportStartOffset+layout.viewportEndOffset)/2
            layout.visibleItemsInfo.minByOrNull { abs(it.offset+it.size/2-mid) }?.index
        }
    }
    LaunchedEffect(strip, entries) {
        var sliding = false
        snapshotFlow { strip.isScrollInProgress to center }.collect { (moving,i) ->
            if (i != null && i in entries.indices) {
                if (moving) { sliding = true; show(i) }
                else if (sliding) { sliding = false; end(i) }
            }
        }
    }
    LaunchedEffect(current,entries) {
        if (!strip.isScrollInProgress && current in entries.indices) strip.scrollToItem(current)
    }
    val selected = if (strip.isScrollInProgress) center ?: current else current
    val date = entries.getOrNull(selected)?.dateTakenMs ?: 0
    val label = remember(date) {
        if (date <= 0L) "日期未知" else SimpleDateFormat("yyyy年M月d日  HH:mm",Locale.CHINA).format(Date(date))
    }
    Column(modifier, horizontalAlignment=Alignment.CenterHorizontally) {
        Text(label,Modifier.background(Color.Black.copy(.54f),RoundedCornerShape(10.dp)).padding(horizontal=8.dp),
            fontSize=12.sp,color=Color.White,maxLines=1)
        BoxWithConstraints(Modifier.fillMaxWidth(.88f)) {
            val step = 29.dp
            LazyRow(state=strip,modifier=Modifier.fillMaxWidth().height(46.dp),
                flingBehavior=rememberSnapFlingBehavior(lazyListState=strip),
                contentPadding=PaddingValues(horizontal=((maxWidth-step)/2).coerceAtLeast(0.dp)),
                verticalAlignment=Alignment.CenterVertically) {
                itemsIndexed(entries,key={ _,entry -> entry.id }) { index, entry ->
                    val active = index == selected
                    val shape = RoundedCornerShape(3.dp)
                    Box(Modifier.width(step).fillMaxHeight().semantics { this.selected = active }
                        .clickable { end(index) }, contentAlignment=Alignment.Center) {
                        AlbumThumbnail(entry,42.dp,Modifier.size(27.dp,if (active) 39.dp else 31.dp)
                            .clip(shape).background(Color.DarkGray)
                            .then(if (active) Modifier.border(1.5.dp,Color.White,shape) else Modifier))
                    }
                }
            }
        }
    }
}
