package com.vibetoon.domain.paint

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 0.8.32: единое окно цвета в духе ibisPaint - кольцо оттенка, внутри квадрат насыщенности/яркости, повёрнутый ромбом
 * (белый - верхний угол, чистый оттенок - правый, чёрный - нижний), под ним HEX; ползунки с кнопками −/+, ползунок
 * непрозрачности в %, вкладки «Палитра / RGB / HSB» внизу и пара образцов «прежний | текущий» справа сверху.
 * Геометрия и шаги - чистые функции (unit-тесты); окно рисует [com.vibetoon.ui.inspector.ColorPickerDialog].
 *
 * Координаты - от центра виджета (dx вправо, dy вниз), [size] - сторона виджета.
 */
object ColorWheelGeom {
    /** Толщина кольца - доля радиуса. */
    const val RING = 0.16f
    /** Зазор между кольцом и углами ромба - доля внутреннего радиуса кольца. */
    const val SQUARE_FIT = 0.94f
    private const val INV_SQRT2 = 0.70710677f

    /** Вкладки внизу окна: значения - те же, что режимы [ColorModels] (выбор хранится под прежним ключом «mode»). */
    const val TAB_PALETTE = ColorModels.MODE_WHEEL
    const val TAB_RGB = ColorModels.MODE_RGB
    const val TAB_HSB = ColorModels.MODE_HSB
    val TABS = listOf(TAB_PALETTE, TAB_RGB, TAB_HSB)
    fun tabLabel(tab: Int): String = when (tab) { TAB_RGB -> "RGB"; TAB_HSB -> "HSB"; else -> "Палитра" }

    enum class Zone { RING, SQUARE, NONE }

    fun outerR(size: Float) = size / 2f
    fun innerR(size: Float) = outerR(size) * (1f - RING)
    /** Половина диагонали ромба (центр -> угол). */
    fun halfDiag(size: Float) = innerR(size) * SQUARE_FIT
    /** Сторона квадрата насыщенности/яркости. */
    fun side(size: Float) = halfDiag(size) * 2f * INV_SQRT2

    /** Куда попало касание: кольцо (с запасом внутрь до ромба и наружу на 15 %), ромб или мимо. */
    fun zone(dx: Float, dy: Float, size: Float): Zone {
        val r = sqrt(dx * dx + dy * dy)
        if (insideSquare(dx, dy, size)) return Zone.SQUARE
        if (r >= halfDiag(size) * 0.9f && r <= outerR(size) * 1.15f) return Zone.RING
        return Zone.NONE
    }

    fun insideSquare(dx: Float, dy: Float, size: Float): Boolean = kotlin.math.abs(dx) + kotlin.math.abs(dy) <= halfDiag(size)

    /** Оттенок 0..360 по углу точки (0° - вправо, по часовой стрелке на экране - как градиент кольца). */
    fun hueAt(dx: Float, dy: Float): Float {
        var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
        if (deg < 0f) deg += 360f
        return if (deg >= 360f) 0f else deg
    }

    /** Точка на середине кольца для оттенка [hue] (маркер). */
    fun ringPoint(hue: Float, size: Float): Pair<Float, Float> {
        val r = (outerR(size) + innerR(size)) / 2f
        val a = Math.toRadians(hue.toDouble())
        return (cos(a) * r).toFloat() to (sin(a) * r).toFloat()
    }

    /**
     * Насыщенность и яркость по точке в ромбе; точка снаружи прижимается к краю (протяжка за ромб не теряет цвет).
     * Ромб - квадрат, повёрнутый на 45° по часовой стрелке: локальные оси x' = (dx + dy)/√2, y' = (dy − dx)/√2.
     */
    fun svAt(dx: Float, dy: Float, size: Float): Pair<Float, Float> {
        val s = side(size).coerceAtLeast(1e-3f)
        val lx = (dx + dy) * INV_SQRT2
        val ly = (dy - dx) * INV_SQRT2
        val sat = (lx / s + 0.5f).coerceIn(0f, 1f)
        val v = (0.5f - ly / s).coerceIn(0f, 1f)
        return sat to v
    }

    /** Точка ромба для насыщенности [sat] и яркости [v] (обратное к [svAt]). */
    fun svPoint(sat: Float, v: Float, size: Float): Pair<Float, Float> {
        val s = side(size)
        val lx = (sat.coerceIn(0f, 1f) - 0.5f) * s
        val ly = (0.5f - v.coerceIn(0f, 1f)) * s
        return (lx - ly) * INV_SQRT2 to (lx + ly) * INV_SQRT2
    }

    /** Кнопки −/+ у ползунка: шаг 1 в пределах 0..[max]. */
    fun step(value: Int, delta: Int, max: Int): Int = (value + delta).coerceIn(0, max)

    /** Непрозрачность 0..1 -> проценты 0..100 и обратно (ползунок «Непрозрачность»). */
    fun opacityPercent(o: Float): Int = if (o.isFinite()) Math.round(o.coerceIn(0f, 1f) * 100f) else 100
    fun opacityOf(percent: Int): Float = (percent.coerceIn(1, 100)) / 100f

    /** Круг окна выбора цвета: компактная раскладка - по ширине окна (но не больше 260 dp), широкая - как колонка. */
    fun dialogWheelDp(widthDp: Float, wide: Boolean): Float {
        val w = if (widthDp.isFinite() && widthDp > 0f) widthDp else ColorPickerLayout.NARROW_DP
        return if (wide) (w * 0.38f).coerceIn(180f, 260f) else (w * 0.72f).coerceIn(160f, 260f).coerceAtMost(w)
    }
}
