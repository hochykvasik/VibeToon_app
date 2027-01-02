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
        if (weight == 0f) { x = sx; y = sy; return }
        x = sx + (x - sx) * weight
        y = sy + (y - sy) * weight
        // Спринт-фикс 1.3: догоняние - сглаженная точка не отстаёт от пера дальше MAX_TRAIL_PX,
        // быстрый мазок не тянется шлейфом позади наконечника (раньше экспонента отставала без предела).
        val dx = rawX - x; val dy = rawY - y
        val d2 = dx * dx + dy * dy
        if (d2 > MAX_TRAIL_PX * MAX_TRAIL_PX) {
            val k = MAX_TRAIL_PX / kotlin.math.sqrt(d2)
            x = rawX - dx * k; y = rawY - dy * k
        }
    }

    fun finish(): Boolean {
        val pending = weight > 0f && (x != rawX || y != rawY)
        x = rawX
        y = rawY
        cancel()
        return pending
    }

    fun cancel() { weight = 0f }

    companion object {
        /** Предел отставания сглаженной точки от сырого пера, экранные px (спринт-фикс 1.3). */
        const val MAX_TRAIL_PX = 48f
    }
}
