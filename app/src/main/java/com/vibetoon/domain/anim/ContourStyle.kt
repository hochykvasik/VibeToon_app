package com.vibetoon.domain.anim

/**
 * 0.7.3: настройки «Контурного градиента», которых нет среди 8 параметров эффекта (ключи параметров - только p0..p7):
 * сторона контура (внутри / снаружи / с обеих сторон), течение цветов (волной вдоль контура / по очереди всем контуром)
 * и свои цвета (палитра «Свои цвета», от 2 до 5 цветов).
 *
 * Хранятся в [Effect.x] (8 чисел, сохраняются в project.json как "x") и идут в запись шейдера после времени:
 * запись = [тип, p0..p7, время, x0..x7] ([EffectMath.RECORD] = 18), в шейдере - uP2 (x0..x3) и uP3 (x4..x7).
 * Раскладка x: 0 - сторона, 1 - течение, 2 - число своих цветов, 3..7 - цвета 0xRRGGBB (целое число в float - точно:
 * 24 бита помещаются в мантиссу float, шейдер читает их в highp и раскладывает побитово).
 *
 * У старых проектов x пустой: сторона «Внутри», течение «Волной», своих цветов нет - эффект выглядит как в 0.6.4.
 * Формулы [mixCustom], [sequenceT], [insideWeight], [outsideWeight] повторяют шейдер (kFragFx, uMode 27) - для тестов.
 */
object ContourStyle {
    const val SIDE_INSIDE = 0; const val SIDE_OUTSIDE = 1; const val SIDE_BOTH = 2
    val SIDES = listOf("Внутри", "Снаружи", "Оба")
    const val FLOW_WAVE = 0; const val FLOW_SEQUENCE = 1
    val FLOWS = listOf("Волной", "По очереди")
    const val MIN_COLORS = 2; const val MAX_COLORS = 5
    /** Индекс палитры «Свои цвета» в [EffectMath.PALETTES]. */
    const val PALETTE_CUSTOM = 5
    /** Свои цвета при первом выборе палитры: коралловый, жёлтый, бирюзовый. */
    val DEFAULT_COLORS = listOf(0xFF5252, 0xFFD740, 0x18FFFF)

    const val X_SIDE = 0; const val X_FLOW = 1; const val X_COUNT = 2; const val X_COLORS = 3

    fun applies(e: Effect): Boolean = e.type == EffectMath.CONTOUR_GRADIENT

    fun side(e: Effect): Int = e.x.getOrElse(X_SIDE) { 0f }.let { if (it.isFinite()) kotlin.math.round(it).toInt().coerceIn(0, 2) else 0 }
    fun flow(e: Effect): Int = e.x.getOrElse(X_FLOW) { 0f }.let { if (it.isFinite()) kotlin.math.round(it).toInt().coerceIn(0, 1) else 0 }
    fun custom(e: Effect): Boolean = kotlin.math.round(e.p.getOrElse(4) { 0f }).toInt() == PALETTE_CUSTOM

    /** Свои цвета эффекта (0xRRGGBB), 0..5 штук. */
    fun colors(e: Effect): List<Int> {
        val n = e.x.getOrElse(X_COUNT) { 0f }.let { if (it.isFinite()) kotlin.math.round(it).toInt().coerceIn(0, MAX_COLORS) else 0 }
        return List(n) { i -> unpack(e.x.getOrElse(X_COLORS + i) { 0f }) }
    }

    /** Цвета, которые видит пользователь у палитры «Свои цвета»: свои или (ещё не заданы) цвета по умолчанию. */
    fun shownColors(e: Effect): List<Int> = colors(e).takeIf { it.size >= MIN_COLORS } ?: DEFAULT_COLORS

    fun pack(rgb: Int): Float = (rgb and 0xFFFFFF).toFloat()
    fun unpack(v: Float): Int = if (!v.isFinite()) 0 else kotlin.math.round(v).toInt().coerceIn(0, 0xFFFFFF)

    /** Расширение эффекта: сторона, течение, цвета (обрезаются до [MAX_COLORS]). */
    fun extras(side: Int, flow: Int, colors: List<Int>): List<Float> {
        val c = colors.take(MAX_COLORS)
        return List(EffectMath.EXTRA) { i ->
            when (i) {
                X_SIDE -> side.coerceIn(0, 2).toFloat()
                X_FLOW -> flow.coerceIn(0, 1).toFloat()
                X_COUNT -> c.size.toFloat()
                else -> c.getOrNull(i - X_COLORS)?.let { pack(it) } ?: 0f
            }
        }
    }

    fun withSide(e: Effect, side: Int): Effect = if (!applies(e)) e else e.copy(x = extras(side, flow(e), colors(e)))
    fun withFlow(e: Effect, flow: Int): Effect = if (!applies(e)) e else e.copy(x = extras(side(e), flow, colors(e)))
    fun withColors(e: Effect, colors: List<Int>): Effect = if (!applies(e)) e else e.copy(x = extras(side(e), flow(e), colors))

