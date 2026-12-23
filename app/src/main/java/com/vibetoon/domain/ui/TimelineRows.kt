package com.vibetoon.domain.ui

/**
 * 0.3.3: строки таймлайна разной высоты. Дорожка покадрового слоя ([CELL_ROW_DP]) заметно выше обычной ([ROW_DP]):
 * миниатюры рисунков крупные и читаются. Колонка имён и полосы дорожек берут высоту отсюда, а попадание пальцем,
 * выделение рамкой, перетаскивание порядка слоёв и прокрутка к выбранному слою считаются по накопленным верхним
 * краям ([offsets]) - раньше везде было `y / ROW_H`.
 */
object TimelineRows {
    const val ROW_DP = 28f
    const val CELL_ROW_DP = 84f
    /** 0.8.40: постоянная настройка масштаба миниатюр и высоты строк таймлайна (рядом с защитой от случайных касаний). */
    const val PREF_THUMB_SCALE = "timeline_thumb_scale"
    const val THUMB_SCALE_DEFAULT = 1f
    const val THUMB_SCALE_MIN = 0.75f
    const val THUMB_SCALE_MAX = 1.75f

    fun clampScale(scale: Float): Float =
        if (scale.isFinite()) scale.coerceIn(THUMB_SCALE_MIN, THUMB_SCALE_MAX) else THUMB_SCALE_DEFAULT

    /** Высота строки в dp с учётом масштаба миниатюр [scale]: покадровый слой - высокая, обычная - пропорционально. */
    fun heightDp(cellLayer: Boolean, scale: Float = THUMB_SCALE_DEFAULT): Float {
        val s = clampScale(scale)
        return (if (cellLayer) CELL_ROW_DP else ROW_DP) * s
    }

    /** Размер квадратной миниатюры слоя в левой колонке таймлайна (dp) с учётом масштаба [scale]. */
    fun layerThumbDp(scale: Float = THUMB_SCALE_DEFAULT): Float = (22f * clampScale(scale)).coerceIn(16f, 40f)

    /** Верхние края строк и низ последней (размер n + 1); нечисловые и отрицательные высоты считаются нулём. */
    fun offsets(heights: FloatArray): FloatArray {
        val out = FloatArray(heights.size + 1)
        for (i in heights.indices) {
            val h = heights[i].takeIf { it.isFinite() && it > 0f } ?: 0f
            out[i + 1] = out[i] + h
        }
        return out
    }

    /** Индекс строки под [y] или null (выше первой, ниже последней, NaN). */
    fun indexAt(y: Float, offsets: FloatArray): Int? {
        val n = offsets.size - 1
        if (n <= 0 || !y.isFinite() || y < 0f || y >= offsets[n]) return null
        var lo = 0; var hi = n - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (offsets[mid] <= y) lo = mid else hi = mid - 1
        }
        return lo
    }

    /** Середина строки [i] по вертикали (для выделения ключей рамкой) или NaN, если строки нет. */
    fun center(i: Int, offsets: FloatArray): Float =
        if (i < 0 || i >= offsets.size - 1) Float.NaN else (offsets[i] + offsets[i + 1]) / 2f

    /** Верх строки [i] (прокрутка к выбранному слою); за пределами - ближайший край. */
    fun top(i: Int, offsets: FloatArray): Float = offsets[i.coerceIn(0, offsets.size - 1)]

    /**
     * Строка, над которой окажется перетаскиваемый слой: середина взятой строки ([start]) сдвинута на [dragDy];
     * результат в пределах 0 until [count]. Равные строки дают то же, что прежний `start + round(dy / rowPx)`.
     */
    fun targetIndex(start: Int, dragDy: Float, offsets: FloatArray, count: Int): Int {
        val n = minOf(count, offsets.size - 1)
        if (n <= 0 || start !in 0 until n) return start
        if (!dragDy.isFinite()) return start
        val y = center(start, offsets) + dragDy
        if (y < 0f) return 0
        if (y >= offsets[n]) return n - 1
        return indexAt(y, offsets)?.coerceIn(0, n - 1) ?: start
    }

    /** Положение пальца в содержимом списка при перетаскивании (для автопрокрутки у края). */
    fun contentPos(start: Int, offsets: FloatArray, downInRow: Float, dragDy: Float): Float = top(start, offsets) + downInRow + dragDy
}
