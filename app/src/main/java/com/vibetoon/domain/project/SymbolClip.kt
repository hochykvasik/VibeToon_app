package com.vibetoon.domain.project

/**
 * 0.8.38: плашка экземпляра символа на таймлайне.
 *
 * Длина при создании. Было: новый экземпляр получал плашку по умолчанию - весь проект, сколько бы ни длились выбранные
 * элементы (5 форм рта по 2 секунды в проекте на 20 секунд - символ на все 20). Стало: плашка экземпляра - от самого
 * раннего начала до самого позднего конца плашек выбранных элементов ([span]); у наложенных друг на друга элементов это
 * длина самого длинного. Плашка «весь проект» не записывается (это и так значение по умолчанию).
 *
 * Разрезание ножницами ([splitParts], [splitKeys]). Экземпляр делится на две независимые плашки с тем же определением
 * символа; внутренний кадр каждой части на каждом кадре сцены такой же, как был у целого экземпляра:
 *  - ключи времени: левая часть - ключи до разреза и первый ключ после (он задаёт переход последнего сегмента), правая -
 *    последний ключ до разреза (значение на разрезе) и ключи после. `SymbolMath.timeAt` на любом кадре своей части даёт
 *    то же значение, что у целого списка;
 *  - без ключей: «Цикл» и Hold считаются от кадра сцены - продолжаются сами; «Один раз» считается от начала
 *    проигрывания [playStart] = начало плашки минус смещение `Clip.offset`; у правой части смещение = длина левой, поэтому
 *    она продолжает с того же внутреннего кадра, а не начинает символ заново. Скорость плашки символа живёт в его
 *    ключах времени (ClipSpeed.symbolKeys), поэтому смещение считается в кадрах сцены без множителя скорости.
 * Чистая логика - unit-тесты (Release0838Test).
 */
object SymbolClip {
    /** Плашка экземпляра по плашкам выбранных элементов; null - весь проект (не записывать) или выбор пуст. */
    fun span(clips: Collection<Clip>, duration: Int): Clip? {
        if (clips.isEmpty()) return null
        val d = duration.coerceAtLeast(Clip.MIN_LENGTH)
        val s = clips.minOf { it.start }.coerceIn(0, d - Clip.MIN_LENGTH)
        val e = clips.maxOf { if (it.loop) d else it.end }.coerceIn(s + Clip.MIN_LENGTH, d)
        return if (s == 0 && e == d) null else Clip(s, e)
    }

    /** Кадр сцены, от которого «Один раз» считает внутренний кадр (нет плашки - 0). */
    fun playStart(c: Clip?): Int = if (c == null) 0 else c.start - c.offset

    /** Две части плашки экземпляра при разрезе на [cut] (start < cut < end): правая продолжает «Один раз» без перезапуска. */
    fun splitParts(c: Clip, cut: Int): Pair<Clip, Clip> =
        c.copy(end = cut) to c.copy(start = cut, offset = c.offset + (cut - c.start))

    /** Ключи времени левой и правой части при разрезе на кадре [cut] (правая начинается с [cut]). */
    fun splitKeys(keys: List<TimeKey>, cut: Int): Pair<List<TimeKey>, List<TimeKey>> {
        if (keys.isEmpty()) return keys to keys
        val sorted = keys.sortedBy { it.frame }
        val before = sorted.filter { it.frame < cut }
        val after = sorted.filter { it.frame >= cut }
        val left = before + listOfNotNull(after.firstOrNull())
        val right = listOfNotNull(before.lastOrNull()) + after
        return left to right
    }
}
