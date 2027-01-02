package com.littlekenzy.lumencam.domain

import com.littlekenzy.lumencam.domain.model.ZoomFrameQueue
import com.littlekenzy.lumencam.domain.model.ZoomGesture
import com.littlekenzy.lumencam.domain.model.ZoomMotion
import kotlin.math.abs
import kotlin.math.ln
import org.junit.Assert.*
import org.junit.Test

class ZoomHandoffTest {
    @Test fun requestsArePacedAndLatestWinsDuringDelayOrReversal() {
        val q = ZoomFrameQueue(30, 1f)
        assertNull(q.offer(1f, 0))
        assertNull(q.offer(Float.NaN, 0))
        assertEquals(0L, q.offer(.97f, 0))
        assertEquals(.97f, q.drain(0))
        assertEquals(33L, q.offer(.94f, 8))
        assertNull(q.offer(.8f, 16))
        assertNull(q.offer(.69f, 24))
        assertNull(q.offer(.89f, 32))
        assertEquals(.89f, q.drain(39))
        assertEquals(72L, q.offer(.6f, 40))
        assertNull(q.offer(.5f, 48))
        // Finger is up. Finish even if many UI samples arrived during the hardware stall.
        var sent = .89f
        repeat(12) {
            val at = q.nextDeadline() ?: return@repeat
            val next = q.drain(at)!!
            assertTrue(next < sent && next >= .5f)
            assertTrue(ln(sent / next) <= 3.2 / 30 + 1e-6)
            sent = next
        }
        assertEquals(.5f, sent)
        assertNull(q.nextDeadline())
        assertNull(q.offer(.5f, 1000))
        assertEquals(1000L, q.offer(.65f, 1000))
        assertNull(q.offer(.5f, 1000))
        assertNull(q.drain(1000))
    }

    @Test fun handoffLimitsSkippedFrameJumpAndReachesBothPhysicalStops() {
        for (low in listOf(.5, .6)) for (drag in listOf(true, false)) {
            val motion = ZoomMotion(low, 100.0, 1.0)
            for (target in listOf(low, 1.0)) {
                if (drag) motion.follow(target) else motion.tap(target)
                repeat(160) { n ->
                    val before = motion.camera
                    val dt = if (n == 3 || n == 6) .140 else 1.0 / 60
                    motion.advance(dt)
                    assertTrue(abs(ln(motion.camera / before)) <= 3.2 * minOf(dt, 1.0 / 24) + 1e-8)
                    assertTrue((motion.camera - before) * (target - before) >= 0)
                }
                assertEquals(target, motion.camera, 0.0)
                assertFalse(motion.moving)
            }
        }
    }

    @Test fun dragDoesNotStickAtTheMainLensButCanStillLandExactly() {
        val g = ZoomGesture(1.0, .5, 100.0, listOf(ln(.5), 0.0), 390.0, 0.0)
        val v = g.move(-1.0, .06)
        assertTrue(v < .993)
        assertEquals(1.0, g.released(.07, cancelled = false), 0.0)
    }
}
