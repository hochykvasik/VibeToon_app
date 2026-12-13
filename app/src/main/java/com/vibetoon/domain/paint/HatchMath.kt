package com.vibetoon.domain.paint

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 0.8.19: процедурная штриховка в координатах штриха - эталон на CPU для блока `uGrainMode >= 6` шейдера штампа
 * (render/Paint.cpp, kDabFrag; формулы совпадают строка в строку). Нужна тестам: штрих из [DabStroker] растрируется
 * здесь так же, как на GPU, и проверяется, что линии «═» не рвутся на поворотах, штрихи «║» рисуются ровно по одному,
 * а перекрёстная сетка изгибается вместе со штрихом.
 *
 * Координаты пикселя - в осях штампа без сплющивания: [qx] - вдоль движения, [qy] - поперёк (px); [arc] - путь от
 * начала штриха до центра штампа (px, поле [DabStroker.ARC]); [prs] - нажим 0..1 ([DabStroker.PRESSURE]).
 */
object HatchMath {
    /** Шаг штампов радиуса [r] при базовом интервале [base] - как [BrushMath.effectiveSpacing] у штриховщика. */
    fun step(r: Float, base: Float): Float {
        val rr = max(r, 0.5f)
        return max(2f * rr * (base * (1f + rr / 300f)).coerceIn(base, max(base, 0.4f)), 1f)
    }

    /** Период линий (px) при масштабе зерна [grainScale]. */
    fun period(grainScale: Float): Float = max(GrainGl.HATCH_PERIOD * grainScale, 2f)

    /** Полуширина квада штампа штриховки по оси движения (px) - вершинный шейдер (uHatchQuad). */
    fun quadHalf(r: Float, base: Float, grainScale: Float): Float {
        val rr = max(r, 0.5f)
        return min(0.5f * step(rr, base) + 0.3f * period(grainScale) + 0.15f * rr + 2.5f, rr + 1.5f)
    }

    private fun fract(v: Float) = v - floor(v)
    private fun c01(v: Float) = v.coerceIn(0f, 1f)
    private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

    /** hash11 шейдера. */
    fun hash11(n: Float): Float = fract((sin(n * 127.1f + 311.7f) * 43758.5453f))

    /**
     * Покрытие 0..1 пикселя ([qx], [qy]) штампом штриховки режима [mode] ([GrainGl.GL_HATCH_ALONG]..[GrainGl.GL_HATCH_CROSS]).
     * Вне квада штампа ([quadHalf]) - 0, как на GPU.
     */
    fun alpha(mode: Int, qx: Float, qy: Float, r: Float, arc: Float, prs: Float, grainScale: Float, base: Float): Float {
        val rr = max(r, 0.5f)
        if (abs(qx) > quadHalf(rr, base, grainScale) || abs(qy) > rr + 1.5f) return 0f
        val p = period(grainScale)
        val stp = step(rr, base)
        val hs = 0.5f * stp
        val mg = 0.15f * abs(qy) + 1f
        val own = c01(qx + hs + mg + 0.5f) * c01(hs + mg + 0.5f - qx)
        val edge = c01(rr + 0.5f - abs(qy))
        val pr = prs.coerceIn(0f, 1f)
        return when (mode) {
            GrainGl.GL_HATCH_ALONG -> {
                val t = qy / p
                val k = floor(t)
                val d = abs(fract(t) - 0.5f) * p
                val hw = max(p * 0.19f * mix(0.5f, 1f, pr) * (0.85f + 0.3f * hash11(k + 7f)), 0.45f)
                val start = hash11(k + 3f) * min(rr * 0.5f, 2f * p)
                c01(hw + 0.5f - d) * (0.8f + 0.2f * hash11(k)) * c01(arc + qx - start + 0.5f) * own * edge
            }
            GrainGl.GL_HATCH_ACROSS -> {
                var h = 0f
                val m0 = ceil((arc - hs) / p - 0.5f)
                for (i in 0 until 16) {
                    val m = m0 + i
                    val c = (m + 0.5f) * p - arc
                    if (c >= hs) break
                    val len = rr * (0.8f + 0.2f * hash11(m))
                    val tv = c01(abs(qy) / len)
                    val hw = max(p * 0.18f * mix(0.55f, 1f, pr) * (1f - 0.6f * tv * tv), 0.45f)
                    h = max(h, c01(hw + 0.5f - abs(qx - c)) * c01(len + 0.5f - abs(qy)))
                }
                h
            }
            GrainGl.GL_HATCH_CROSS -> {
                val u = arc + qx
                val p2 = p * 1.41421356f
                val d1 = abs(fract((u + qy) / p2) - 0.5f) * p
                val d2 = abs(fract((u - qy) / p2) - 0.5f) * p
                val hw = max(p * 0.14f * mix(0.55f, 1f, pr), 0.45f)
                max(c01(hw + 0.5f - d1), c01(hw + 0.5f - d2)) * own * edge
            }
            else -> 0f
        }
    }

    /**
     * Растр штриха [dabs] (штампы [DabStroker], поля ARC/PRESSURE заполнены) в сетку [w] x [h]: смешивание - максимум,
     * как у штриховок на GPU (в буфере мазка). Возвращает покрытие 0..1 построчно.
     */
    fun raster(mode: Int, dabs: FloatArray, w: Int, h: Int, grainScale: Float, base: Float): FloatArray {
        val out = FloatArray(w * h)
        val n = dabs.size / DabStroker.STRIDE
        for (i in 0 until n) {
            val o = i * DabStroker.STRIDE
            val x = dabs[o]; val y = dabs[o + 1]; val r = max(dabs[o + 2], 0.5f)
            val rot = dabs[o + DabStroker.ROT]
            val arc = dabs[o + DabStroker.ARC]; val prs = dabs[o + DabStroker.PRESSURE]
            val cs = kotlin.math.cos(rot); val sn = sin(rot)
            val ext = r + 2f
            val x0 = max(0, floor(x - ext).toInt()); val x1 = min(w - 1, ceil(x + ext).toInt())
            val y0 = max(0, floor(y - ext).toInt()); val y1 = min(h - 1, ceil(y + ext).toInt())
            for (py in y0..y1) for (px in x0..x1) {
                val dx = px + 0.5f - x; val dy = py + 0.5f - y
                val qx = cs * dx + sn * dy
                val qy = -sn * dx + cs * dy
                val a = alpha(mode, qx, qy, r, arc, prs, grainScale, base) * dabs[o + DabStroker.FLOW]
                val k = py * w + px
                if (a > out[k]) out[k] = a
            }
        }
        return out
    }
}
