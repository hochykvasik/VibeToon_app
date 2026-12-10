package com.vibetoon.domain.project

/**
 * 0.8.6: «Зациклить» (Make cycle / Recycle, как в Toon Boom и ToonSquid) для покадрового слоя.
 *
 * Было: чтобы повторить шаг ходьбы или мерцание, рисунки дублировали («Дубль группы») или копировали и вставляли:
 * каждая копия - отдельный PNG, правка исходника не доходила до повторов, а проект рос на размер всех копий.
 *
 * Стало: [make] ставит [repeats] повторов выделенных рисунков (или рисунка на плейхеде) сразу за ними. Повтор - это
 * те же файлы рисунков ([FrameCell.file] тот же), а не копии: дорисовали рисунок в исходнике или в любом повторе -
 * изменились все (файл один), места на диске повторы не занимают. Промежутки между рисунками и их длины
 * сохраняются, следующие рисунки сдвигаются, как при вставке блока ([FrameRipple.insertBlock]); с авто-длиной проект
 * растёт. Отвязать повтор - «Вставить картинку в рисунок» или «Дубль кадра» на нём (оба делают новый файл).
 *
 * Правка - одна запись Undo (как у «Дубль группы»). [linked] - начала рисунков, чей файл стоит больше чем в одном
 * месте слоя: для подсказки на дорожке и тестов. Чистая логика, unit-тесты ([com.vibetoon.Release086Test]).
 */
object FrameCycle {
    /** Наибольшее число повторов за одно действие (меню предлагает 1-3; больше - повторить действие). */
    const val MAX_REPEATS = 16

    /**
     * Повторы выделенных [picked] рисунков [repeats] раз сразу за последним выделенным. null - нечего повторять,
     * [repeats] вне 1..[MAX_REPEATS] или нет места до [maxDuration]. [FrameGroup.Result.starts] - начала всех повторов
     * (выделение переходит на них, чтобы следующее действие работало с ними).
     */
    fun make(cells: List<FrameCell>, picked: Collection<Int>, repeats: Int, duration: Int, maxDuration: Int,
             maxHold: Int = Int.MAX_VALUE): FrameGroup.Result? {
        if (repeats !in 1..MAX_REPEATS || duration < 1) return null
        val sorted = cells.sortedBy { it.start }
        val entries = FrameClipboard.take(sorted, picked, duration, maxHold)
        if (entries.isEmpty()) return null
        val span = entries.maxOf { it.offset + it.length }
        if (span < 1) return null
        val last = sorted.last { it.start in picked }
        val at = FrameMath.end(sorted, last, duration)
        val block = ArrayList<FrameCell>(entries.size * repeats)
        for (k in 0 until repeats) for (e in entries) block += FrameCell(k * span + e.offset, e.file, e.length)
        // у выделенных рисунков фиксируется длина: без неё рисунок «до следующего» растянулся бы на весь повтор
        val fixed = sorted.map { if (it.start in picked) it.copy(hold = FrameMath.lengthOf(sorted, it, duration).coerceIn(1, maxOf(1, maxHold))) else it }
        val edit = FrameRipple.insertBlock(fixed, at, block, duration, maxDuration) ?: return null
        return FrameGroup.Result(edit, block.mapTo(LinkedHashSet()) { at + it.start })
    }

    /** Начала рисунков, чей файл встречается на слое больше одного раза (связанные повторы). */
    fun linked(cells: List<FrameCell>): Set<Int> {
        val count = HashMap<String, Int>(cells.size * 2)
        for (c in cells) count[c.file] = (count[c.file] ?: 0) + 1
        return cells.filter { (count[it.file] ?: 0) > 1 }.mapTo(LinkedHashSet()) { it.start }
    }

    /** Разные файлы среди [picked] рисунков - сколько рисунков на самом деле правится (повтор правится вместе с исходником). */
    fun distinctFiles(cells: List<FrameCell>, picked: Collection<Int>): List<String> =
        cells.sortedBy { it.start }.filter { it.start in picked }.map { it.file }.distinct()
}
