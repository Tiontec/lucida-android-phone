package com.littlekenzy.lumencam.ui.gallery

import com.littlekenzy.lumencam.domain.model.MediaItem
import com.littlekenzy.lumencam.domain.model.MediaType
import org.junit.Assert.*
import org.junit.Test
import java.util.GregorianCalendar

class GalleryParityTest {
    private fun photo(id: Long, date: Long) =
        MediaItem(id,"content://example/$id",MediaType.PHOTO,"IMG_$id.jpg","image/jpeg",date,320,480)

    @Test fun cameraSourceExcludesImportsAndEdits() {
        val shot = photo(1,1).copy(displayName="LUMEN_20261220_110012_123.jpg",inAppAlbum=true)
        val live = shot.copy(id=2,displayName="LUMEN_20261220_110012_123_MP.jpg")
        val index = GalleryIndex(listOf(shot, live, shot.copy(id=3,inAppAlbum=false),
            shot.copy(id=4,displayName="LUMEN_EDIT_20261220_110012_123.jpg"),
            shot.copy(id=5,displayName="IMPORT_20261220_110012_123.jpg")))
        assertEquals(listOf(shot,live),index.filter(LibraryFilter(category="由澄影拍摄")))
        assertEquals(5,index.filter(LibraryFilter()).size)
    }

    @Test fun movedAndLegacyPhotosRequireCaptureFilename() {
        val original=photo(11,100).copy(displayName="LUMEN_20261221_010203_123.jpg",ownedByCamera=true)
        val legacy=original.copy(id=12,ownedByCamera=false,albumName="澄影")
        val edit=original.copy(id=13,displayName="LUMEN_EDIT_20261221_010203_123.jpg")
        assertEquals(listOf(original,legacy),GalleryIndex(listOf(original,legacy,edit)).filter(LibraryFilter(category="由澄影拍摄")))
    }

    @Test fun nightCurveKeepsHighlightsAndLiftsDarkDetail() {
        val night=com.littlekenzy.lumencam.domain.model.ToneCurve.balancedNight(.12f,.03f)
        val day=com.littlekenzy.lumencam.domain.model.ToneCurve.balancedNight(.73f,.4f)
        val master=com.littlekenzy.lumencam.domain.model.CurveChannel.MASTER
        assertTrue(night.evaluate(master,.13f) > day.evaluate(master,.13f))
        assertTrue(day.evaluate(master,.8f) < .8f)
        assertTrue((0..99).all { night.evaluate(master,it/100f) <= night.evaluate(master,(it+1)/100f) })
    }

    @Test fun sparseYearsAndLongMonthsKeepOriginalPositions() {
        for (count in 1..31) {
            val photos = (count downTo 1).map { photo(it.toLong(),GregorianCalendar(2026,0,it).timeInMillis) }
            val sample = photos + photo(100,photos.last().dateTakenMs) +
                photo(101,photos.last().dateTakenMs-1) + photo(102,0)
            val index = GalleryIndex(sample)
            val timeline = index.timeline
            assertEquals(listOf(2025,2026),timeline.years.map { it.covers.single().year })
            assertEquals(2,timeline.months.count { it.heading })
            assertTrue(timeline.months.all { it.covers.size in 1..6 })
            assertEquals((1..count).toList(),timeline.months.drop(1).flatMap { it.covers }.map { it.day })
            assertEquals(count-1,timeline.months[1].covers.first().position)
            assertEquals(2,index.filter(LibraryFilter(date=20260101)).size)
            assertEquals(count+1,index.filter(LibraryFilter(date=20260101,precision=1)).size)
            assertEquals(1,index.filter(LibraryFilter(category="日期未知")).size)
            assertEquals(0,timeline.rowFor(0,20251231))
            assertEquals(timeline.months.lastIndex,timeline.rowFor(1,20260100+count))
        }
    }

    @Test fun boundedLibrariesAndRefresh() {
        val all = (1L..13005L).map { photo(it,it*86400000L).copy(albumName="相机",isRaw=it%2==0L) }
        val a = GalleryIndex(all)
        assertEquals(13005,a.timeline.dates.size)
        assertEquals(13005,a.filter(LibraryFilter(folder="相机")).size)
        assertEquals(6502,a.filter(LibraryFilter(query="raw")).size)
        val limited = GalleryIndex(listOf(all.last().copy(inAppAlbum=true,favorite=true)))
        assertEquals(1,limited.filter(LibraryFilter(category="个人收藏")).size)
        assertEquals(1,limited.filter(LibraryFilter(category="澄影相册")).size)
        assertTrue(limited.filter(LibraryFilter(query="IMG_1.jpg")).isEmpty())
        assertTrue(GalleryIndex(emptyList()).groups.isEmpty())
        assertTrue(GalleryIndex(emptyList()).timeline.years.isEmpty())
    }

    @Test fun livePreviewAndDensity() {
        assertEquals(1000L..1999L,liveWindow(3000,null))
        assertEquals(750L..1749L,liveWindow(3000,1250))
        assertEquals(0L..599L,liveWindow(600,520))
        assertEquals(2000L..2999L,liveWindow(3000,2950))
        assertTrue(liveWindow(0,null).isEmpty())
        assertEquals(4,galleryColumns(4,3.48f))
        assertEquals(1,galleryColumns(2,1f))
        assertEquals(24,galleryColumns(16,29f))
    }
}
