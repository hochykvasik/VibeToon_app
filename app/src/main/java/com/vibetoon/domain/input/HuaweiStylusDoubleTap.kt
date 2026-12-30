package com.vibetoon.domain.input

/** Conservative detector for Huawei pen body double tap. Disabled until explicitly enabled. */
class HuaweiStylusDoubleTap {
    enum class Action { NONE, UNDO, REDO, ONION }
    var enabled: Boolean = false
    var action: Action = Action.NONE
    var windowMs: Long = 280L
    var maxGapPx: Float = 48f
    private var lastUp = Long.MIN_VALUE
    private var lastX = 0f
    private var lastY = 0f
    fun reset() { lastUp = Long.MIN_VALUE }
    fun onStylusUp(timeMs: Long, x: Float, y: Float) { if (enabled) { lastUp = timeMs; lastX = x; lastY = y } }
    fun onStylusDown(timeMs: Long, x: Float, y: Float): Boolean {
        if (!enabled || action == Action.NONE || lastUp == Long.MIN_VALUE) return false
        val dt = timeMs - lastUp
        val dx = x-lastX; val dy=y-lastY
        val hit = dt in 0..windowMs && dx*dx+dy*dy <= maxGapPx*maxGapPx
        if (hit) reset()
        return hit
    }
}
