package com.vibetoon.domain.anim

import kotlin.math.floor
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * 0.9.0: осадки (Дождь / Снег / Град / Свой дождь, [EffectMath.PRECIPITATION]). CPU-зеркало шейдера (Renderer.cpp,
 * uMode 34): те же константы и те же формулы. Шейдер на устройстве не запускается в тестах, поэтому инварианты (частица
 * не выходит за свою ячейку, шаг ячейки не зависит от «Длины», переход через период без скачка) проверяются здесь.
 *
 * 0.9.1: непрерывное падение. Частица - пара (столбец, целый индекс k), её вертикальное положение p = k + u + h, где
 * u = t*v/cs (в ячейках), h - хэш. Шаг ячейки зависит от вида и глубины, но не от «Длины».
 *
 * 0.9.2: ветер - поворот всего поля падения (а не сдвиг частиц по времени): внутри повёрнутого поля частицы падают строго
 * вниз, поэтому движение по ветру непрерывно и не зависит от периода [WRAP]. «Свой дождь» (вид [MODE_CUSTOM]) - картинка
 * из PNG с прозрачным фоном; скорость и шаг как у дождя; без картинки падают капли (запасной вариант).
 */
object PrecipMath {
    const val MODE_RAIN = 0
    const val MODE_SNOW = 1
    const val MODE_HAIL = 2
    /** «Свой дождь»: PNG-картинки. Значение пишется в .tsproj (p0) - новые значения только в конец. */
    const val MODE_CUSTOM = 3
    const val MODE_MAX = 3

    const val LAYERS = 3
    /** Превью при нехватке бюджета (uTapCap > 0): без дальней глубины. */
    const val PREVIEW_LAYERS = 2
    /** Период индекса частиц и времени (ячейки), см. шейдер PRECIP_WRAP. */
    const val WRAP = 256f
    /** Длина штриха дождя при «Длине» 0 и 100 - доля базового шага ячейки. */
    const val RAIN_LEN_MIN = 0.12f
    const val RAIN_LEN_SPAN = 0.76f
    /** «Свой дождь»: полу-размер картинки при «Размере» 0 и 100 - доля базового шага ячейки. */
    const val CUSTOM_HALF_MIN = 0.08f
    const val CUSTOM_HALF_SPAN = 0.42f
    /** Картинка не шире этой доли ячейки (полуразмер): соседние ячейки покрывают её целиком. */
    const val CUSTOM_HALF_CAP = 0.49f
    /** «Свой дождь»: размер по умолчанию, %, и разброс не выше этого (%). */
    const val CUSTOM_SIZE_DEFAULT = 25f
    const val CUSTOM_SPREAD_MAX = 90f

    /** Базовый шаг ячейки по виду (px холста, ближняя глубина). Дождь и «Свой дождь» - самые редкие, град - плотнее. */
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
    fun mode(v: Float): Int = if (v.isFinite()) round(v).toInt().coerceIn(MODE_RAIN, MODE_MAX) else MODE_RAIN

    /**
     * Полу-размер картинки «Своего дождя» (px холста) для «Размера» [sizePct] (0..100) на глубине [d], без разброса.
     * Ограничен долей ячейки [CUSTOM_HALF_CAP]: при любом разбросе картинка не выходит за соседние ячейки.
     */
    fun customHalf(sizePct: Float, d: Int, spreadMul: Float = 1f): Float {
        val s = (sizePct.takeIf { it.isFinite() } ?: CUSTOM_SIZE_DEFAULT).coerceIn(0f, 100f) / 100f
        val m = spreadMul.takeIf { it.isFinite() }?.coerceIn(0.1f, 2f) ?: 1f
        val raw = cellBase(MODE_RAIN) * (CUSTOM_HALF_MIN + CUSTOM_HALF_SPAN * s) * layerScale(d) * m
        return minOf(raw, CUSTOM_HALF_CAP * cell(MODE_CUSTOM, 0f, d))
    }

    /**
     * Множитель размера картинки для частицы: «Одинаковый» - 1; «Разный» - случайно в [1 - s, 1 + s], s - разброс
     * [spreadPct] (0..90 %). [u01] - детерминированный хэш частицы 0..1, не время: размер не меняется во времени.
     */
    fun spreadMul(random: Boolean, spreadPct: Float, u01: Float): Float {
        if (!random) return 1f
        val s = (spreadPct.takeIf { it.isFinite() } ?: 0f).coerceIn(0f, CUSTOM_SPREAD_MAX) / 100f
        val u = (u01.takeIf { it.isFinite() } ?: 0.5f).coerceIn(0f, 1f)
        return 1f + s * (2f * u - 1f)
    }

