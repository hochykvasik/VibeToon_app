package com.vibetoon.domain.anim

/**
 * 0.9.0: перспектива кости (чистая математика, без Android).
 *
 * Локальная система кости: начало в суставе (hx, hy), ось u вдоль кости (1 = длина кости), ось v поперёк кости
 * (центр кости - v = 0.5, полоса шириной в длину кости). Четыре угла перспективы - те же, что у слоя
 * ([PerspectiveMath], смещения в долях длины), поэтому нулевые смещения - тождественное отображение.
 *
 * Скининг: вершина сначала проходит перспективу своей кости в покое, затем позу кости (см. SceneBuilder.skinnedOffsets),
 * итог - сумма по весам. Кость без перспективы не меняет ничего.
 */
object BonePerspective {
    /** Короче - кость вырождена, перспектива не применяется. */
    private const val MIN_LENGTH = 1e-3f

    fun isIdentity(off: FloatArray?): Boolean = off == null || off.all { it == 0f }

    /** Точка (px, py) после перспективы кости [b] со смещениями углов [off] (8 чисел, доли длины). */
    fun map(px: Float, py: Float, b: BoneSeg, off: FloatArray?): Pair<Float, Float> {
        if (isIdentity(off) || off!!.size < PerspectiveMath.CORNERS * 2) return px to py
        return mapPrepared(px, py, b, PerspectiveMath.matrix(off))
    }

    fun mapPrepared(px: Float, py: Float, b: BoneSeg, matrix: FloatArray): Pair<Float, Float> {
        val len = b.length
        if (!(len > MIN_LENGTH)) return px to py
        val ex = (b.tx - b.hx) / len; val ey = (b.ty - b.hy) / len
        val qx = -ey; val qy = ex
        val dx = px - b.hx; val dy = py - b.hy
        val u = (dx * ex + dy * ey) / len
        val v = (dx * qx + dy * qy) / len + 0.5f
        val (u2, v2) = PerspectiveMath.apply(matrix, u, v)
        if (!u2.isFinite() || !v2.isFinite()) return px to py
        val w = (v2 - 0.5f) * len
        val s = u2 * len
        return (b.hx + ex * s + qx * w) to (b.hy + ey * s + qy * w)
    }
}
