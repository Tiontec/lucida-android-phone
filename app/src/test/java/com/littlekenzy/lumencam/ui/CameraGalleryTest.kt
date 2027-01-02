package com.littlekenzy.lumencam.ui

import com.littlekenzy.lumencam.domain.model.*
import com.littlekenzy.lumencam.ui.camera.supportsFrameRate
import com.littlekenzy.lumencam.ui.camera.CameraUiState
import com.littlekenzy.lumencam.ui.camera.zoomSlot
import com.littlekenzy.lumencam.ui.camera.actionModeRequested
import com.littlekenzy.lumencam.ui.camera.matchesStream
import com.littlekenzy.lumencam.ui.camera.useGyroForVideo
import com.littlekenzy.lumencam.domain.camera.RecordingState
import com.littlekenzy.lumencam.domain.camera.CameraSessionState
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

    @Test fun markerTracksUltraWideHandoffWithoutAFullSlotJump() {
        for (minimum in listOf(.5f, .6f)) {
            val stops = ZoomArc.stops(minimum, 100f)
            assertEquals(1f, zoomSlot(stops, 1f), .0001f)
            assertEquals(0f, zoomSlot(stops, minimum), .0001f)
            assertTrue(zoomSlot(stops, .99f) > .97f)
            var previous = 1f
            for (step in 1..100) {
                val next = zoomSlot(stops, 1f - (1f - minimum) * step / 100f)
                assertTrue(next <= previous && previous - next < .02f)
                previous = next
            }
        }
    }

    @Test fun zoomWithinLogicalCameraKeepsBoundVideoStream() {
        val lens = CameraLens("main", "0", LensFacing.BACK, LensKind.WIDE, "1")
        val base = SessionConfig(
            lens, CaptureMode.VIDEO, AspectRatioMode.RATIO_16_9, QualityProfile.forTier(DeviceTier.HIGH),
            FlashMode.OFF, false, StabilizationMode.STANDARD, 60, VideoResolution.FHD,
        )
        val ultra = CameraLens("wide", "0", LensFacing.BACK, LensKind.ULTRA_WIDE, "0.5", .5f)
        for (step in 50..100) {
            assertTrue(base.matchesStream(base.copy(lens = ultra.copy(zoomRatio = step / 100f))))
        }
        assertTrue(base.matchesStream(base.copy(flash = FlashMode.TORCH)))
        assertFalse(base.matchesStream(base.copy(lens = ultra.copy(cameraId = "2"))))
        assertFalse(base.matchesStream(base.copy(targetFps = 30)))
        assertFalse(base.matchesStream(base.copy(actionMode = true)))
        assertFalse(base.matchesStream(base.copy(videoRange = VideoRange.DOLBY_VISION)))
    }

    @Test fun motionOverrideOnlyInRegularVideoAndNoDoubleCorrection() {
        val requested = CameraUiState(actionRequested = true)
        for (mode in CaptureMode.entries) {
            assertEquals(mode == CaptureMode.VIDEO, requested.copy(mode = mode).actionModeRequested())
        }
        for (range in VideoRange.entries) {
            assertEquals(range == VideoRange.SDR,
                useGyroForVideo(CaptureMode.VIDEO, range, StabilizationMode.STANDARD, true, false))
            assertFalse(useGyroForVideo(CaptureMode.VIDEO, range, StabilizationMode.GYRO_EIS, true, true))
        }
        assertFalse(useGyroForVideo(CaptureMode.SLOW_MOTION, VideoRange.SDR, StabilizationMode.STANDARD, true, false))
        assertTrue(useGyroForVideo(CaptureMode.SLOW_MOTION, VideoRange.SDR, StabilizationMode.GYRO_EIS, false, false))
    }

    @Test fun stopAlwaysAvailableWhileStartingPausedOrPreviewRecovering() {
        val opening = CameraUiState(mode = CaptureMode.VIDEO, session = CameraSessionState.Opening)
        assertFalse(opening.shutterEnabled)
        val pending = opening.copy(recordingPending = true)
        assertTrue(pending.canStopVideo && pending.shutterEnabled)
        val recording = opening.copy(recording = RecordingState.Recording(123L))
        assertTrue(recording.canStopVideo && recording.shutterEnabled)
        val paused = recording.copy(recording = RecordingState.Recording(123L, paused = true))
        assertTrue(paused.canStopVideo && paused.shutterEnabled)
        val saving = paused.copy(videoFinishing = true,
            session = CameraSessionState.Ready("0", CameraBackend.CAMERA2))
        assertTrue(saving.videoBusy)
        assertFalse(saving.canStopVideo || saving.shutterEnabled)
        assertTrue(saving.copy(videoFinishing = false, recording = RecordingState.Idle).shutterEnabled)
    }
}
