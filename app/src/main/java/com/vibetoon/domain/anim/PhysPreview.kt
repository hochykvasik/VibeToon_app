package com.vibetoon.domain.anim

/**
 * 0.8.25 (Бета): мини-холст окна «Физика». Слои, к которым привязаны контроллеры группы (вход и выходы), рисуются
 * своими сетками: V = V0 + ΔV(u, v) контроллеров, где (u, v) - значения осей с добавкой физики. Положение слоя на
 * холсте - его рамка (единичный квадрат -> холст) на момент открытия окна. Вершины пересчитываются в заранее
 * выделенные массивы: ни кадр таймлайна, ни живое качание не выделяют память. Слой без сетки рисуется рамкой (4 вершины).
 * Не учитываются (их видно на основном холсте): трансформации узлов контроллеров, пины, сглаживание сетки, эффекты.
 */
class PhysPreviewLayer(
    val id: Int,
    /** Сетка слоя или null (рисуется рамкой). */
    val mesh: Mesh?,
    /** Рамка текстуры слоя на холсте: 4 угла (0,0), (1,0), (1,1), (0,1) = 8 чисел. */
    val quad: FloatArray,
    /** Свои смещения вершин (ручные + ключи) на кадре открытия; null - нули. */
    val v0: FloatArray?
) {
    val count: Int = mesh?.count ?: 4
    /** Вершины на мини-холсте (пиксели), 2 числа на вершину. */
    val pos = FloatArray(count * 2)
    /** Координаты в миниатюре слоя (пиксели), 2 числа на вершину. */
    val tex = FloatArray(count * 2)
    /** Треугольники (индексы вершин). */
    val idx: ShortArray = mesh?.let { m -> ShortArray(m.tris.size) { m.tris[it].toShort() } } ?: shortArrayOf(0, 1, 2, 0, 2, 3)
    /** Ширина / высота слоя (по рамке). */
    val aspect: Float = run {
        val w = kotlin.math.hypot(quad[2] - quad[0], quad[3] - quad[1]); val h = kotlin.math.hypot(quad[6] - quad[0], quad[7] - quad[1])
        if (w > 1e-3f && h > 1e-3f) w / h else 1f
    }

    fun u(k: Int): Float = mesh?.u(k) ?: (if (k == 1 || k == 2) 1f else 0f)
    fun v(k: Int): Float = mesh?.v(k) ?: (if (k >= 2) 1f else 0f)

    /** Координаты миниатюры размером [size]: она вписана по длинной стороне и отцентрована (как layerThumb). */
    fun texFor(size: Int) {
        val sx = if (aspect >= 1f) 1f else aspect
        val sy = if (aspect >= 1f) 1f / aspect else 1f
        for (k in 0 until count) {
            tex[k * 2] = size * (0.5f + (u(k) - 0.5f) * sx)
            tex[k * 2 + 1] = size * (0.5f + (v(k) - 0.5f) * sy)
        }
    }
}

class PhysPreview(val layers: List<PhysPreviewLayer>) {
    private var minX = 0f
    private var minY = 0f
    private var scale = 1f
    private var offX = 0f
    private var offY = 0f
    // объявлены до init: init задаёт их по рамкам слоёв
    private var bw = 1f
    private var bh = 1f
    /** Пересчётов вершин (тесты). */
    var updates = 0L
        private set

    init {
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        for (l in layers) for (i in 0 until 4) {
            val x = l.quad[i * 2]; val y = l.quad[i * 2 + 1]
            if (!x.isFinite() || !y.isFinite()) continue
            if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
        }
        if (x0 > x1) { x0 = 0f; y0 = 0f; x1 = 1f; y1 = 1f }
        // запас 25 % вокруг: качание волос выходит за рамки слоёв
        val mx = (x1 - x0) * 0.25f + 1f; val my = (y1 - y0) * 0.25f + 1f
        minX = x0 - mx; minY = y0 - my; bw = x1 - x0 + 2 * mx; bh = y1 - y0 + 2 * my
    }

    /** Вписать в область [w]×[h] пикселей (по центру, без искажения). */
    fun layout(w: Float, h: Float) {
        scale = if (bw > 0f && bh > 0f) minOf(w / bw, h / bh) else 1f
        offX = (w - bw * scale) / 2f - minX * scale
        offY = (h - bh * scale) / 2f - minY * scale
    }

    /** Холст -> мини-холст (для подписей и схемы). */
    fun sx(x: Float): Float = x * scale + offX
    fun sy(y: Float): Float = y * scale + offY

    /** Пересчитать вершины всех слоёв на кадре [frame] с записью осей [drive] (null - по ключам). */
    fun update(pads: List<ParamPad>, rig: ParamPadRig, frame: Float, drive: PadDrive?) {
        updates++
        for (li in layers.indices) {
            val l = layers[li]
            val m = l.mesh
            val d = if (m != null && pads.isNotEmpty()) rig.delta(pads, l.id, m.count, frame, drive)?.takeIf { it.size == m.count * 2 } else null
            val q = l.quad
            val ax = q[2] - q[0]; val ay = q[3] - q[1]; val bx = q[6] - q[0]; val by = q[7] - q[1]
            for (k in 0 until l.count) {
                var u = l.u(k); var v = l.v(k)
                val v0 = l.v0
                if (v0 != null && v0.size >= (k + 1) * 2) { u += v0[k * 2]; v += v0[k * 2 + 1] }
                if (d != null) { u += d[k * 2]; v += d[k * 2 + 1] }
                if (!u.isFinite()) u = l.u(k); if (!v.isFinite()) v = l.v(k)
                l.pos[k * 2] = (q[0] + u * ax + v * bx) * scale + offX
                l.pos[k * 2 + 1] = (q[1] + u * ay + v * by) * scale + offY
            }
        }
    }
}
