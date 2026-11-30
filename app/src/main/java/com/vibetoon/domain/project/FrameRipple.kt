package com.vibetoon.domain.project

/**
 * Спринт 66: правка рисунков покадрового слоя со сдвигом следующих (как в листе экспозиции).
 *
 * Было:
 *  - «+ Кадр» / «Дубль кадра» искали ПЕРВЫЙ СВОБОДНЫЙ кадр после текущего рисунка. Если сразу за ним стоял следующий
 *    рисунок (1, 2, 3 подряд), новый уезжал дальше — между 2-м и 3-м (или после 3-го), а не сразу за текущим;
 *  - «+» длины рисунка упиралась в следующий рисунок и молча ничего не делала («удлинить задний кадр, когда впереди
 *    уже что-то есть» — тупик); последний рисунок не удлинялся за конец проекта;
 *  - рисунки на таймлайне нельзя было перетащить.
 *
 * Стало: новый рисунок встаёт сразу за текущим, следующие сдвигаются ровно настолько, чтобы освободить ему место
 * (свободный промежуток расходуется первым); «+» длины так же сдвигает следующие; рисунок можно перенести на другой
 * кадр (на начало другого рисунка — меняются местами). Если рисунки уходят за конец проекта, проект удлиняется (до
 * [maxDuration]); не хватает и этого — null (ничего не меняется, вызывающий сообщает причину).
 *
 * Чистая логика, unit-тесты.
 */
object FrameRipple {
    /** [cells] - новый список (по кадрам), [target] - кадр нового/изменённого рисунка, [duration] - длина проекта после правки. */
    data class Edit(val cells: List<FrameCell>, val target: Int, val duration: Int)

    /** Кадр сразу за экспозицией рисунка на [frame] (в пустом промежутке и до первого рисунка — сам [frame]). */
    fun slotAfter(cells: List<FrameCell>, frame: Int, duration: Int): Int {
        val sorted = cells.sortedBy { it.start }
        val a = FrameMath.active(sorted, frame) ?: return frame.coerceAtLeast(0)
        return when {
            frame < a.start -> frame.coerceAtLeast(0)
            FrameMath.visible(sorted, frame, duration) == null -> frame
            a.hold > 0 -> FrameMath.end(sorted, a, duration)
            else -> frame + 1   // рисунок без своей длины тянется до следующего: новый - на кадр после плейхеда
        }
    }

    /**
     * «+ Кадр» / «Дубль кадра»: рисунок [file] длиной [hold] сразу за текущим (см. [slotAfter]); следующие рисунки
     * сдвигаются на столько, на сколько новый заходит на них.
     */
    fun insertAfter(cells: List<FrameCell>, frame: Int, file: String, hold: Int, duration: Int, maxDuration: Int): Edit? {
        if (hold < 1 || duration < 1) return null
        val sorted = cells.sortedBy { it.start }
        val target = slotAfter(sorted, frame, duration)
        val next = sorted.firstOrNull { it.start >= target }
        val shift = if (next == null) 0 else maxOf(0, target + hold - next.start)
        val moved = sorted.map { if (it.start >= target) it.copy(start = it.start + shift) else it }
        val out = (moved + FrameCell(target, file, hold)).sortedBy { it.start }
        return fit(out, target, shiftedDuration(sorted, target, shift, duration), maxDuration)
    }

    /**
     * Новая длина [length] рисунка на [frame]. Удлинение сдвигает следующие рисунки (сначала расходуется свободный
     * промежуток); укорочение оставляет пустой промежуток (как раньше: следующие рисунки стоят на своих кадрах).
     */
    fun resize(cells: List<FrameCell>, frame: Int, length: Int, duration: Int, maxDuration: Int): Edit? {
        if (length < 1 || duration < 1) return null
        val sorted = cells.sortedBy { it.start }
        val a = FrameMath.active(sorted, frame) ?: return null
        val next = sorted.firstOrNull { it.start > a.start }
        val newEnd = a.start.toLong() + length
        if (newEnd > maxDuration) return null
        val shift = if (next == null) 0 else maxOf(0L, newEnd - next.start).toInt()
        val out = sorted.map {
            when {
                it == a -> it.copy(hold = length)
                it.start > a.start -> it.copy(start = it.start + shift)
                else -> it
            }
        }
        // последний рисунок может удлинить проект (его конец - конец экспозиции)
        val need = if (next == null) newEnd.toInt() else shiftedDuration(sorted, a.start + 1, shift, duration)
        return fit(out, a.start, maxOf(duration, need), maxDuration)
    }

