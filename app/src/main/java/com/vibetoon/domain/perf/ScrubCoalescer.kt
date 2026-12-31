package com.vibetoon.domain.perf

import kotlin.math.abs

/**
 * Адаптивная очередь визуального скраббинга.
 *
 * Старая коалесценция выбрасывала промежуточные кадры, пришедшие чаще окна 16 мс: на быстром жесте
 * пользователь не видел каждый кадр. Эта очередь сохраняет путь от применённого кадра к новейшей цели,
 * но не превращается в длинный хвост:
 * - короткий путь (не больше [maxCatchUpFrames]) проходится КАЖДЫМ промежуточным кадром, без пропуска
 *   по измеренной стоимости шага: холодный декод середины пути дорог сам по себе - пропуск по стоимости
 *   оставлял на экране только концы жеста (на устройстве быстрый 1↔6 показывал лишь 1 и 6);
 * - длинный прыжок сразу применяет новейшую цель, а промежуточные кадры не копятся;
 * - новая цель всегда заменяет старую и перестраивает короткий путь от текущего кадра.
 *
 * Вызывающий код измеряет реальную стоимость `setFrame` и передаёт её в [markApplied] как телеметрию:
 * на выбор следующего кадра стоимость не влияет - решает только длина пути.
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
     * Следующий кадр для показа: очередной промежуточный кадра короткого пути (всегда, без пропуска
     * по стоимости шага), иначе новейшая цель. Путь при переходе на цель очищается.
     */
    @Synchronized fun pollNext(currentFrame: Int): Int? {
        val target = targetFrame ?: return path.removeFirstOrNull()
        if (target == currentFrame) {
            targetFrame = null
            path.clear()
            return null
        }
        if (path.isNotEmpty()) {
            var next = path.removeFirst()
            while (next == currentFrame && path.isNotEmpty()) next = path.removeFirst()
            return if (next == currentFrame) target else next
        }
        path.clear()
        return target
    }

    /**
     * Новейшая цель жеста одним прыжком: промежуточные кадры пути пропускаются. Живой скраб идёт за пальцем -
     * доигрывание каждого промежуточного кадра по vsync ([pollNext]) отстаёт от жеста и после отпускания
     * «додумывает» уже ненужные кадры. Цель НЕ очищаем: её снимет markApplied применённого кадра
     * (вызывающий по newest() отличает целевую сторону для побочных эффектов).
     */
    @Synchronized fun pollLatest(currentFrame: Int): Int? {
        val target = targetFrame ?: return null
        if (target == currentFrame) {
            targetFrame = null
            path.clear()
            return null
        }
        path.clear()
        return target
    }

    /** Кадр [frame] показан в [nowMs]; [costMs] - измеренная стоимость его применения (телеметрия). */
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
        /** Порог только для телеметрии [lastStepCostMs]: короткий путь по нему НЕ бросается. */
        const val MAX_STEP_COST_MS = 12f
        /** Ориентир бюджета vsync на быстрых экранах. */
        const val FRAME_MS = 8L
    }
}