    /**
     * Размер частицы, px холста, для «Длины» [lengthPct] (0..100) на глубине [d]: длина штриха дождя или радиус снега и
     * града. Для «Своего дождя» аргумент - «Размер, %» картинки (см. [customHalf]).
     */
    fun size(mode: Int, lengthPct: Float, d: Int): Float {
        if (mode == MODE_CUSTOM) return customHalf(lengthPct, d)
        val l = (lengthPct.takeIf { it.isFinite() } ?: 0f).coerceIn(0f, 100f) / 100f
        val s = layerScale(d)
        return when (mode) {
            MODE_RAIN -> cellBase(mode) * (RAIN_LEN_MIN + RAIN_LEN_SPAN * l) * s
            MODE_SNOW -> (1.2f + 6f * l) * s
            else -> (2.5f + 7f * l) * s
        }
    }

    /** Амплитуда колебания снежинки (px холста); дождь, град и картинки не колеблются. */
    fun sway(mode: Int, d: Int): Float = if (mode == MODE_SNOW) 14f * layerScale(d) else 0f

    /** Наибольшее удаление частицы от своей опорной точки (px): размер плюс колебание. */
    fun extent(mode: Int, lengthPct: Float, d: Int): Float = size(mode, lengthPct, d) + sway(mode, d)

    /**
     * Шаг ячейки (px). Зависит только от вида и глубины, НЕ от «Длины» - поэтому рост длины не меняет сетку и фазу.
     * «Свой дождь» шагает как дождь.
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
 *
 * 0.9.2: расширение x (8 значений) делится по индексам, все поля сохраняются при смене цвета и при смене вида:
 * x0..x3 - цвет; x4 - не используется (0); x5 - «Разный размер» 0/1; x6 - разброс размера, %; x7 - размер картинки, %.
 */
object PrecipStyle {
    const val CUSTOM = 3
    /** Цвет «Свой» до выбора: как пресет «Голубой». */
    const val DEFAULT_RGB = 0x7DD0FF
    /** Индексы расширения: см. описание объекта. */
    const val X_RANDOM = 5
    const val X_SPREAD = 6
    const val X_SIZE = 7

    fun colorIndex(e: Effect): Int = e.p.getOrElse(7) { 1f }.let { if (it.isFinite()) round(it).toInt() else 1 }

    fun isCustom(e: Effect): Boolean = colorIndex(e) == CUSTOM

    /** Вид осадков эффекта (p0): 0 дождь, 1 снег, 2 град, 3 «Свой дождь». */
    fun mode(e: Effect): Int = PrecipMath.mode(e.p.getOrElse(0) { 0f })

    /** Свой цвет эффекта как 0xRRGGBB (без флага - [DEFAULT_RGB]). */
    fun rgb(e: Effect): Int {
        if (e.x.getOrElse(3) { 0f } <= 0.5f) return DEFAULT_RGB
        return (channel(e.x.getOrElse(0) { 0f }) shl 16) or (channel(e.x.getOrElse(1) { 0f }) shl 8) or channel(e.x.getOrElse(2) { 0f })
    }

    /** Эффект со своим цветом [rgb] (0xRRGGBB): вид цвета - «Свой»; каналы и флаг пишутся в x0..x3, остальное x не трогается. */
    fun withRgb(e: Effect, rgb: Int): Effect {
        val c = rgb and 0xFFFFFF
        val p = List(EffectTracks.PARAMS) { i -> if (i == 7) CUSTOM.toFloat() else e.p.getOrElse(i) { 0f } }
        val x = List(EffectMath.EXTRA) { i ->
            when (i) {
                0 -> ((c shr 16) and 0xFF) / 255f
                1 -> ((c shr 8) and 0xFF) / 255f
                2 -> (c and 0xFF) / 255f
                3 -> 1f
                else -> e.x.getOrElse(i) { 0f }
            }
        }
        return e.copy(p = p, x = x)
    }

    /** Вид осадков [mode]; для «Своего дождя» без размера задаётся размер по умолчанию (см. [sizePct]). */
    fun withMode(e: Effect, mode: Int): Effect {
        val m = PrecipMath.mode(mode.toFloat())
        val p = List(EffectTracks.PARAMS) { i -> if (i == 0) m.toFloat() else e.p.getOrElse(i) { 0f } }
        val out = e.copy(p = p)
        return if (m == PrecipMath.MODE_CUSTOM && (e.x.getOrElse(X_SIZE) { 0f } <= 0f)) withCustom(out, size = PrecipMath.CUSTOM_SIZE_DEFAULT) else out
    }