    /** Палитра «Свои цвета»: если цветов ещё нет - ставятся [DEFAULT_COLORS], чтобы эффект сразу был виден. */
    fun ensureColors(e: Effect): Effect = if (!applies(e) || colors(e).size >= MIN_COLORS) e else withColors(e, DEFAULT_COLORS)

    /** Цвет [i] заменён на [rgb]; цвета ещё не заданы - сначала цвета по умолчанию. */
    fun setColor(e: Effect, i: Int, rgb: Int): Effect {
        val c = shownColors(e).toMutableList()
        if (i !in c.indices) return e
        c[i] = rgb and 0xFFFFFF
        return withColors(e, c)
    }

    /** Ещё один цвет (не больше [MAX_COLORS]): копия последнего с другим оттенком - видно, что цвет добавился. */
    fun addColor(e: Effect): Effect {
        val c = shownColors(e)
        if (c.size >= MAX_COLORS) return e
        val last = c.last()
        val next = ((last and 0xFF) shl 16) or (last shr 8 and 0xFFFF)   // r <- b, g <- r, b <- g: заметно другой цвет
        return withColors(e, c + (if (next == last) 0xFFFFFF - last else next))
    }

    /** Убрать цвет [i] (не меньше [MIN_COLORS]). */
    fun removeColor(e: Effect, i: Int): Effect {
        val c = shownColors(e)
        if (c.size <= MIN_COLORS || i !in c.indices) return e
        return withColors(e, c.filterIndexed { k, _ -> k != i })
    }

    /** Чтение из project.json: только у «Контурного градиента», числа в пределах (мусор и NaN - значения по умолчанию). */
    fun sanitize(type: Int, raw: List<Float>): List<Float> {
        if (type != EffectMath.CONTOUR_GRADIENT || raw.isEmpty()) return emptyList()
        val tmp = Effect(type, emptyList(), x = raw)
        val n = raw.getOrElse(X_COUNT) { 0f }.let { if (it.isFinite()) kotlin.math.round(it).toInt().coerceIn(0, MAX_COLORS) else 0 }
        return extras(side(tmp), flow(tmp), List(n) { i -> unpack(raw.getOrElse(X_COLORS + i) { 0f }) })
    }

    // ---- те же формулы, что в шейдере ----

    private fun ch(rgb: Int, shift: Int) = ((rgb shr shift) and 0xFF) / 255f

    /**
     * Свои цвета по кругу (конец переходит в начало без шва): [t] 0..1 вдоль контура, цвета делят круг поровну, между
     * соседними - плавный переход. Возвращает r, g, b (0..1).
     */
    fun mixCustom(colors: List<Int>, t: Float): FloatArray {
        if (colors.isEmpty()) return floatArrayOf(0f, 0f, 0f)
        val n = colors.size
        val f = (t - kotlin.math.floor(t)) * n
        val i = kotlin.math.floor(f).toInt().coerceIn(0, n - 1)
        val a = f - i
        val w = a * a * (3f - 2f * a)   // smoothstep: цвет держится в середине своей доли
        val c0 = colors[i]; val c1 = colors[(i + 1) % n]
        return floatArrayOf(
            ch(c0, 16) + (ch(c1, 16) - ch(c0, 16)) * w,
            ch(c0, 8) + (ch(c1, 8) - ch(c0, 8)) * w,
            ch(c0, 0) + (ch(c1, 0) - ch(c0, 0)) * w
        )
    }

    /**
     * Положение на палитре: «Волной» - угол вокруг центра x повторов + сдвиг + скорость x время (все цвета сразу бегут
     * по контуру); «По очереди» - без угла: весь контур одного цвета, цвета сменяют друг друга по сдвигу и времени.
     */
    fun paletteT(flow: Int, angleTurns: Float, repeats: Float, shift: Float, speed: Float, time: Float): Float =
        if (flow == FLOW_SEQUENCE) shift + speed * time else angleTurns * repeats.coerceIn(1f, 8f) + shift + speed * time

    /** Внутренняя полоса: 1 у края рисунка, 0 глубже ширины ([blurredAlpha] - альфа, размытая на ширину). */
    fun insideWeight(alpha: Float, blurredAlpha: Float, fullFill: Boolean): Float =
        if (alpha <= 0.0001f) 0f else if (fullFill) 1f else ((1f - blurredAlpha) * 2f).coerceIn(0f, 1f)

    /** Внешняя полоса: 1 у края рисунка, 0 дальше ширины. Ложится ПОД рисунок (видна там, где рисунка нет). */
    fun outsideWeight(blurredAlpha: Float): Float = (blurredAlpha * 2f).coerceIn(0f, 1f)

    /** Итог пикселя (premultiplied r, g, b, a): внутренняя часть [inner] поверх внешней полосы [glow] (оба premultiplied). */
    fun under(inner: FloatArray, glow: FloatArray): FloatArray = FloatArray(4) { i -> inner[i] + glow[i] * (1f - inner[3]) }
}
