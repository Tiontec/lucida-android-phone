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

    @Test fun pageEntersFromTheSideOfItsTab() {
        for (rtl in listOf(false, true)) {
            val right = if (rtl) -1 else 1
            for (period in 0..2) {
                for (other in 0..2) assertEquals(0, albumSlideDirection(period, other, rtl))
                for (tab in 3..4) {
                    assertEquals(right, albumSlideDirection(period, tab, rtl))
                    assertEquals(-right, albumSlideDirection(tab, period, rtl))
                }
            }
            assertEquals(right, albumSlideDirection(3, 4, rtl))
            assertEquals(-right, albumSlideDirection(4, 3, rtl))
        }
    }

    @Test fun selectedSegmentHasNoLensAtRestOrOnTap() {
        val tap=DockTouch(20f,15f,8f)
        assertFalse(tap.lensActive)
        tap.move(23f,13f)
        assertTrue(tap.waiting)
        assertFalse(tap.lensActive)
        assertEquals(0,tap.end(1f,0,false))
        tap.hold()
        assertFalse(tap.lensActive)
        val vertical=DockTouch(20f,15f,8f)
        vertical.move(24f,30f)
        vertical.hold()
        assertFalse(vertical.lensActive)
    }

    @Test fun holdPreviewsWithoutCommitAndDragReleasesImmediately() {
        for (current in 0..2) for (target in 0..2) {
            val held=DockTouch(10f,8f,8f)
            held.hold()
            assertTrue(held.lensActive)
            held.move(14f,10f)
            assertFalse(held.dragging)
            assertEquals(current,held.end(target.toFloat(),current,false))
            assertFalse(held.lensActive)
            for (afterHold in listOf(true,false)) for (cancel in listOf(false,true)) {
                val drag=DockTouch(12f,12f,8f)
                if (afterHold) drag.hold()
                drag.move(48f,10f)
                assertTrue(drag.lensActive && drag.dragging)
                val result=drag.end(target.toFloat(),current,cancel)
                assertEquals(if (cancel) current else target,result)
                assertFalse(drag.lensActive)
                drag.hold()
                drag.move(11f,12f)
                assertFalse(drag.lensActive)
            }
        }
    }

    @Test fun bothRowsDropTheLensBeforeRealigningOnReleaseOrCancel() {
        for (width in listOf(184,248)) for (rtl in listOf(false,true)) {
            val x = width * .61f
            for (cancel in listOf(false,true)) {
                val drag = DockTouch(0f,10f,8f)
                drag.move(x,10f)
                assertTrue(drag.lensActive)
                val position = dockPosition(x,width,rtl)
                val target = drag.end(position,0,cancel)
                assertFalse(drag.lensActive)
                assertEquals(if (cancel) 0 else 1,target)
                assertTrue(dockSettle(position,target,false).duration > 0)
                drag.move(width.toFloat(),10f)
                assertFalse(drag.lensActive)
            }
        }
    }

    @Test fun albumDockCommitsFromFingerWithoutReplayingOldSelection() {
        for (width in listOf(184,248,553,744)) {
            for (rtl in listOf(false,true)) {
                for (i in 0..2) {
                    val center=((if (rtl) 2-i else i)+.5f)*width/3f
                    val x=dockPosition(center,width,rtl)
                    assertEquals(i.toFloat(),x,.0001f)
                    assertEquals(0,dockSettle(x,i,false).duration)
                }
                for (x in -60..(width+60)) {
                    val position=dockPosition(x.toFloat(),width,rtl)
                    val snap=dockSettle(position,(position+.5f).toInt(),false)
                    assertEquals(position,snap.from,0f)
                    assertTrue(kotlin.math.abs(snap.from-snap.to)<=.5f)
                    assertEquals(0,dockSettle(position,2,true).duration)
                }
            }
        }
        assertTrue(dockSettle(0f,2,false).duration>dockSettle(1.9f,2,false).duration)
    }

    @Test fun cardStartsAtScrolledCoverAndReturnsAlongSameBounds() {
        for (x in listOf(-8f,174f,332f)) {
            val card=AlbumCardOrigin(x,213f,134f,158f,390f,844f,21f)
            val start=card.frame(0f)
            assertEquals(x,start.dx+195f,.001f)
            assertEquals(213f,start.dy+422f,.001f)
            assertEquals(134f,start.width*start.scale,.001f)
            assertEquals(158f,start.height*start.scale,.001f)
            assertEquals(21f,start.radius*start.scale,.001f)
            assertEquals(1f,card.frame(1f).scale,0f)
            assertEquals(0f,card.frame(1f).dx,.001f)
            assertEquals(0f,card.frame(1f).dy,.001f)
            for (step in 1..120) {
                val previous=card.frame((step-1)/120f)
                val next=card.frame(step/120f)
                assertTrue(previous.scale < next.scale)
                assertTrue(previous.height*previous.scale < next.height*next.scale)
                assertTrue(previous.width*previous.scale < next.width*next.scale)
                assertTrue(previous.radius*previous.scale > next.radius*next.scale)
            }
        }
    }
}
