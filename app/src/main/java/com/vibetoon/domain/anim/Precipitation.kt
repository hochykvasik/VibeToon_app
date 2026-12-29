package com.vibetoon.domain.anim

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.round
import kotlin.math.sin

/**
 * 0.9.0: осадки (Дождь / Снег / Град, [EffectMath.PRECIPITATION]). CPU-зеркало шейдера (Renderer.cpp, uMode 34):
 * те же константы, та же сетка ячеек и та же функция фазы. Шейдер на устройстве не запускается в тестах, поэтому
 * инварианты (частица не выходит за свою ячейку, фаза периодична, детерминизм по времени) проверяются здесь.
 *
 * Модель: три глубины (ближняя, средняя, дальняя; в превью - две). На каждой глубине холст разбит на ячейки; в ячейке
 * не больше одной частицы. Её положение - функция времени и хэша ячейки, поэтому пауза, протяжка и экспорт дают один и
 * тот же кадр, а кэш эффекта не нужен. Частица не выходит за свою ячейку (размер плюс колебание не больше ячейки),
 * поэтому достаточно проверить 3x3 соседние ячейки.
 */
object PrecipMath {
    const val MODE_RAIN = 0
    const val MODE_SNOW = 1
    const val MODE_HAIL = 2

    const val LAYERS = 3
    /** Превью при нехватке бюджета (uTapCap > 0): без дальней глубины. */
    const val PREVIEW_LAYERS = 2
    /** Базовый шаг ячейки, px холста (ближняя глубина). */
    const val BASE_CELL = 56f
    /** Ветер ограничен, чтобы хвост штриха оставался внутри ячейки (|sin| <= 0.707). */
    const val MAX_WIND_DEG = 45f

    /** Скорость падения при «Скорости» 100 %, px холста в секунду. */
    fun maxSpeed(mode: Int): Float = when (mode) {
        MODE_SNOW -> 240f
        MODE_HAIL -> 2600f
        else -> 1500f
    }

    /** Масштаб глубины: ближние частицы крупнее. */
    fun layerScale(d: Int): Float = when (d) { 0 -> 1f; 1 -> 0.62f; else -> 0.36f }

    /** Множитель скорости глубины. */
    fun layerSpeed(d: Int): Float = when (d) { 0 -> 1f; 1 -> 0.7f; else -> 0.45f }

    /** Множитель доли ячеек с частицей на глубине. */
    fun layerDensity(d: Int): Float = when (d) { 0 -> 1f; 1 -> 0.85f; else -> 0.7f }

    /** Множитель базового шага ячейки на глубине. */
    fun layerCellMul(d: Int): Float = when (d) { 0 -> 1f; 1 -> 1.4f; else -> 2f }

    /** Вид осадков из значения параметра (округление, границы). */
    fun mode(v: Float): Int = if (v.isFinite()) round(v).toInt().coerceIn(MODE_RAIN, MODE_HAIL) else MODE_RAIN

    /** Длина штриха (дождь) или радиус (снег, град), px холста, для «Длины» [lengthPct] (0..100) на глубине [d]. */
    fun size(mode: Int, lengthPct: Float, d: Int): Float {
        val l = (lengthPct.takeIf { it.isFinite() } ?: 0f).coerceIn(0f, 100f) / 100f
        val s = layerScale(d)
        return when (mode) {
            MODE_RAIN -> (6f + 174f * l) * s
            MODE_SNOW -> (1.2f + 8.8f * l) * s
            else -> (1f + 5f * l) * s
        }
    }

    /** Амплитуда колебания снежинки (px холста); дождь и град не колеблются. */
    fun sway(mode: Int, d: Int): Float = if (mode == MODE_SNOW) 14f * layerScale(d) else 0f

    /** Наибольшее удаление частицы от своей опорной точки (px): размер плюс колебание. */
    fun extent(mode: Int, lengthPct: Float, d: Int): Float = size(mode, lengthPct, d) + sway(mode, d)

    /** Шаг ячейки (px): не меньше протяжённости частицы, чтобы она не выходила за соседние ячейки. */
    fun cell(mode: Int, lengthPct: Float, d: Int): Float = max(BASE_CELL * layerCellMul(d), extent(mode, lengthPct, d))

    /** Скорость падения (px холста в секунду) на глубине [d] при «Скорости» [speedPct] (0..100). */
    fun velocity(mode: Int, speedPct: Float, d: Int): Float {
        val s = (speedPct.takeIf { it.isFinite() } ?: 0f).coerceIn(0f, 100f) / 100f
        return maxSpeed(mode) * s * layerSpeed(d)
    }

    /** Доля ячеек с частицей на глубине [d] при «Количестве» [amountPct] (0..100). */
    fun probability(amountPct: Float, d: Int): Float {
        val a = (amountPct.takeIf { it.isFinite() } ?: 0f).coerceIn(0f, 100f) / 100f
        return a * layerDensity(d)
    }

    /**
     * Фаза падения частицы ячейки (0..1, 0 - у верха ячейки, 1 - у низа) по хэшу [h] (0..1) и времени [t] (с).
     * Периодична по времени с периодом cell / velocity; при нулевой скорости - постоянна (статичный снег).
     */
    fun phase(h: Float, t: Float, velocity: Float, cell: Float): Float {
        val x = h + t * velocity / cell
        return x - floor(x)
    }

    /** Прозрачность в пределах одной ячейки: частица появляется у верха и гаснет у низа, скрывая перескок фазы. */
    fun fade(ph: Float): Float = smoothstep(0f, 0.1f, ph) * (1f - smoothstep(0.9f, 1f, ph))

    /** Смещение колебания снежинки по фазе [t] (с) для частоты/сдвига из хэша [h2x], [h2y]. */
    fun swayOffset(amp: Float, t: Float, h2x: Float, h2y: Float): Float =
        amp * sin((2.0 * Math.PI * (t * (0.25f + 0.5f * h2x) + h2y)).toFloat())

    private fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val u = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return u * u * (3f - 2f * u)
    }
}