    /** Поля «Своего дождя»: случайный размер [random], разброс [spread] (%), размер [size] (%); не заданные не меняются. */
    fun withCustom(e: Effect, random: Boolean? = null, spread: Float? = null, size: Float? = null): Effect {
        val x = List(EffectMath.EXTRA) { i ->
            when (i) {
                X_RANDOM -> random?.let { if (it) 1f else 0f } ?: e.x.getOrElse(i) { 0f }
                X_SPREAD -> spread?.let { it.coerceIn(0f, PrecipMath.CUSTOM_SPREAD_MAX) } ?: e.x.getOrElse(i) { 0f }
                X_SIZE -> size?.let { it.coerceIn(5f, 100f) } ?: e.x.getOrElse(i) { 0f }
                else -> e.x.getOrElse(i) { 0f }
            }
        }
        return e.copy(x = x)
    }

    /** «Размер, %» картинки: 0 или нет значения - размер по умолчанию. */
    fun sizePct(e: Effect): Float {
        val v = e.x.getOrElse(X_SIZE) { 0f }
        return if (!v.isFinite() || v <= 0f) PrecipMath.CUSTOM_SIZE_DEFAULT else v.coerceIn(5f, 100f)
    }

    /** «Разный размер» картинки. */
    fun randomSize(e: Effect): Boolean = e.x.getOrElse(X_RANDOM) { 0f } >= 0.5f

    /** Разброс размера, %, 0..90. */
    fun spreadPct(e: Effect): Float = e.x.getOrElse(X_SPREAD) { 0f }.let { if (it.isFinite()) it.coerceIn(0f, PrecipMath.CUSTOM_SPREAD_MAX) else 0f }

    /**
     * Расширение из файла: до [EffectMath.EXTRA] значений; x0..x3 зажаты в 0..1, x4 не используется (0), x5 - 0/1,
     * x6 - 0..90, x7 - 0..100; мусор - 0. Пусто, если не задано.
     */
    fun sanitize(raw: List<Float>): List<Float> {
        if (raw.isEmpty()) return emptyList()
        return List(EffectMath.EXTRA) { i ->
            val v = raw.getOrElse(i) { 0f }.takeIf { it.isFinite() } ?: 0f
            when (i) {
                0, 1, 2, 3 -> v.coerceIn(0f, 1f)
                X_RANDOM -> if (v >= 0.5f) 1f else 0f
                X_SPREAD -> v.coerceIn(0f, PrecipMath.CUSTOM_SPREAD_MAX)
                X_SIZE -> v.coerceIn(0f, 100f)
                else -> 0f
            }
        }
    }

    private fun channel(v: Float): Int = if (v.isFinite()) (v.coerceIn(0f, 1f) * 255f).roundToInt() else 0
}

/**
 * 0.9.2: PNG-спрайт «Своего дождя». Текстура картинки - id [BASE] + ключ 24 бита от имени файла (FNV-1a). Ключ лежит в
 * записи эффекта (x4 у [EffectMath.records]) как float: 24 бита точно помещаются в float (до 2^24), поэтому обратно
 * читается без потерь ([fromFloat]). Коллизия двух файлов ~1e-7 на пару - тогда оба рисуются одной картинкой.
 * Диапазон id 1.6B..1.6167B свободен (FormTex растёт от 1.5B, CelRender - от 1.7B).
 */
object PrecipSprite {
    const val BASE = 1_600_000_000
    const val KEY_MAX = 0xFFFFFF

    fun key(file: String): Int {
        var h = -2128831035   // FNV offset basis (32 бит)
        for (ch in file) { h = (h xor ch.code) * 16777619 }
        val k = (h xor (h ushr 24)) and KEY_MAX
        return if (k == 0) 1 else k
    }

    fun id(key: Int): Int = BASE + key

    /** Ключ для записи эффекта: float с точным целым (0..2^24). */
    fun toFloat(key: Int): Float = key.coerceIn(0, KEY_MAX).toFloat()

    /** Ключ из записи эффекта; 0 - картинки нет. */
    fun fromFloat(v: Float): Int = if (v.isFinite()) round(v).toInt().coerceIn(0, KEY_MAX) else 0
}
