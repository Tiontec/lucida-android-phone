package com.littlekenzy.lumencam.domain

import com.littlekenzy.lumencam.domain.model.ZoomArc
import com.littlekenzy.lumencam.domain.model.ZoomGesture
import com.littlekenzy.lumencam.domain.model.ZoomMotion
import com.littlekenzy.lumencam.domain.model.ZoomSweep
import kotlin.math.abs
import kotlin.math.ln
import org.junit.Assert.*
import org.junit.Test

class ZoomMotionTest {
    private val marks = ZoomArc.stops(.5f, 100f).map { ln(it.toDouble()) }

    @Test fun fastSweepAndSlowFineControl() {
        assertEquals(listOf(15, 20, 25, 40, 100), ZoomSweep.targets)
        for (i in ZoomSweep.targets.indices) {
            val target = ZoomSweep.target(i).toDouble()
            val g = ZoomGesture(1.0, .5, 100.0, marks, 390.0, 0.0, target)
            var z = 1.0
            for (n in 1..24) z = g.move(390 * .347 / 24, n / 120.0)
            assertEquals(target, z, 1e-6)
            val slow = ZoomGesture(1.0, .5, 100.0, marks, 390.0, 0.0, target)
            assertEquals(kotlin.math.exp(.02 / .31), slow.move(7.8, .1), 1e-9)
        }
        for (width in listOf(320.0, 390.0, 430.0)) {
            val arc = ZoomArc(width, 140.0)
            val g = ZoomGesture(1.0, .5, 100.0, marks, width, 0.0, ZoomSweep.target(ZoomSweep.DEFAULT).toDouble())
            var x = width * .70 - 6.0
            for (n in 1..24) {
                val next = x - (width * .40 - 6) / 24
                g.move(arc.travel(x, 110.0, next, 110.0), n / 120.0)
                x = next
            }
            assertEquals(100.0, g.released(.2, false), 1e-6)
        }
    }


    @Test fun tapMatchesIosAndNeverOvershoots() {
        for (hz in listOf(24, 30, 60, 90, 120)) {
            for ((start, end) in listOf(.5 to 3.0, 3.0 to .5, 1.0 to 2.0, .5 to 100.0, 100.0 to .5)) {
                val m = ZoomMotion(.5, 100.0, start)
                m.tap(end)
                assertEquals(start, m.camera, 0.0)
                assertEquals(end, m.selection, 0.0)
                var first = 0
                var last = 0
                for (i in 1..3 * hz) {
                    val prev = m.camera
                    m.advance(1.0 / hz)
                    assertTrue((m.camera - prev) * (end - start) >= 0)
                    assertTrue(abs(ln(m.camera / prev)) <= 10.5 / hz + 1e-8)
                    val progress = (m.camera - start) / (end - start)
                    assertTrue(progress in 0.0..1.0)
                    if (first == 0 && progress >= .1) first = i
                    if (last == 0 && progress >= .9) last = i
                }
                assertFalse(m.moving)
                assertEquals(end, m.camera, 0.0)
                if (start < 10 && end < 10) {
                    assertEquals(if (end > start) 336.0 else 280.0, (last - first) * 1000.0 / hz, 1000.0 / hz + 5)
                    if (hz == 60) assertEquals(if (end > start) 20 else 17, last - first)
                }
            }
        }
    }

    @Test fun fastRetargetReversalAndIrregularFrames() {
        val m = ZoomMotion(.5, 30.0, 1.0)
        m.tap(9.0)
        repeat(8) { m.advance(1.0 / 60) }
        val mid = m.camera
        m.tap(.5)
        assertEquals(mid, m.camera, 0.0)
        m.advance(1.0 / 60)
        assertTrue(m.camera < mid)
        repeat(500) {
            m.follow(if (it % 3 == 1) 999.0 else 0.0)
            m.advance(listOf(.011, .028, .004, .031, .150)[it % 5])
            assertTrue(m.camera in .5..30.0 && m.dial in .5..30.0)
        }
        m.tap(Double.NaN)
        m.advance(Double.NaN)
        m.tap(1.0)
        repeat(150) { m.advance(1.0 / 60) }
        assertEquals(1.0, m.camera, 0.0)
    }

    @Test fun dialLeadsCaptureAndConvergesAtBothRefreshRates() {
        val a = ZoomMotion(.5, 30.0, 1.0)
        val b = ZoomMotion(.5, 30.0, 1.0)
        for (v in listOf(2.0, 4.0, 9.0, .5, 3.0, 1.0, .55, 30.0, 5.0)) {
            a.follow(v)
            b.follow(v)
            a.advance(1.0 / 30)
            repeat(4) { b.advance(1.0 / 120) }
            if (v == 2.0) assertTrue(a.camera > 1 && a.camera < a.dial && a.dial < v)
            assertEquals(a.camera, b.camera, .001)
            assertEquals(a.dial, b.dial, .001)
        }
        repeat(300) { a.advance(1.0 / 120) }
        assertFalse(a.moving)
    }

    @Test fun magneticStopsBrakeAtEdgesAndReleaseWithoutDrift() {
        val g = ZoomGesture(1.0, .5, 100.0, marks, 390.0, 0.0)
        assertTrue(g.move(2.0, .06) < 1.02)
        assertEquals(1.0, g.released(.15, false), 0.0)
        g.move(400.0, .2)
        assertTrue(g.edgeOffset > 0)
        val v = g.move(-24.0, .23)
        assertTrue(v < 100.0 && g.edgeOffset == 0.0)
        assertEquals(g.released(.23, true), g.released(.4, false), .00001)
        assertTrue(g.released(.23, false) < g.released(.4, false))
    }

    @Test fun dialGeometryScalesWithScreen() {
        for (w in listOf(320.0, 390.0, 640.0)) {
            val arc = ZoomArc(w, 140.0)
            val left = arc.travel(w / 2, 118.0, w / 2 - 10, 118.0)
            assertTrue(left in 9.5..10.0)
            assertEquals(-left, arc.travel(w / 2, 118.0, w / 2 + 10, 118.0), 1e-9)
        }
        assertEquals(listOf(.6f, 1f, 2f, 3f, 4.7f), ZoomArc.stops(.6f, 4.7f))
        assertEquals(listOf(1f), ZoomArc.stops(1f, 1f))
    }
}
