package com.littlekenzy.lumencam.ui

import com.littlekenzy.lumencam.domain.model.*
import com.littlekenzy.lumencam.ui.camera.supportsFrameRate
import com.littlekenzy.lumencam.ui.gallery.pinchColumns
import org.junit.Assert.*
import org.junit.Test

class CameraGalleryTest {

    @Test fun dualInsetClampsToCanvas() {
        val rect = com.littlekenzy.lumencam.ui.camera.DualLayout(2f,-3f,.9f,9).bounded()
        assertEquals(.44f,rect.scale,.001f)
        assertEquals(.56f,rect.x,.001f)
        assertEquals(-.56f,rect.y,.001f)
        assertEquals(2,rect.mode)
    }
    @Test fun groupThirteenThousandWithoutDroppingPhotos() {
        val items=(1L..13005L).map {
            MediaItem(it, "content://sample/$it", MediaType.PHOTO, "$it.jpg","image/jpeg",
                if(it==1L) 0L else if(it%2==0L) 1705000000000L else 1715000000000L,320,480)
        }
        val groups=com.littlekenzy.lumencam.ui.gallery.byMonth(items)
        assertEquals(3,groups.size)
        assertEquals(13005,groups.values.flatten().map { it.id }.distinct().size)
        assertSame(items.first(),groups.getValue("日期未知").single())
    }

    @Test fun zoomDensityAndJitter() {
        assertEquals(2,pinchColumns(4,4f/2))
        assertEquals(6,pinchColumns(4,4f/0.4f))
        assertEquals(4,pinchColumns(4,3.48f))
        assertEquals(3,pinchColumns(3,3.52f))
        assertEquals(4,pinchColumns(4,Float.NaN))
    }
    @Test fun cameraFrameRateCapabilities() {
        val caps=CameraCapabilities("0",LensFacing.BACK,HardwareLevel.FULL,90,
            supportsRaw=false,supportsManualSensor=false,supportsManualFocus=false,
            supportsManualWhiteBalance=false,supportsOis=false,supportsVideoStabilization=false,
            supports60Fps=false,supportsHighSpeed=false,maxHighSpeedFps=0,supportsDepth=false,
            supportsLogicalMultiCamera=false,hasFlash=true,aeFpsRanges=listOf(IntSpan(15,30)))
        assertFalse(supportsFrameRate(caps,24))
        assertTrue(supportsFrameRate(caps.copy(aeFpsRanges=listOf(IntSpan(24,24))),24))
        assertTrue(supportsFrameRate(caps,30))
        assertFalse(supportsFrameRate(caps,60))
        assertTrue(supportsFrameRate(caps.copy(supports60Fps=true),60))
    }
}
