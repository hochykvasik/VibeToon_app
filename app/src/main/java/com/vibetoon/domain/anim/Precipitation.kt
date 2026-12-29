package com.vibetoon.domain.anim

import kotlin.math.floor
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * 0.9.0: осадки (Дождь / Снег / Град, [EffectMath.PRECIPITATION]). CPU-зеркало шейдера (Renderer.cpp, uMode 34):
 * те же константы и те же формулы. Шейдер на устройстве не запускается в тестах, поэтому инварианты (частица не
 * выходит за свою ячейку, шаг ячейки не зависит от «Длины», переход через период без скачка) проверяются здесь.
 *
 * 0.9.1: непрерывное падение. Частица - пара (столбец, целый индекс k), её вертикальное положение p = k + u + h, где
 * u = t*v/cs (в ячейках), h - хэш. Целый k даёт плавный переход из ячейки в ячейку без вспышек. Шаг ячейки зависит от
 * вида и глубины, но не от «Длины»: «Длина» меняет только штрих, поэтому при росте длины частицы не бегут.
 * Время u держится в периоде [WRAP]; хэш берёт k по модулю периода, поэтому набор частиц при переходе не меняется.
 */
object PrecipMath {
    const val MODE_RAIN = 0
    const val MODE_SNOW = 1
    const val MODE_HAIL = 2

    const val LAYERS = 3
    /** Превью при нехватке бюджета (uTapCap > 0): без дальней глубины. */
    const val PREVIEW_LAYERS = 2
    /** Период индекса частиц и времени (ячейки), см. шейдер PRECIP_WRAP. */
    const val WRAP = 256f
    /** Длина штриха дождя при «Длине» 0 и 100 - доля базового шага ячейки. */
    const val RAIN_LEN_MIN = 0.12f
    const val RAIN_LEN_SPAN = 0.76f

    /** Базовый шаг ячейки по виду (px холста, ближняя глубина). Дождь - самые редкие и длинные, град - плотнее. */
    fun cellBase(mode: Int): Float = when (mode) {
        MODE_SNOW -> 56f
        MODE_HAIL -> 44f
        else -> 84f
    }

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

    /**
     * Размер частицы, px холста, для «Длины» [lengthPct] (0..100) на глубине [d]: длина штриха дождя или радиус снега и
     * града. Штрих дождя - доля шага ячейки, поэтому длина растёт внутри своей ячейки.
     */
    fun size(mode: Int, lengthPct: Float, d: Int): Float {
        val l = (lengthPct.takeIf { it.isFinite() } ?: 0f).coerceIn(0f, 100f) / 100f
        val s = layerScale(d)
        return when (mode) {
            MODE_RAIN -> cellBase(mode) * (RAIN_LEN_MIN + RAIN_LEN_SPAN * l) * s
            MODE_SNOW -> (1.2f + 6f * l) * s
            else -> (2.5f + 7f * l) * s
        }
    }

    /** Амплитуда колебания снежинки (px холста); дождь и град не колеблются. */
    fun sway(mode: Int, d: Int): Float = if (mode == MODE_SNOW) 14f * layerScale(d) else 0f

    /** Наибольшее удаление частицы от своей опорной точки (px): размер плюс колебание. */
    fun extent(mode: Int, lengthPct: Float, d: Int): Float = size(mode, lengthPct, d) + sway(mode, d)

    /**
     * Шаг ячейки (px). Зависит только от вида и глубины, НЕ от «Длины» - поэтому рост длины не меняет сетку и фазу.
     * Протяжённость частицы при любой длине не больше ячейки (проверяется тестом), значит соседних ячеек хватает.
     */
    fun cell(mode: Int, @Suppress("UNUSED_PARAMETER") lengthPct: Float, d: Int): Float = cellBase(mode) * layerCellMul(d)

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

    /** Время в ячейках u = t*v/cs, приведённое к периоду [WRAP] (как в шейдере). */
    fun wrap(u: Float): Float = u - WRAP * floor(u / WRAP)

    /** Ключ хэша частицы по индексу k: периодичен с [WRAP], поэтому k и k+WRAP - одна и та же частица. */
    fun hashKey(k: Int): Int = Math.floorMod(k, WRAP.toInt())

    /** Вертикаль головы частицы (ячейки) как в шейдере: реальный индекс k, время u (приведённое к периоду), хэш h. */
    fun headRow(k: Int, u: Float, h: Float): Float = k + u + h
}

/**
 * 0.9.1: цвет осадков. Пресеты - p7 (0 белый, 1 голубой, 2 серый); «Свой» - p7 = [CUSTOM], цвет в x0..x2 (0..1),
 * флаг «цвет задан» - x3 = 1. Без флага (старые проекты, ещё не выбран свой цвет) - [DEFAULT_RGB] как голубой.
 */
object PrecipStyle {
    const val CUSTOM = 3
    /** Цвет «Свой» до выбора: как пресет «Голубой». */
    const val DEFAULT_RGB = 0x7DD0FF

    fun colorIndex(e: Effect): Int = e.p.getOrElse(7) { 1f }.let { if (it.isFinite()) round(it).toInt() else 1 }

    fun isCustom(e: Effect): Boolean = colorIndex(e) == CUSTOM

    /** Свой цвет эффекта как 0xRRGGBB (без флага - [DEFAULT_RGB]). */
    fun rgb(e: Effect): Int {
        if (e.x.getOrElse(3) { 0f } <= 0.5f) return DEFAULT_RGB
        return (channel(e.x.getOrElse(0) { 0f }) shl 16) or (channel(e.x.getOrElse(1) { 0f }) shl 8) or channel(e.x.getOrElse(2) { 0f })
    }

    /** Эффект со своим цветом [rgb] (0xRRGGBB): вид цвета - «Свой», каналы и флаг записаны в расширение. */
    fun withRgb(e: Effect, rgb: Int): Effect {
        val c = rgb and 0xFFFFFF
        val p = List(EffectTracks.PARAMS) { i -> if (i == 7) CUSTOM.toFloat() else e.p.getOrElse(i) { 0f } }
        val x = List(EffectMath.EXTRA) { i ->
            when (i) {
                0 -> ((c shr 16) and 0xFF) / 255f
                1 -> ((c shr 8) and 0xFF) / 255f
                2 -> (c and 0xFF) / 255f
                3 -> 1f
                else -> 0f
            }
        }
        return e.copy(p = p, x = x)
    }

    /** Расширение из файла: до [EffectMath.EXTRA] значений, каналы зажаты в 0..1, мусор - 0. Пусто, если не задано. */
    fun sanitize(raw: List<Float>): List<Float> {
        if (raw.isEmpty()) return emptyList()
        return List(EffectMath.EXTRA) { i ->
            val v = raw.getOrElse(i) { 0f }
            if (v.isFinite()) v.coerceIn(0f, 1f) else 0f
        }
    }

    private fun channel(v: Float): Int = if (v.isFinite()) (v.coerceIn(0f, 1f) * 255f).roundToInt() else 0
}
