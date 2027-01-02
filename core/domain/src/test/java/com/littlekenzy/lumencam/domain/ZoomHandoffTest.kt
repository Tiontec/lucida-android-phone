package com.littlekenzy.lumencam.domain

import com.littlekenzy.lumencam.domain.model.ZoomFrameQueue
import com.littlekenzy.lumencam.domain.model.ZoomGesture
import com.littlekenzy.lumencam.domain.model.ZoomMotion
import kotlin.math.ln
import org.junit.Assert.*
import org.junit.Test

class ZoomHandoffTest {
    @Test fun hardwareWriterNeverAddsAnExtraStepOrPlaysStaleSamples() {
        val q = ZoomFrameQueue(1f)
        assertFalse(q.offer(Float.NaN))
        assertFalse(q.offer(1f))
        assertTrue(q.offer(.97f))
        assertEquals(.97f, q.drain())
        // While a single camera write waits, intermediate samples are obsolete.
        assertTrue(q.offer(.88f))
        assertFalse(q.offer(.61f))
        assertFalse(q.offer(.83f))
        assertEquals(.83f, q.drain())
        assertNull(q.drain())
        assertTrue(q.offer(.5f))
        assertEquals(.5f, q.drain())
        assertTrue(q.offer(1f))
        assertFalse(q.offer(.5f))
        assertNull(q.drain())
        assertTrue(q.offer(1f))
        q.cancel()
        assertNull(q.drain())
    }

    @Test fun transparentAcrossTheWholeRangeAtAllDisplayRates() {
        for (hz in listOf(24, 30, 60, 90, 120)) for (low in listOf(.5, .6)) {
            val motion = ZoomMotion(low, 100.0, 1.0)
            val q = ZoomFrameQueue(1f)
            var last = 1f
            for (ratio in listOf(low, 1.0, 3.0, 10.0, 100.0, low)) {
                motion.follow(ratio)
                repeat(hz * 3) {
                    motion.advance(1.0 / hz)
                    val value = motion.camera.toFloat()
                    assertEquals(last != value, q.offer(value))
                    if (last != value) assertEquals(value, q.drain())
                    assertNull(q.drain())
                    last = value
                }
                assertEquals(ratio.toFloat(), last, 0f)
            }
        }
    }

    @Test fun originalSlowDragDetentAndWideTimingSurviveLongFrame() {
        // v1.0.0 reference, including a 217 ms display stall after three 60 Hz frames.
        val g = ZoomGesture(1.0, .5, 100.0, listOf(ln(.5), 0.0), 390.0, 0.0)
        assertEquals(.9956414166672285, g.move(-1.0, .06), 1e-9)
        assertEquals(1.0, g.released(.07, cancelled = false), 0.0)
        for (drag in listOf(false, true)) {
            val motion = ZoomMotion(.5, 100.0, 1.0)
            if (drag) motion.follow(.5) else motion.tap(.5)
            repeat(3) { motion.advance(1.0 / 60) }
            motion.advance(.217)
            assertEquals(if (drag) .7272896762166619 else .7789127001855374, motion.camera, 1e-9)
            assertEquals(if (drag) .5028383831093542 else motion.camera, motion.dial, 1e-9)
        }
    }
}
