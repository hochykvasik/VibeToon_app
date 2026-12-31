package com.vibetoon.domain.perf

/**
 * Этап 2: коалесценция визуального скраббинга. Во время быстрого перетаскивания плейхеда события касания
 * могут приходить чаще, чем дисплей успевает показать кадр (120–144 Гц): пересобирать сцену, план кальки и
 * текстуры на каждый промежуточный пиксель - значит жечь кадры на кадры, которые никто не увидит.
 * Коалесцер пропускает не больше одного применения сцены за [minIntervalMs], а самые свежие пропущенные
 * кадры держит как pending: вызывающий применяет newest сразу, как только окно истекло (или по settle).
 * Направление и величина прыжка не важны - решает только время с последнего применённого кадра.
 */
class ScrubCoalescer(private val minIntervalMs: Long = DEFAULT_MS) {
    private var lastAppliedAt = Long.MIN_VALUE
    private var pendingFrame: Int? = null

    @Synchronized fun hasPending(): Boolean = pendingFrame != null

    /**
     * true - кадр [frame] сейчас применять не надо: вызывающий должен запомнить его как pending
     * (внутри) и применить позже новейший. Кадр, равный текущему, и первый кадр после паузы не откладываются.
     */
    @Synchronized fun shouldDefer(frame: Int, nowMs: Long, currentFrame: Int): Boolean {
        if (frame == currentFrame) {
            pendingFrame = null
            return false
        }
        if (lastAppliedAt == Long.MIN_VALUE || nowMs < lastAppliedAt || nowMs - lastAppliedAt >= minIntervalMs) {
            pendingFrame = null
            return false
        }
        pendingFrame = frame
        return true
    }

    /** Сцена кадра [frame] применена в [nowMs]: окно коалесценции начинается заново. */
    @Synchronized fun markApplied(frame: Int, nowMs: Long) {
        lastAppliedAt = nowMs
        if (pendingFrame == frame) pendingFrame = null
    }

    /** Новейший отложенный кадр (один раз): null, если его нет или он уже текущий. */
    @Synchronized fun takePending(currentFrame: Int): Int? {
        val p = pendingFrame
        pendingFrame = null
        return p?.takeIf { it != currentFrame }
    }

    @Synchronized fun reset() {
        lastAppliedAt = Long.MIN_VALUE
        pendingFrame = null
    }

    companion object {
        /** Один кадр 60 Гц: на экранах 120–144 Гц промежуточные события касания сливаются в один показ. */
        const val DEFAULT_MS = 16L
    }
}
