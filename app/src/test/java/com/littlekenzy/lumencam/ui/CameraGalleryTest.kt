package com.littlekenzy.lumencam.ui

import com.littlekenzy.lumencam.domain.model.*
import com.littlekenzy.lumencam.ui.camera.supportsFrameRate
import com.littlekenzy.lumencam.ui.camera.CameraUiState
import com.littlekenzy.lumencam.ui.camera.withBoundMinZoom
import com.littlekenzy.lumencam.ui.camera.actionModeRequested
import com.littlekenzy.lumencam.ui.camera.matchesStream
import com.littlekenzy.lumencam.ui.camera.useGyroForVideo
import com.littlekenzy.lumencam.ui.camera.canUseActionGyro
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

    @Test fun logicalZoomUsesOriginalHardwareRatioAtEveryStep() {
        for (minimum in listOf(.5f, .6f)) {
            val range = FloatSpan(minimum, 10f)
            for (step in 0..100) {
                val target = 1f - (1f - minimum) * step / 100f
                val split = ZoomMath.split(target, range, force100x = false)
                assertEquals(target, split.hardwareZoom, .000001f)
                assertEquals(1f, split.extraDigitalZoom, 0f)
            }
        }
    }

    private fun separateRearCameras(scale: Float): CameraUiState {
        val main = CameraLens("main", "0", LensFacing.BACK, LensKind.WIDE, "1", equivalentFocalMm = 26f)
        val ultra = CameraLens("ultra", "2", LensFacing.BACK, LensKind.ULTRA_WIDE, scale.toString(),
            equivalentFocalMm = 26f * scale)
        val caps = CameraCapabilities("0", LensFacing.BACK, HardwareLevel.FULL, 90,
            supportsRaw = false, supportsManualSensor = false, supportsManualFocus = true,
            supportsManualWhiteBalance = false, supportsOis = false, supportsVideoStabilization = false,
            supports60Fps = true, supportsHighSpeed = false, maxHighSpeedFps = 0, supportsDepth = false,
            supportsLogicalMultiCamera = false, hasFlash = true, zoomRange = FloatSpan(1f, 8f))
        val profile = DeviceProfile.EMPTY.copy(lenses = listOf(ultra, main),
            capabilities = mapOf("0" to caps, "2" to caps.copy(cameraId = "2")))
        return CameraUiState(profile = profile, lens = main, caps = caps,
            settings = AppSettings(force100xZoom = false))
    }

    @Test fun separateUltraUsesDisplayUnitsInPhotoProAndVideo() {
        for (scale in listOf(.5f, .6f)) {
            for (mode in listOf(CaptureMode.PHOTO, CaptureMode.PRO, CaptureMode.VIDEO)) {
                val main = separateRearCameras(scale).copy(mode = mode)
                val route = requireNotNull(main.widePair)
                assertEquals(scale, main.minZoom, .00001f)
                assertEquals(8f, main.maxZoom, 0f)
                val ultra = main.copy(lens = route.ultra, caps = main.profile!!.capabilities["2"], zoom = main.minZoom)
                assertEquals(1f, ultra.hardwareZoom, .00001f)
                assertEquals(main.minZoom, ultra.minZoom, 0f)
                assertEquals(main.maxZoom, ultra.maxZoom, 0f)
                assertEquals(100f, ultra.copy(settings = main.settings.copy(force100xZoom = true)).maxZoom, 0f)
                for (step in 0..100) {
                    val display = scale + (1f - scale) * step / 100f
                    val split = ultra.splitZoom(display)
                    assertEquals(if (display < 1f) "2" else "0", route.lensAt(display).cameraId)
                    assertEquals(if (display < 1f) display / scale else 1f, split.hardwareZoom, .00001f)
                    assertEquals(1f, split.extraDigitalZoom, 0f)
                }
            }
        }
    }

    @Test fun unavailableOrBusySeparateCameraDoesNotFakeHalfZoom() {
        val state = separateRearCameras(.5f)
        val pair = requireNotNull(state.widePair)
        val profile = requireNotNull(state.profile)
        assertEquals(1f, state.copy(unavailableUltraId = "2").minZoom, 0f)
        assertEquals(1f, state.copy(profile = profile.copy(lenses = listOf(pair.main))).minZoom, 0f)
        assertEquals(1f, state.copy(recordingPending = true).minZoom, 0f)
        val recording = state.copy(lens = pair.ultra, caps = profile.capabilities["2"],
            recording = RecordingState.Recording(100L), session = CameraSessionState.Ready("0", CameraBackend.CAMERAX))
        assertFalse(recording.ready)
        assertEquals(.5f, recording.minZoom, 0f)
        assertEquals(2f, recording.splitZoom(1f).hardwareZoom, 0f)
        assertEquals("2", recording.widePair?.lensAt(1f)?.cameraId)
        val logical = state.copy(caps = state.caps!!.copy(zoomRange = FloatSpan(.6f, 8f)))
        assertNull(logical.widePair)
        assertEquals(.6f, logical.splitZoom(.5f).hardwareZoom, 0f)
    }

    @Test fun cameraXBoundLimitIsRestoredWhenChangingBackend() {
        val ordinary = separateRearCameras(.5f)
        val main = requireNotNull(ordinary.lens)
        val caps = ordinary.caps!!.copy(zoomRange = FloatSpan(.5f, 8f))
        val logical = ordinary.copy(profile = DeviceProfile.EMPTY.copy(lenses = listOf(main),
            capabilities = mapOf("0" to caps)), caps = caps, zoom = .5f)
        val restricted = logical.withBoundMinZoom(.6f)
        assertEquals(.6f, restricted.minZoom, 0f)
        assertEquals(.6f, restricted.hardwareZoom, 0f)
        assertEquals(.5f, restricted.withBoundMinZoom(null).minZoom, 0f)
        assertSame(logical, logical.withBoundMinZoom(.5f))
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

    @Test fun motionUsesOnlyAlignedRearSdrFrames() {
        val lens = CameraLens("main", "0", LensFacing.BACK, LensKind.WIDE, "1", 1f)
        val st = CameraUiState(mode = CaptureMode.VIDEO, lens = lens)
        assertTrue(st.canUseActionGyro(VideoRange.SDR, true))
        assertFalse(st.canUseActionGyro(VideoRange.SDR, false))
        assertFalse(st.canUseActionGyro(VideoRange.HLG, true))
        assertFalse(st.canUseActionGyro(VideoRange.DOLBY_VISION, true))
        assertFalse(st.copy(lens = lens.copy(facing = LensFacing.FRONT)).canUseActionGyro(VideoRange.SDR, true))
        assertFalse(st.copy(lens = lens.copy(facing = LensFacing.EXTERNAL)).canUseActionGyro(VideoRange.SDR, true))
        assertFalse(st.copy(mode = CaptureMode.PHOTO).canUseActionGyro(VideoRange.SDR, true))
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
