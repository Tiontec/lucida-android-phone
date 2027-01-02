package com.littlekenzy.lumencam.camera.util

import android.hardware.camera2.CameraMetadata
import org.junit.Assert.*
import org.junit.Test

class ActionResponseTest {
    @Test fun sensorWarmupAndLensHandoffAreNotPermanentRejections() {
        val action = ActionResponse()
        repeat(40) { assertFalse(action.observe(null)) }
        repeat(10) {
            repeat(12) { assertFalse(action.observe(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)) }
            assertFalse(action.observe(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON))
        }
        assertFalse(action.rejected)
    }

    @Test fun sustainedOffNotifiesOnceWithoutRearmingOnTheNextFrame() {
        val action = ActionResponse()
        repeat(17) { assertFalse(action.observe(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)) }
        assertTrue(action.observe(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF))
        assertTrue(action.rejected)
        assertFalse(action.observe(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON))
        assertTrue(action.rejected)
        assertFalse(ActionResponse().rejected)
    }
}
