package com.littlekenzy.lumencam.camera.util

import android.hardware.camera2.CameraMetadata
import org.junit.Assert.*
import org.junit.Test

class ActionResponseTest {
    private val preview = CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION
    private val off = CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF
    private val on = CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON

    @Test fun requiresThreePreviewResultsAndExpiresOnStreamStall() {
        val action = ActionResponse()
        assertFalse(action.confirmed(0))
        repeat(2) { action.observe(preview, now = 1) }
        assertFalse(action.confirmed(1))
        action.observe(preview, now = 2)
        assertTrue(action.confirmed(3))
        assertFalse(action.confirmed(500_000_003))
    }

    @Test fun sensorWarmupAndLensHandoffAreNotPermanentRejections() {
        val action = ActionResponse()
        repeat(10) {
            repeat(12) { assertFalse(action.observe(off)) }
            repeat(3) { assertFalse(action.observe(preview)) }
        }
        assertTrue(action.confirmed())
        assertFalse(action.rejected)
    }

    @Test fun sustainedOffOnAndMissingResultsRejectOnceWithoutRearming() {
        for (mode in listOf(null, off, on)) {
            val action = ActionResponse()
            repeat(17) { assertFalse(action.observe(mode)) }
            assertFalse(action.confirmed())
            assertTrue(action.observe(mode))
            assertTrue(action.rejected)
            repeat(3) { assertFalse(action.observe(preview)) }
            assertFalse(action.confirmed())
        }
    }

    @Test fun cleanFeedRequiresReadbackForAdvertisedControlsOnly() {
        val sensorOnly = ActionResponse(gyro = true, checkEis = false)
        val withOis = ActionResponse(gyro = true, checkOis = true)
        repeat(3) {
            sensorOnly.observe(null)
            withOis.observe(off, null)
        }
        assertTrue(sensorOnly.confirmed())
        assertFalse(withOis.confirmed())
        repeat(3) { withOis.observe(off, CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF) }
        assertTrue(withOis.confirmed())
    }

    @Test fun doNotLayerGyroOnHalOrOpticalCorrection() {
        for ((mode, ois) in listOf(on to null, preview to null, off to CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)) {
            val action = ActionResponse(gyro = true)
            repeat(3) { action.observe(off) }
            assertTrue(action.confirmed())
            action.observe(mode, ois)
            assertFalse(action.confirmed())
            repeat(17) { action.observe(mode, ois) }
            assertTrue(action.rejected)
        }
    }
}
