package com.littlekenzy.lumencam.domain.model

import kotlin.math.*

/**
 * Port of Lucida iOS ZoomMotion.swift (fb2b392). All calculations use doubles and seconds.
 * The label can acknowledge a tap immediately. Only [camera] goes to capture and the GPU.
 */
class ZoomMotion(lower: Double, upper: Double, initial: Double) {
    val low = max(.01, lower)
    val high = max(low, upper)
    var camera = initial.coerceIn(low, high)
        private set
    var dial = camera
        private set
    var target = camera
        private set
    private var velocity = 0.0
    private var tracking = false
    private var wideTap = false
    val selection get() = if (tracking) dial else target
    val moving get() = camera != target || dial != target

    fun tap(value: Double) {
        if (!value.isFinite()) return
        tracking = false
        target = value.coerceIn(low, high)
        wideTap = max(camera, target) <= 1.5
        dial = camera
    }

    fun follow(value: Double) {
        if (!value.isFinite()) return
        tracking = true
        target = value.coerceIn(low, high)
    }

    fun advance(seconds: Double) {
        if (seconds <= 0 || !seconds.isFinite() || !moving) return
        // After a slow sensor hand-off never try to recover a 75 ms UI stall in one
        // ultra-wide frame. Match the camera budget used on iOS, including 24 fps video.
        val dt = min(seconds, if (low < 1.0 && camera <= 1.12) 1.0 / 24 else .075)
        val steps = max(1, ceil(dt * 240).toInt())
        val h = dt / steps
        repeat(steps) {
            if (tracking) {
                dial = (target * exp(ln(dial / target) * exp(-h / .026))).coerceIn(low, high)
                if (abs(dial - target) < target * .0002) dial = target
                if (dial > camera) step(dial, 7.3, 48.0, h) else step(dial, 11.0, 35.0, h)
            } else {
                val w = if (target > camera) 10.0 else 12.0
                step(target, w, w, h)
                dial = camera
            }
        }
        if ((!tracking || dial == target) && abs(camera - target) <= target * .00065) {
            camera = target
            dial = target
            velocity = 0.0
        }
    }

    // Analytic damped response. Keep same-direction speed, brake immediately on reversal.
    private fun step(goal: Double, a: Double, b: Double, dt: Double) {
        val gap = goal - camera
        if (gap == 0.0) {
            velocity = 0.0
            return
        }
        val v = gap * (velocity / gap).coerceIn(0.0, b)
        val decay = exp(-a * dt)
        val residual: Double
        val speed: Double
        if (a == b) {
            val slope = a * gap - v
            residual = (gap + slope * dt) * decay
            speed = (v + a * slope * dt) * decay
        } else {
            val slow = (b * gap - v) * decay / (b - a)
            val fast = (v - a * gap) * exp(-b * dt) / (b - a)
            residual = slow + fast
            speed = a * slow + b * fast
        }
        val normalRate = if (tracking) 18.0 else 10.5
        // Preserve the calibrated long 0.5×↔3× taps; they only spend a few samples here.
        val t = if (low < 1.0 && (tracking || wideTap)) ((camera - 1.12) / .38).coerceIn(0.0, 1.0) else 1.0
        val rate = 3.2 + (normalRate - 3.2) * t * t * (3 - 2 * t)
        val factor = exp(rate * dt)
        val next = (goal - residual).coerceIn(min(camera, goal), max(camera, goal))
        val limited = next.coerceIn(camera / factor, camera * factor)
        velocity = if (next == limited) speed else (if (gap > 0) rate else -rate) * limited
        camera = limited.coerceIn(low, high)
    }
}

/** Screen travel is measured along the arc, positive to zoom in. Times are monotonic seconds. */
class ZoomGesture(
    zoom: Double, lower: Double, upper: Double, private val stops: List<Double>,
    width: Double, time: Double, sweep: Double = 30.0,
) {
    private val low = ln(lower)
    private val high = ln(upper)
    private val width = max(1.0, width)
    private val fastGain = ln(max(1.0, sweep)) / .347
    private var position = ln(zoom.coerceIn(lower, upper))
    private var velocity = 0.0
    private var sampleTime = time
    private val x get() = position.coerceIn(low, high)
    val edgeOffset get() = .075 * tanh((position - x) / .12)

    fun move(points: Double, time: Double): Double {
        val dt = (time - sampleTime).coerceIn(1.0 / 240.0, .1)
        sampleTime = time
        val distance = points / width
        val u = ((abs(distance) / dt - .22) / .85).coerceIn(0.0, 1.0)
        val delta = distance * (1 / .31 + (fastGain - 1 / .31) * u * u * (3 - 2 * u))
        if (delta * velocity < 0) velocity = 0.0
        velocity += (delta / dt - velocity) * (1 - exp(-dt / .035))
        if ((position < low && delta > 0) || (position > high && delta < 0)) position = x
        position = (position + delta).coerceIn(low - .18, high + .18)
        val stop = stops.firstOrNull { abs(it - x) < .04 } ?: return exp(x)
        val d = x - stop
        // A wide magnetic well around 1× causes a visible pause just as the logical
        // camera changes sensors. Keep the original snap on release and at other stops.
        val handoff = low < 0 && abs(stop) < 1e-6
        val width = if (handoff) .018 else .04
        if (abs(d) >= width) return exp(x)
        val t = abs(d) / width
        val weight = if (handoff) .35 else .75
        return exp(stop + d * (1 - weight * (1 - t) * (1 - t)))
    }

    fun released(time: Double, cancelled: Boolean): Double {
        if (cancelled) return exp(x)
        stops.firstOrNull { abs(it - x) < .04 }?.let { return exp(it) }
        val travel = if (time - sampleTime < .065) (velocity * .012).coerceIn(-.065, .065) else 0.0
        val end = (x + travel).coerceIn(low, high)
        return exp(stops.firstOrNull { abs(it - end) < .025 } ?: end)
    }
}

/** Shared by hit testing and painting. Distances in dp, angles in radians. */
class ZoomArc(val width: Double, val height: Double) {
    private val depth = max(60.0, height - 8)
    val radius = max(160.0, ((width / 2 + 8).pow(2) + depth * depth) / (2 * depth))
    val centerY = 8 + radius
    val scale = max(50.0, width * .31)
    fun position(x: Double, y: Double) = atan2(x - width / 2, centerY - y) * radius
    fun travel(x0: Double, y0: Double, x1: Double, y1: Double): Double {
        val r = hypot(x0 - width / 2, centerY - y0)
        return (position(x0, y0) - position(x1, y1)) * min(1.0, r / radius)
    }

    companion object {
        fun stops(min: Float, max: Float): List<Float> = buildList {
            add(min)
            for (z in listOf(1f, 2f, 3f, 5f, 10f, 15f, 20f, 25f, 30f, 50f, 80f, 100f)) {
                if (z > min + .001f && z <= max) add(z)
            }
            if (last() < max - .001f) add(max)
        }
    }
}
