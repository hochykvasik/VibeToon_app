package com.vibetoon.domain.anim

import com.vibetoon.domain.project.Clip
import kotlin.math.roundToInt

/**
 * 0.8.34: край плашки группы тянут - вложенные плашки масштабируются ПРОПОРЦИОНАЛЬНО границам группы.
 *
 * Было (0.8.7): край группы ставил «ворота» ([GroupSpan.trimGate]) - группа просто обрезала показ с этой стороны, а
 * вложенные плашки оставались прежними: удлинить группу было нельзя, а при укорачивании «лесенка» слоёв срезалась.
 *
 * Стало: отрезок группы [oldStart, oldEnd) переходит в [newStart, newEnd) (неподвижен противоположный край), и каждый
 * кадр-граница каждой вложенной плашки (слои, вложенные группы и их ворота) переводится одной формулой
 * newStart + round((f - oldStart) * k), k = новая длина / старая:
 *  - одинаковые плашки (слои PSD одной длины) дают одинаковый результат - края совпадают и после растяжения;
 *  - «лесенка» разных начал и длин сохраняет относительный ритм (порядок начал и концов не меняется: формула монотонна);
 *  - хвост, который выходит за новую границу (плашка была шире группы - скрыта воротами, или конец проекта), обрезается
 *    по границе; плашка не короче [Clip.MIN_LENGTH] кадра.
 * Рисунки покадровых слоёв и скорость не меняются. 0.8.37: ключи вложенных слоёв переводятся той же формулой
 * ([KeyFollow.rescaleLayers]) - анимация растягивается и сжимается вместе с плашками.
 *
 * Протяжка пальцем вызывает пересчёт на каждом шаге - он идёт всегда от снимка начала протяжки ([Origin]), а не от
 * результата прошлого шага: округление не копится, возврат края на место даёт исходные плашки в точности.
 * Чистая логика - unit-тесты (Release0834Test).
 */
object GroupRescale {
    /** Кадр [f] отрезка [oldStart, oldEnd) в отрезке [newStart, newEnd). */
    fun mapFrame(f: Int, oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int): Int {
        val ol = oldEnd - oldStart
        if (ol <= 0) return newStart
        val k = (newEnd - newStart).toDouble() / ol
        return newStart + ((f - oldStart) * k).roundToInt()
    }

    /**
     * Плашки [clips] (id -> плашка) после перевода отрезка группы [oldStart, oldEnd) в [newStart, newEnd); всё - в
     * пределах [0, [duration]]. Цикл ([Clip.loop]) остаётся циклом (сдвигается только начало).
     */
    fun rescale(clips: Map<Int, Clip>, oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int, duration: Int): Map<Int, Clip> {
        val d = duration.coerceAtLeast(1)
        val ns = newStart.coerceIn(0, d - 1)
        val ne = newEnd.coerceIn(ns + Clip.MIN_LENGTH, d)
        if (oldEnd - oldStart <= 0) return clips
        val out = LinkedHashMap<Int, Clip>(clips.size * 2)
        for ((id, c) in clips) {
            var s = mapFrame(c.start, oldStart, oldEnd, ns, ne).coerceIn(ns, ne - Clip.MIN_LENGTH)
            var e = if (c.loop) d else mapFrame(c.end, oldStart, oldEnd, ns, ne)
            if (!c.loop) e = e.coerceIn(s + Clip.MIN_LENGTH, ne)
            if (s < 0) s = 0
            out[id] = if (c.loop) c.copy(start = s) else c.copy(start = s, end = e.coerceAtMost(d))
        }
        return out
    }

    /**
     * Снимок начала протяжки края группы [groupId]: отрезок группы [start, end) и плашки её содержимого [clips].
     * Годен, пока текущие плашки совпадают со снимком или с одним из полученных из него результатов ([matches]).
     */
    class Origin(val groupId: Int, val start: Int, val end: Int, val clips: Map<Int, Clip>) {
        private var last: Map<Int, Clip> = clips

        fun matches(groupId: Int, now: Map<Int, Clip>): Boolean = groupId == this.groupId && (now == clips || now == last)

        fun remember(result: Map<Int, Clip>) { last = result }

        /** Новый край: [edge] 1 - начало, 2 - конец; противоположный край - [shownStart]/[shownEnd] (как сейчас на шкале). */
        fun target(edge: Int, value: Int, shownStart: Int, shownEnd: Int, duration: Int): IntArray {
            val d = duration.coerceAtLeast(1)
            return when (edge) {
                1 -> { val e = shownEnd.coerceIn(Clip.MIN_LENGTH, d); intArrayOf(value.coerceIn(0, e - Clip.MIN_LENGTH), e) }
                else -> { val s = shownStart.coerceIn(0, d - Clip.MIN_LENGTH); intArrayOf(s, value.coerceIn(s + Clip.MIN_LENGTH, d)) }
            }
        }

        fun apply(newStart: Int, newEnd: Int, duration: Int): Map<Int, Clip> = rescale(clips, start, end, newStart, newEnd, duration)
    }
}
