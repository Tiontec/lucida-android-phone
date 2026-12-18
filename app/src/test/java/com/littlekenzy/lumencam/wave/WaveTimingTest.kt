package com.littlekenzy.lumencam.wave

import org.junit.Assert.*
import org.junit.Test

class WaveTimingTest {
    @Test fun latePreviewDoesNotHoldTheControls() {
        assertTrue(WaveTiming.LAST_SAMPLE < WaveTiming.END)
        assertTrue(WaveTiming.END < WaveTiming.DEADLINE)
        assertEquals(0f, WaveTiming.progress(WaveTiming.HOLD), 0f)
        assertEquals(1f, WaveTiming.progress(WaveTiming.END), 0f)
        assertEquals(1f, WaveTiming.progress(5000), 0f)
        assertEquals(0f, WaveTiming.sampleAlpha(0.90f), 0f)
        assertTrue(WaveTiming.sampleAlpha(.55f) > .99f)
        for (ms in 0L..WaveTiming.DEADLINE) {
            assertTrue(WaveTiming.progress(ms) <= WaveTiming.progress(ms + 1))
        }
    }
}
