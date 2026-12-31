package com.vibetoon.domain.perf

import kotlin.math.abs

/**
 * Адаптивная очередь визуального скраббинга.
 *
 * Старая коалесценция выбрасывала промежуточные кадры, пришедшие чаще окна 16 мс: на быстром жесте
 * пользователь не видел каждый кадр. Эта очередь сохраняет путь от применённого кадра к новейшей цели,
 * но не превращается в длинный хвост:
 * - короткий путь (не больше [maxCatchUpFrames]) проходится по кадрам, пока измеренная стоимость шага
 *   укладывается в бюджет [MAX_STEP_COST_MS];
 * - длинный прыжок или дорогой шаг сразу применяет новейшую цель, а промежуточные кадры не копятся;
 * - новая цель всегда заменяет старую и перестраивает короткий путь от текущего кадра.
 *
 * Вызывающий код измеряет реальную стоимость `setFrame` и передаёт её в [markApplied]: именно она,
 * а не фиксированное время между событиями касания, решает, можно ли продолжать пошаговую догонялку.
 */
class ScrubCoalescer(private val maxCatchUpFrames: Int = DEFAULT_MAX_CATCH_UP) {
    private var appliedFrame: Int? = null
    private var targetFrame: Int? = null
    private val path = ArrayDeque<Int>()
    private var lastAppliedAt = Long.MIN_VALUE
    private var stepCostMs = 0f

    init {
        require(maxCatchUpFrames >= 0) { "maxCatchUpFrames must be >= 0" }
    }

    @Synchronized fun hasPending(): Boolean =
        path.isNotEmpty() || (targetFrame != null && targetFrame != appliedFrame)

    /** Новейшая цель жеста (даже если пошаговый путь ещё не дошёл до неё). */
    @Synchronized fun newest(): Int? = targetFrame

    /** EWMA стоимости применённого шага скрабба, мс; 0 - ещё не измеряли. */
    @Synchronized fun lastStepCostMs(): Float = stepCostMs

    /** Запомнить новейшую цель [frame] относительно уже применённого [currentFrame]. */
    @Synchronized fun offer(frame: Int, currentFrame: Int) {
        appliedFrame = currentFrame
        if (frame == currentFrame) {
            targetFrame = null
            path.clear()
            return
        }
        targetFrame = frame
        path.clear()
        val distance = frame - currentFrame
        if (abs(distance) <= maxCatchUpFrames) {
            val step = if (distance > 0) 1 else -1
            var f = currentFrame + step
            while (f != frame) {
                path.addLast(f)
                f += step
            }
        }
    }

    /**
     * Следующий кадр для показа: очередной промежуточный при дешёвом шаге, иначе новейшая цель.
     * Путь при переходе на цель очищается - очередь не догоняет устаревшие кадры после дорогого шага.
     */
    @Synchronized fun pollNext(currentFrame: Int): Int? {
        val target = targetFrame ?: return path.removeFirstOrNull()
        if (target == currentFrame) {
            targetFrame = null
            path.clear()
            return null
        }
        if (path.isNotEmpty() && stepCostMs <= MAX_STEP_COST_MS) {
            var next = path.removeFirst()
            while (next == currentFrame && path.isNotEmpty()) next = path.removeFirst()
            return if (next == currentFrame) target else next
        }
        path.clear()
        return target
    }

    /** Кадр [frame] показан в [nowMs]; [costMs] - измеренная стоимость его применения (для бюджета). */
    @Synchronized fun markApplied(frame: Int, nowMs: Long, costMs: Float = 0f) {
        appliedFrame = frame
        lastAppliedAt = nowMs
        path.remove(frame)
        if (frame == targetFrame) {
            targetFrame = null
            path.clear()
        }
        if (costMs > 0f && costMs.isFinite()) {
            stepCostMs = if (stepCostMs == 0f) costMs else stepCostMs * 0.65f + costMs * 0.35f
        }
    }

    /** Новейшая цель к settle (один раз): промежуточный путь больше не нужен. */
    @Synchronized fun takePending(currentFrame: Int): Int? {
        val target = targetFrame
        targetFrame = null
        path.clear()
        return target?.takeIf { it != currentFrame }
    }

    @Synchronized fun reset() {
        appliedFrame = null
        targetFrame = null
        path.clear()
        lastAppliedAt = Long.MIN_VALUE
        stepCostMs = 0f
    }

    companion object {
        /** Короткий путь не длиннее этого числа кадров догоняется пошагово; длиннее - прыжок к цели. */
        const val DEFAULT_MAX_CATCH_UP = 8
        /** Шаг дороже этого бюджета считается тяжёлым: следующий показ - новейшая цель без хвоста. */
        const val MAX_STEP_COST_MS = 12f
        /** Ориентир бюджета vsync на быстрых экранах; сам шаг решает измеренная стоимость кадра. */
        const val FRAME_MS = 8L
    }
}
