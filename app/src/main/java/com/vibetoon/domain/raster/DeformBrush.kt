package com.vibetoon.domain.raster

import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 0.8.1: кисти деформации режима рисования (как особые кисти ibisPaint) - прямо по пикселям слоя, без сетки (Mesh).
 *
 * Режимы: «Сжатие» тянет содержимое к центру кисти, «Расширение» раздувает от центра, «Толкание» везёт участок по ходу
 * мазка, «Вихрь» закручивает. Внутри круга кисти считается локальное поле смещений с мягким спадом к краю; сила - от
 * ползунка и нажима пера.
 *
 * Без накопления размытия: мазок не пересэмплирует уже искажённые пиксели шаг за шагом (каждый шаг - ещё одно
 * билинейное размытие). Вместо этого копится поле смещений D (для каждого пикселя - откуда брать цвет в ИСХОДНОМ
 * рисунке до мазка), шаги кисти составляются в поле: D'(p) = s(p) + D(p + s(p)), а показ - одна выборка из исходника.
 * Поле хранится плитками 64×64 только там, где кисть прошла, в фиксированной точке 1/32 пикселя (ShortArray): у слоя
 * 2048² мазок по всему рисунку занимает 16 МБ, обычный мазок - сотни КБ. Всё считается на процессоре: одинаково на
 * Mali, Adreno и PowerVR, без шейдеров и чтения текстур посреди мазка.
 *
 * Пиксели - RGBA premultiplied (как отдаёт GL-снимок слоя), билинейная выборка по premultiplied-каналам корректна по
 * краям прозрачности. Чистые функции и класс сессии - unit-тест (Release081DrawingModeTest).
 */
object DeformBrush {
    enum class Mode(val id: Int, val ru: String) {
        PINCH(0, "Сжатие"), EXPAND(1, "Расширение"), PUSH(2, "Толкание"), TWIRL(3, "Вихрь");
        companion object { fun of(id: Int): Mode = entries.firstOrNull { it.id == id } ?: PINCH }
    }

    const val TILE = 64
    /** Фиксированная точка поля: 1/32 пикселя, предел ±[MAX_SHIFT] пикселей. */
    const val SCALE = 32f
    const val MAX_SHIFT = 1000f
    const val MIN_RADIUS = 2f
    const val MAX_RADIUS = 400f
    /** Доля расстояния до центра за один шаг «Сжатия»/«Расширения» при силе 1 (в центре спада). */
    const val PINCH_RATE = 0.08f
    /** Угол «Вихря» за шаг при силе 1 в центре кисти, радианы. */
    const val TWIRL_RATE = 0.10f

    /** Шаг кисти вдоль мазка в пикселях слоя: пятая часть радиуса - ровно, без «бусин». */
    fun spacing(r: Float): Float = max(1f, r * 0.2f)

    /** Мягкий спад: 1 в центре, 0 на краю круга (smoothstep). */
    fun falloff(d: Float, r: Float): Float {
        if (r <= 0f || !d.isFinite() || d >= r) return 0f
        val t = 1f - d / r
        return t * t * (3f - 2f * t)
    }

    /** Сила шага: ползунок (0..1) × нажим пера; палец и перо без датчика - нажим 1. */
    fun strength(base: Float, pressure: Float): Float {
        val p = if (!pressure.isFinite() || pressure <= 0f) 1f else pressure.coerceIn(0.05f, 1f)
        val b = if (base.isFinite()) base.coerceIn(0f, 1f) else 0f
        return b * p
    }

    /** Прямоугольник пикселей, который может изменить шаг кисти; null - кисть целиком вне слоя. */
    fun rect(w: Int, h: Int, cx: Float, cy: Float, r: Float): IRect? {
        if (w <= 0 || h <= 0 || !cx.isFinite() || !cy.isFinite() || !r.isFinite() || r <= 0f) return null
        val x0 = max(0, floor(cx - r).toInt())
        val x1 = min(w - 1, floor(cx + r).toInt())
        val y0 = max(0, floor(cy - r).toInt())
        val y1 = min(h - 1, floor(cy + r).toInt())
        if (x0 > x1 || y0 > y1) return null
        return IRect(x0, y0, x1 - x0 + 1, y1 - y0 + 1)
    }

