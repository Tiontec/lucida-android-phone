package com.littlekenzy.lumencam.ui

import com.littlekenzy.lumencam.domain.model.*
import com.littlekenzy.lumencam.ui.camera.supportsFrameRate
import com.littlekenzy.lumencam.ui.gallery.pinchColumns
import org.junit.Assert.*
import org.junit.Test

class CameraGalleryTest {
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
