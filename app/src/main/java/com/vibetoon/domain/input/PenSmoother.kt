package com.vibetoon.domain.input

/** Independent input smoothing, upstream of stroke stabilization. No point allocations. */
class PenSmoother {
    var x = 0f
        private set
    var y = 0f
        private set
    private var rawX = 0f
    private var rawY = 0f
    private var weight = 0f

    fun begin(sx: Float, sy: Float, level: Int) {
        weight = level.coerceIn(0, 10) * .075f
        x = sx
        y = sy
        rawX = sx
        rawY = sy
    }

    fun move(sx: Float, sy: Float) {
        rawX = sx
        rawY = sy
        x = if (weight == 0f) sx else sx + (x - sx) * weight
        y = if (weight == 0f) sy else sy + (y - sy) * weight
    }

    fun finish(): Boolean {
        val pending = weight > 0f && (x != rawX || y != rawY)
        x = rawX
        y = rawY
        cancel()
        return pending
    }

    fun cancel() { weight = 0f }
}