    /**
     * Смещение выборки s(p) для точки (px, py) в шаге кисти: цвет точки берётся из p + s. [k] - сила шага,
     * ([dirX], [dirY]) - сдвиг пальца за шаг (только «Толкание»). false - точка вне круга (смещения нет).
     */
    fun step(mode: Mode, px: Float, py: Float, cx: Float, cy: Float, r: Float, k: Float, dirX: Float, dirY: Float, out: FloatArray): Boolean {
        val dx = px - cx; val dy = py - cy
        val f = falloff(hypot(dx, dy), r)
        if (f <= 0f || k <= 0f) return false
        when (mode) {
            // точка показывает то, что было дальше от центра: содержимое стягивается к центру
            Mode.PINCH -> { val a = PINCH_RATE * k * f; out[0] = dx * a; out[1] = dy * a }
            // точка показывает то, что было ближе к центру: содержимое раздувается
            Mode.EXPAND -> { val a = -PINCH_RATE * k * f; out[0] = dx * a; out[1] = dy * a }
            // цвет берётся «сзади» по ходу пальца: участок едет за мазком
            Mode.PUSH -> { val a = -k * f; out[0] = dirX * a; out[1] = dirY * a }
            Mode.TWIRL -> {
                val ang = TWIRL_RATE * k * f
                val c = cos(ang); val s = sin(ang)
                out[0] = dx * c - dy * s - dx; out[1] = dx * s + dy * c - dy
            }
        }
        return out[0] != 0f || out[1] != 0f
    }

    /**
     * Мазок кистью деформации по снимку слоя [src] (RGBA premultiplied с отступом [off], размер [w]×[h]; не меняется).
     * [dab] копит поле смещений, [render] пишет результат в рабочий буфер того же формата.
     */
    class Session(private val src: ByteArray, private val off: Int, val w: Int, val h: Int) {
        private val tilesX = (w + TILE - 1) / TILE
        private val tilesY = (h + TILE - 1) / TILE
        private val tiles = arrayOfNulls<ShortArray>(max(0, tilesX * tilesY))
        /** Выделено плиток поля (для оценки памяти в тестах и логах). */
        var tileCount = 0
            private set
        private var tmp = FloatArray(0)
        private val v = FloatArray(2)
        private val d = FloatArray(2)

        init { require(w > 0 && h > 0 && src.size >= off + w * h * 4) { "bad layer snapshot" } }

        /** Смещение поля в пикселе (ix, iy) (за краем - ближайший пиксель края). */
        fun shiftAt(ix: Int, iy: Int, out: FloatArray) {
            val x = ix.coerceIn(0, w - 1); val y = iy.coerceIn(0, h - 1)
            val t = tiles[(y / TILE) * tilesX + x / TILE]
            if (t == null) { out[0] = 0f; out[1] = 0f; return }
            val i = ((y % TILE) * TILE + x % TILE) * 2
            out[0] = t[i] / SCALE; out[1] = t[i + 1] / SCALE
        }

        /** Билинейное поле в дробной точке (координаты - индексы пикселей). */
        private fun fieldAt(fx: Float, fy: Float, out: FloatArray) {
            val x0 = floor(fx).toInt(); val y0 = floor(fy).toInt()
            val ax = fx - x0; val ay = fy - y0
            var sx = 0f; var sy = 0f
            shiftAt(x0, y0, d); sx += d[0] * (1 - ax) * (1 - ay); sy += d[1] * (1 - ax) * (1 - ay)
            shiftAt(x0 + 1, y0, d); sx += d[0] * ax * (1 - ay); sy += d[1] * ax * (1 - ay)
            shiftAt(x0, y0 + 1, d); sx += d[0] * (1 - ax) * ay; sy += d[1] * (1 - ax) * ay
            shiftAt(x0 + 1, y0 + 1, d); sx += d[0] * ax * ay; sy += d[1] * ax * ay
            out[0] = sx; out[1] = sy
        }

        private fun put(x: Int, y: Int, sx: Float, sy: Float) {
            val ti = (y / TILE) * tilesX + x / TILE
            var t = tiles[ti]
            if (t == null) {
                if (sx == 0f && sy == 0f) return
                t = ShortArray(TILE * TILE * 2); tiles[ti] = t; tileCount++
            }
            val i = ((y % TILE) * TILE + x % TILE) * 2
            t[i] = (sx.coerceIn(-MAX_SHIFT, MAX_SHIFT) * SCALE).toInt().toShort()
            t[i + 1] = (sy.coerceIn(-MAX_SHIFT, MAX_SHIFT) * SCALE).toInt().toShort()
        }

