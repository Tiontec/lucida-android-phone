package com.littlekenzy.lumencam.domain

import com.littlekenzy.lumencam.domain.camera.Ace5Preview
import com.littlekenzy.lumencam.domain.model.CaptureMode
import com.littlekenzy.lumencam.domain.model.LensFacing
import org.junit.Assert.*
import org.junit.Test

class Ace5ZoomPreviewTest {
    private val low = 640 to 360

    @Test fun limitedToProRearZoomOnAce5() {
        fun affected(model: String = "PKG110", mode: CaptureMode = CaptureMode.PRO,
                     facing: LensFacing = LensFacing.BACK, min: Float = .6f) =
            Ace5Preview.applies(model, mode, facing, min)
        assertTrue(affected())
        assertTrue(affected("OnePlus PKG110"))
        assertTrue(affected("OnePlus Ace 5"))
        assertFalse(affected("PKG111"))
        assertFalse(affected(mode = CaptureMode.VIDEO))
        assertFalse(affected(facing = LensFacing.FRONT))
        assertFalse(affected(min = 1f))
    }

    @Test fun sensorStreamBeforeLow16by9AndKeepFallback() {
        val sizes = listOf(low, 1440 to 1080, 960 to 720, 960 to 720, 640 to 480, 4000 to 3000)
        assertEquals(listOf(960 to 720, 1440 to 1080, low), Ace5Preview.candidates(low,sizes,960))
        assertEquals(listOf(1440 to 1080, 960 to 720, low), Ace5Preview.candidates(low,sizes,1920))
        assertEquals(listOf(1280 to 720,low), Ace5Preview.candidates(low,listOf(low,1280 to 720),960))
        assertEquals(listOf(low), Ace5Preview.candidates(low,listOf(low),1920))
        for (normal in listOf(1920 to 1080, 1280 to 720, 640 to 480)) {
            assertEquals(listOf(normal), Ace5Preview.candidates(normal,sizes,1920))
        }
    }

    @Test fun validTextureCropSurvivesUnchanged() {
        val m = FloatArray(16)
        m[0] = .9f; m[5] = -.8f; m[12] = .05f; m[13] = .9f
        val original = m.copyOf()
        Ace5Preview.boundTexture(m)
        assertArrayEquals(original,m,0f)
    }

    @Test fun invalidFlipCannotRepeatTheEdgeAfterRotation() {
        for (end in listOf(.72f,.83f,1f,1.18f)) {
            val m = FloatArray(16)
            m[0] = 1.08f; m[5] = -1f; m[12] = -.04f; m[13] = end
            Ace5Preview.boundTexture(m)
            val columns = (0 until 360).map { i ->
                val y = m[13] + m[5] * ((i+.5f)/360f)
                assertTrue(y in 0f..1f)
                (y * 360).toInt()
            }
            assertEquals(360,columns.distinct().size)
            assertEquals(1f,m[0],0f)
            assertEquals(0f,m[12],0f)
        }
    }
}