    /**
     * 0.3.3: левая ручка красной рамки - рисунок, начинающийся на [start], начинается с [newStart], а его конец
     * остаётся на месте (длина = конец - начало). Влево рисунок растягивается только в пустой промежуток перед ним
     * (на предыдущий рисунок не заходит), вправо - не короче 1 кадра; длина не больше [maxHold]. Начало упирается в
     * границу - берётся ближайший допустимый кадр. null - рисунка нет или менять нечего.
     */
    fun resizeStart(cells: List<FrameCell>, start: Int, newStart: Int, duration: Int, maxDuration: Int, maxHold: Int = Int.MAX_VALUE): Edit? {
        if (duration < 1 || maxHold < 1) return null
        val sorted = cells.sortedBy { it.start }
        val i = sorted.indexOfFirst { it.start == start }
        if (i < 0) return null
        val c = sorted[i]
        val end = FrameMath.end(sorted, c, duration)
        val prevEnd = if (i == 0) 0 else FrameMath.end(sorted, sorted[i - 1], duration)
        val lo = maxOf(prevEnd, end - maxHold, 0)
        val hi = end - 1
        if (lo > hi) return null
        val ns = newStart.coerceIn(lo, hi)
        if (ns == c.start && (c.hold == 0 || c.hold == end - ns)) return null
        val out = sorted.map { if (it === c) FrameCell(ns, c.file, end - ns) else it }
        return fit(out, ns, duration, maxDuration)
    }

    /** 0.3.3: длина рисунка при перетаскивании правой ручки на [dxFrames] кадров (1..[maxHold]). */
    fun draggedLength(len0: Int, dxFrames: Int, maxHold: Int): Int =
        (len0.toLong() + dxFrames).coerceIn(1L, maxOf(1, maxHold).toLong()).toInt()

    /**
     * 0.3.3: какая ручка красной рамки под пальцем: 1 - левая (у [x0]), 2 - правая (у [x1]), null - ни одна (дальше
     * [reach]). Ближе к какой - та и берётся; у узкого рисунка (уже двух ручек) правая важнее при равенстве -
     * удлинение нужнее.
     */
    fun edgeHandle(x: Float, x0: Float, x1: Float, reach: Float): Int? {
        if (!x.isFinite() || !x0.isFinite() || !x1.isFinite() || reach <= 0f) return null
        val dl = kotlin.math.abs(x - x0)
        val dr = kotlin.math.abs(x - x1)
        return when {
            dr <= reach && dr <= dl -> 2
            dl <= reach -> 1
            else -> null
        }
    }

    /**
     * Перенос рисунка, начинающегося на [from], на кадр [to] (перетаскивание на таймлайне). На начало другого рисунка —
     * рисунки меняются местами (вместе с длинами). null - переносить нечего или некуда.
     */
    fun move(cells: List<FrameCell>, from: Int, to: Int, duration: Int, maxDuration: Int): Edit? {
        if (to < 0 || from == to) return null
        val sorted = cells.sortedBy { it.start }
        val c = sorted.firstOrNull { it.start == from } ?: return null
        val other = sorted.firstOrNull { it.start == to }
        val out = sorted.map {
            when {
                it === c -> it.copy(start = to)
                other != null && it === other -> it.copy(start = from)
                else -> it
            }
        }.sortedBy { it.start }
        return fit(out, to, maxOf(duration, to + 1), maxDuration)
    }

    /**
     * Какой рисунок взят пальцем на таймлайне: ближайшее к [x] начало рисунка (центр его квадрата) в пределах [reach]
     * пикселей. Если край плашки ([clipStartX] / [clipEndX]) ближе к пальцу, чем центр квадрата, - null (палец тянет край).
     */
    fun hitCell(starts: List<Int>, x: Float, frameWPx: Float, reach: Float, clipStartX: Float, clipEndX: Float): Int? {
        if (frameWPx <= 0f || !x.isFinite()) return null
        val best = starts.minByOrNull { kotlin.math.abs((it + 0.5f) * frameWPx - x) } ?: return null
        val d = kotlin.math.abs((best + 0.5f) * frameWPx - x)
        if (d > reach) return null
        if (kotlin.math.abs(x - clipStartX) < d || kotlin.math.abs(x - clipEndX) < d) return null
        return best
    }

    /**
     * Длина проекта после сдвига рисунков с кадра [from] на [shift]: последний рисунок сохраняет свою экспозицию
     * целиком (в том числе рисунок без своей длины, тянувшийся до конца проекта).
     */
    private fun shiftedDuration(sorted: List<FrameCell>, from: Int, shift: Int, duration: Int): Int {
        val last = sorted.lastOrNull() ?: return duration
        if (shift <= 0 || last.start < from) return duration
        val lastEnd = FrameMath.end(sorted, last, duration).toLong()
        return minOf(Int.MAX_VALUE.toLong(), maxOf(duration.toLong(), lastEnd + shift)).toInt()
    }

    /** Проверка итога: начала разные, не отрицательные; длина проекта - до последнего начала (и не больше предела). */
    private fun fit(out: List<FrameCell>, target: Int, duration: Int, maxDuration: Int): Edit? {
        if (out.isEmpty() || out.first().start < 0) return null
        for (i in 1 until out.size) if (out[i].start == out[i - 1].start) return null
        val last = out.last()
        val need = maxOf(duration.toLong(), last.start + maxOf(1L, last.hold.toLong()))
        if (need > maxDuration) return null
        return Edit(out, target, need.toInt())
    }
}
