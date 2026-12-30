package com.vibetoon.domain.input

/** Allocation-free stroke stabilizer for Android pointer streams. */
class StrokeStabilizer {
    enum class Mode { OFF, EMA }
    var mode: Mode = Mode.OFF
    var strength: Float = 0f
        set(value) { field = value.coerceIn(0f, 0.92f) }
    var warmup: Int = 0
        set(value) { field = value.coerceAtLeast(0) }

    private var active = false
    private var count = 0
    private var x = 0f
    private var y = 0f
    private var lastX = 0f
    private var lastY = 0f

    fun beginPoint(px: Float, py: Float): Boolean {
        active = true
        count = 0
        x = px; y = py; lastX = px; lastY = py
        return true
    }

    /** Writes the stabilized point into [out] and returns true when a stroke is active. */
    fun point(px: Float, py: Float, out: FloatArray): Boolean {
        if (!active || out.size < 2) return false
        if (mode == Mode.OFF || strength <= 0f) {
            x = px; y = py
        } else {
            count++
            val ramp = if (warmup == 0) 1f else (count.toFloat() / (warmup + 2f)).coerceIn(0f, 1f)
            val alpha = (1f - strength * ramp).coerceIn(0.08f, 1f)
            x += (px - x) * alpha
            y += (py - y) * alpha
        }
        lastX = x; lastY = y
        out[0] = x; out[1] = y
        return true
    }

    /** Tapers the EMA tail, at most four points, without allocating. */
    fun finishPoint(out: FloatArray): Int {
        if (!active || out.size < 2) return 0
        if (mode == Mode.OFF || strength <= 0f) { active = false; return 0 }
        var emitted = 0
        var i = 0
        while (i < 4) {
            val alpha = (0.9f - i * 0.2f).coerceAtLeast(0.1f)
            val nx = x + (lastX - x) * alpha
            val ny = y + (lastY - y) * alpha
            if (kotlin.math.abs(nx - x) < 0.5f && kotlin.math.abs(ny - y) < 0.5f) break
            x = nx; y = ny; out[0] = x; out[1] = y; emitted++; i++
        }
        active = false
        return emitted
    }

    fun cancel() { active = false; count = 0 }
    fun isActive(): Boolean = active
}
