package com.littlekenzy.lumencam.ui.gallery

import com.littlekenzy.lumencam.domain.model.MediaItem
import com.littlekenzy.lumencam.domain.model.MediaType
import java.util.Calendar

internal data class DayCover(val date: Int, val position: Int) {
    val year get() = date / 10000
    val month get() = date / 100 % 100
    val day get() = date % 100
    val yearLabel get() = "${year}年"
    val monthLabel get() = "${yearLabel}${month}月"
    val label get() = "${monthLabel}${day}日"
}

internal data class PeriodRow(val covers: List<DayCover>, val heading: Boolean = false)

internal data class Timeline(
    val years: List<PeriodRow> = emptyList(),
    val months: List<PeriodRow> = emptyList(),
    val dates: Map<Long, Int> = emptyMap(),
) {
    fun rowFor(period: Int, date: Int): Int {
        val rows = if (period == 0) years else months
        return rows.indexOfFirst { row ->
            if (period == 0) row.covers.first().year == date / 10000
            else row.covers.any { it.date == date }
        }.takeIf { it >= 0 } ?: rows.lastIndex.coerceAtLeast(0)
    }
}

internal data class CollectionGroup(val name: String, val cover: MediaItem, val size: Int, val folder: Boolean)
internal data class LibraryFilter(
    val category: String = "", val folder: String = "", val query: String = "",
    val date: Int = 0, val precision: Int = 2,
) {
    val title: String get() = when {
        date != 0 -> DayCover(date,0).let { when (precision) { 0 -> it.yearLabel; 1 -> it.monthLabel; else -> it.label } }
        else -> category.ifBlank { folder.ifBlank { query } }
    }
}

private val captureFolders = setOf("液态相机","澄影","Lucida")
private val capturedName = Regex("""^LUMEN_(?:VID_)?[0-9]{8}_[0-9]{6}_[0-9]{3}(?:_MP)?(?: [(][0-9]+[)])?[.][a-z0-9]+$""",RegexOption.IGNORE_CASE)

private const val WEEK = 604800000L

private fun MediaItem.belongs(group: String, now: Long): Boolean = when (group) {
    "个人收藏" -> favorite
    "最近 7 天" -> dateTakenMs in (now-WEEK)..now
    "澄影相册" -> inAppAlbum
    "由澄影拍摄" -> (ownedByCamera || inAppAlbum || albumName in captureFolders) && capturedName.matches(displayName)
    "视频" -> type == MediaType.VIDEO
    "实况照片" -> isLive
    "照片" -> type == MediaType.PHOTO && !isLive
    "RAW" -> isRaw
    "全景照片" -> type == MediaType.PHOTO && height > 0 && width.toLong() >= height * 3L
    "截屏" -> albumName.equals("Screenshots", true) || displayName.startsWith("Screenshot",true) || albumName == "截屏"
    "日期未知" -> dateTakenMs <= 0
    else -> false
}

private val categories = listOf("个人收藏","最近 7 天","澄影相册","视频","实况照片","照片","RAW","全景照片","截屏","日期未知")

internal class GalleryIndex(val all: List<MediaItem>, private val now: Long = System.currentTimeMillis(), private val cards: Map<String,*> = emptyMap<String,String>()) {
    private val dates = HashMap<Long,Int>(all.size)
    val groups: List<CollectionGroup>
    val timeline: Timeline by lazy { makeTimeline(all) }

    init {
        val calendar = Calendar.getInstance()
        val buckets = linkedMapOf<String,Pair<MediaItem,Int>>()
        val counts = IntArray(categories.size)
        val covers = arrayOfNulls<MediaItem>(categories.size)
        for (item in all) {
            if (item.dateTakenMs > 0) {
                calendar.timeInMillis = item.dateTakenMs
                dates[item.id] = calendar.get(Calendar.YEAR)*10000 +
                    (calendar.get(Calendar.MONTH)+1)*100 + calendar.get(Calendar.DAY_OF_MONTH)
            }
            categories.forEachIndexed { i, name ->
                if (item.belongs(name,now) || cards[item.displayName] == "c:$name") {
                    counts[i]++
                    if (covers[i] == null) covers[i] = item
                }
            }
            val extra = (cards[item.displayName] as? String)?.takeIf { it.startsWith("f:") }?.drop(2)
            if (extra != null && extra != item.albumName) {
                val old = buckets[extra]
                buckets[extra] = (old?.first ?: item) to ((old?.second ?: 0) + 1)
            }
            if (item.albumName.isNotBlank()) {
                val old = buckets[item.albumName]
                buckets[item.albumName] = (old?.first ?: item) to ((old?.second ?: 0) + 1)
            }
        }
        groups = categories.mapIndexedNotNull { i, name ->
            covers[i]?.let { CollectionGroup(name,it,counts[i],false) }
        } + buckets.map { (name,b) -> CollectionGroup(name,b.first,b.second,true) }
    }

    fun makeTimeline(items: List<MediaItem>): Timeline {
        val days = sortedMapOf<Int,DayCover>()
        items.forEachIndexed { i,item ->
            dates[item.id]?.let { date -> days.getOrPut(date) { DayCover(date,i) } }
        }
        val years = days.values.groupBy { it.year }.values.map { PeriodRow(listOf(it.last())) }
        val months = mutableListOf<PeriodRow>()
        days.values.groupBy { it.date / 100 }.values.forEach { month ->
            var start = 0
            while (start < month.size) {
                val end = if (month.size-start == 7) start+4 else minOf(month.size,start+6)
                months.add(PeriodRow(month.subList(start,end), start == 0))
                start = end
            }
        }
        return Timeline(years,months,dates)
    }

    fun filter(f: LibraryFilter): List<MediaItem> {
        if (f == LibraryFilter()) return all
        val names = if (f.query.isNotBlank()) categories.filter { it.contains(f.query,true) } else emptyList()
        val divisor = when(f.precision) { 0 -> 10000; 1 -> 100; else -> 1 }
        return all.filter { item ->
            val stamp = dates[item.id] ?: 0
            (f.folder.isEmpty() || f.folder == item.albumName || cards[item.displayName] == "f:${f.folder}") &&
                (f.category.isEmpty() || item.belongs(f.category,now) || cards[item.displayName] == "c:${f.category}") &&
                (f.date == 0 || f.date/divisor == stamp/divisor) &&
                (f.query.isBlank() || item.displayName.contains(f.query,true) ||
                    item.albumName.contains(f.query,true) || names.any { item.belongs(it,now) } ||
                    (stamp != 0 && (DayCover(stamp,0).label.contains(f.query) ||
                        stamp.toString().contains(f.query.replace("-","").replace("/","")))))
        }
    }
}

/** A one-second muted preview straddles the shutter marker or the clip midpoint. */
internal fun liveWindow(durationMs: Long, markerMs: Long?): LongRange {
    if (durationMs <= 0) return LongRange.EMPTY
    val length = minOf(1000L,durationMs)
    val center = markerMs?.takeIf { it in 0..durationMs } ?: durationMs/2
    val start = (center - length/2).coerceIn(0,durationMs-length)
    return start until start+length
}