        /**
         * Один шаг кисти с центром ([cx], [cy]) и радиусом [r] (пиксели слоя). Возвращает изменённый прямоугольник
         * или null. Новые значения сначала считаются во временный буфер (переиспользуется), чтобы выборка D(p + s)
         * шла по полю до шага.
         */
        fun dab(mode: Mode, cx: Float, cy: Float, r: Float, k: Float, dirX: Float = 0f, dirY: Float = 0f): IRect? {
            if (!k.isFinite() || k <= 0f || !dirX.isFinite() || !dirY.isFinite()) return null
            val rr = r.coerceIn(MIN_RADIUS, MAX_RADIUS)
            val rc = rect(w, h, cx, cy, rr) ?: return null
            val n = rc.w * rc.h * 2
            if (tmp.size < n) tmp = FloatArray(n)
            var any = false
            var i = 0
            for (y in rc.y until rc.y + rc.h) for (x in rc.x until rc.x + rc.w) {
                if (!step(mode, x + 0.5f, y + 0.5f, cx, cy, rr, k, dirX, dirY, v)) { tmp[i] = Float.NaN; i += 2; continue }
                fieldAt(x + v[0], y + v[1], d)
                tmp[i] = v[0] + d[0]; tmp[i + 1] = v[1] + d[1]
                any = true
                i += 2
            }
            if (!any) return null
            i = 0
            for (y in rc.y until rc.y + rc.h) for (x in rc.x until rc.x + rc.w) {
                if (!tmp[i].isNaN()) put(x, y, tmp[i], tmp[i + 1])
                i += 2
            }
            return rc
        }

        /** Пишет участок [rc] результата (одна выборка из исходника по полю) в [dst] (тот же формат, отступ [dstOff]). */
        fun render(dst: ByteArray, dstOff: Int, rc: IRect) {
            val x0 = max(0, rc.x); val y0 = max(0, rc.y)
            val x1 = min(w, rc.x + rc.w); val y1 = min(h, rc.y + rc.h)
            if (x0 >= x1 || y0 >= y1 || dst.size < dstOff + w * h * 4) return
            for (y in y0 until y1) {
                var x = x0
                while (x < x1) {
                    val t = tiles[(y / TILE) * tilesX + x / TILE]
                    val tileEnd = min(x1, (x / TILE + 1) * TILE)
                    if (t == null) {
                        // плитки нет - поле нулевое: пиксели исходника как есть
                        System.arraycopy(src, off + (y * w + x) * 4, dst, dstOff + (y * w + x) * 4, (tileEnd - x) * 4)
                        x = tileEnd; continue
                    }
                    val row = (y % TILE) * TILE
                    while (x < tileEnd) {
                        val i = (row + x % TILE) * 2
                        val o = dstOff + (y * w + x) * 4
                        if (t[i].toInt() == 0 && t[i + 1].toInt() == 0) {
                            val s = off + (y * w + x) * 4
                            dst[o] = src[s]; dst[o + 1] = src[s + 1]; dst[o + 2] = src[s + 2]; dst[o + 3] = src[s + 3]
                        } else sample(x + t[i] / SCALE, y + t[i + 1] / SCALE, dst, o)
                        x++
                    }
                }
            }
        }

        /** Билинейная выборка исходника в точке (индексы пикселей); за краем слоя - прозрачно. */
        private fun sample(fx: Float, fy: Float, dst: ByteArray, o: Int) {
            val x0 = floor(fx).toInt(); val y0 = floor(fy).toInt()
            val ax = fx - x0; val ay = fy - y0
            val w00 = (1 - ax) * (1 - ay); val w10 = ax * (1 - ay); val w01 = (1 - ax) * ay; val w11 = ax * ay
            val a = (px(x0, y0, 3) * w00 + px(x0 + 1, y0, 3) * w10 + px(x0, y0 + 1, 3) * w01 + px(x0 + 1, y0 + 1, 3) * w11 + 0.5f).toInt().coerceIn(0, 255)
            for (c in 0..2) {
                val v = px(x0, y0, c) * w00 + px(x0 + 1, y0, c) * w10 + px(x0, y0 + 1, c) * w01 + px(x0 + 1, y0 + 1, c) * w11
                dst[o + c] = (v + 0.5f).toInt().coerceIn(0, a).toByte()   // premultiplied: цвет не ярче альфы
            }
            dst[o + 3] = a.toByte()
        }

        private fun px(x: Int, y: Int, c: Int): Float =
            if (x < 0 || y < 0 || x >= w || y >= h) 0f else (src[off + (y * w + x) * 4 + c].toInt() and 0xFF).toFloat()
    }
}
