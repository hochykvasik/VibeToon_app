package com.vibetoon.domain.perf

/**
 * Coalesces side effects produced by a fast timeline drag. The visual frame still follows every
 * input event. Expensive auxiliary work, such as scrub audio, is emitted at most once per window
 * and always uses the newest frame.
 */
class ScrubRequestCoalescer(private val intervalMs: Long = 45L) {
    private var lastEmitAt = Long.MIN_VALUE
    private var lastFrame = Int.MIN_VALUE

    fun offer(frame: Int, nowMs: Long): Int? {
        if (frame == lastFrame || (lastEmitAt != Long.MIN_VALUE &&
                    (nowMs < lastEmitAt || nowMs - lastEmitAt < intervalMs))) return null
        lastFrame = frame
        lastEmitAt = nowMs
        return frame
    }

    fun reset() {
        lastEmitAt = Long.MIN_VALUE
        lastFrame = Int.MIN_VALUE
    }
}
