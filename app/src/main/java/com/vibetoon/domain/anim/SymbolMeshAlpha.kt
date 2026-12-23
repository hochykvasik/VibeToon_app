package com.vibetoon.domain.anim

/**
 * 0.8.32: автосетка экземпляра символа. Рамка экземпляра - во весь холст, поэтому сетка «по контуру» раньше не
 * находила альфу экземпляра (у него нет своей текстуры - показывается форма символа) и строилась равномерной на весь
 * холст (рот-символ получал сетку во весь кадр). Теперь альфа берётся из показанной формы символа: обрезанная форма
 * лежит в под-прямоугольнике [rect] квадрата экземпляра (x, y, w, h в долях, как [com.vibetoon.domain.project.SymbolFormCache.Entry.rect]);
 * она вписывается в карту альфы всего экземпляра, и сетка идёт по настоящему непрозрачному контуру. Нет альфы формы -
 * сетка по прямоугольнику формы (её непрозрачной рамке), а не по всему холсту.
 */
object SymbolMeshAlpha {
    /** Большая сторона карты альфы экземпляра. */
    const val MAX_SIDE = 256

    /** Размер карты для экземпляра [lw]×[lh] px. */
    fun size(lw: Int, lh: Int): Pair<Int, Int> {
        val w = lw.coerceAtLeast(1); val h = lh.coerceAtLeast(1)
        return if (w >= h) MAX_SIDE to (MAX_SIDE.toLong() * h / w).toInt().coerceAtLeast(1)
        else (MAX_SIDE.toLong() * w / h).toInt().coerceAtLeast(1) to MAX_SIDE
    }

    /**
     * Карта альфы экземпляра (ow×oh байт, без заголовка): форма [src] (aw×ah, может быть null - тогда весь [rect]
     * непрозрачен) в под-прямоугольнике [rect]; вне его - 0. null - прямоугольник пуст или неверен.
     */
    fun embed(src: ByteArray?, aw: Int, ah: Int, rect: FloatArray, ow: Int, oh: Int): ByteArray? {
        if (rect.size < 4 || ow <= 0 || oh <= 0) return null
        val rx = rect[0]; val ry = rect[1]; val rw = rect[2]; val rh = rect[3]
        if (!(rw > 0f && rh > 0f) || !rx.isFinite() || !ry.isFinite()) return null
        val useSrc = src != null && aw > 0 && ah > 0 && src.size >= aw * ah
        val out = ByteArray(ow * oh)
        var any = false
        for (y in 0 until oh) {
            val v = (y + 0.5f) / oh
            val sv = (v - ry) / rh
            if (sv < 0f || sv >= 1f) continue
            val sy = if (useSrc) (sv * ah).toInt().coerceIn(0, ah - 1) else 0
            for (x in 0 until ow) {
                val u = (x + 0.5f) / ow
                val su = (u - rx) / rw
                if (su < 0f || su >= 1f) continue
                val a = if (useSrc) src!![sy * aw + (su * aw).toInt().coerceIn(0, aw - 1)] else 0xFF.toByte()
                out[y * ow + x] = a
                if (a.toInt() != 0) any = true
            }
        }
        return if (any) out else null
    }

    /** 0.8.39: одна поза символа для объединённой карты альфы всех поз (контур автосетки не режет широкие позы). */
    class Pose(val src: ByteArray?, val aw: Int, val ah: Int, val rect: FloatArray)

    /**
     * 0.8.39 / 0.8.40: объединённая карта альфы нескольких поз символа (попиксельный максимум 0..255) с опциональным
     * расширением контура [dilatePx] для риговых многопозовых символов (жесты рук, артикуляция), чтобы при переключении
     * поз края пальцев и контура не выходили за треугольники автосетки.
     */
    fun embedMany(poses: List<Pose>, ow: Int, oh: Int, dilatePx: Int = 0): ByteArray? {
        if (poses.isEmpty() || ow <= 0 || oh <= 0) return null
        val base = if (poses.size == 1) {
            val p = poses[0]
            embed(p.src, p.aw, p.ah, p.rect, ow, oh)
        } else {
            var acc: ByteArray? = null
            for (p in poses) {
                val cur = embed(p.src, p.aw, p.ah, p.rect, ow, oh) ?: continue
                val dst = acc
                if (dst == null) {
                    acc = cur
                } else {
                    for (i in dst.indices) {
                        val a = dst[i].toInt() and 0xFF
                        val b = cur[i].toInt() and 0xFF
                        if (b > a) dst[i] = b.toByte()
                    }
                }
            }
            acc
        } ?: return null
        return if (dilatePx > 0) dilate(base, ow, oh, dilatePx) else base
    }

    /** Разделимое морфологическое расширение карты альфы на [radiusPx] пикселей (быстрый max-фильтр по X и по Y). */
    fun dilate(src: ByteArray, w: Int, h: Int, radiusPx: Int): ByteArray {
        val r = radiusPx.coerceIn(0, 16)
        if (r == 0 || w <= 0 || h <= 0 || src.size < w * h) return src
        val tmp = ByteArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var mx = 0
                val x0 = (x - r).coerceAtLeast(0); val x1 = (x + r).coerceAtMost(w - 1)
                for (xx in x0..x1) {
                    val v = src[row + xx].toInt() and 0xFF
                    if (v > mx) mx = v
                }
                tmp[row + x] = mx.toByte()
            }
        }
        val out = ByteArray(w * h)
        for (x in 0 until w) {
            for (y in 0 until h) {
                var mx = 0
                val y0 = (y - r).coerceAtLeast(0); val y1 = (y + r).coerceAtMost(h - 1)
                for (yy in y0..y1) {
                    val v = tmp[yy * w + x].toInt() and 0xFF
                    if (v > mx) mx = v
                }
                out[y * w + x] = mx.toByte()
            }
        }
        return out
    }

    /** Заголовок карты альфы, как у RenderNative.layerAlpha: ширина и высота (int32 LE), затем байты. */
    fun withHeader(alpha: ByteArray, w: Int, h: Int): ByteArray {
        val out = ByteArray(8 + alpha.size)
        for (k in 0 until 4) { out[k] = (w ushr (8 * k)).toByte(); out[4 + k] = (h ushr (8 * k)).toByte() }
        alpha.copyInto(out, 8)
        return out
    }

    /** Разбор карты с заголовком: (ширина, высота, байты) или null. */
    fun parse(bytes: ByteArray?): Triple<Int, Int, ByteArray>? {
        if (bytes == null || bytes.size < 9) return null
        fun i32(o: Int) = (bytes[o].toInt() and 0xFF) or ((bytes[o + 1].toInt() and 0xFF) shl 8) or ((bytes[o + 2].toInt() and 0xFF) shl 16) or ((bytes[o + 3].toInt() and 0xFF) shl 24)
        val w = i32(0); val h = i32(4)
        if (w <= 0 || h <= 0 || bytes.size < 8L + w.toLong() * h) return null
        return Triple(w, h, bytes.copyOfRange(8, 8 + w * h))
    }
}
