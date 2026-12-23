package com.vibetoon.domain.anim

import com.vibetoon.domain.model.Affine2D
import com.vibetoon.domain.render.LayerTransform
import com.vibetoon.domain.render.DeformStack
import com.vibetoon.domain.render.GroupDeformationMesh

/**
 * 0.8.25 (Бета): мини-холст окна «Физика». Слои, к которым привязаны контроллеры группы (вход и выходы), рисуются
 * своими сетками: V = V0 + ΔV(u, v) контроллеров, где (u, v) - значения осей с добавкой физики. Вершины
 * пересчитываются в заранее выделенные массивы: ни кадр таймлайна, ни живое качание не выделяют память.
 *
 * 0.8.27: мини-холст повторяет холст целиком - кроме форм сетки:
 *  - V0 - свои смещения с пинами (как на холсте: PIN(V0) + ΔV);
 *  - Warp и Perspective слоя (свои + деформации в ключах контроллеров) - [def];
 *  - трансформации узлов контроллеров (сдвиг, масштаб, поворот) у самого слоя и у групп над ним, и Warp/Perspective
 *    групп над ним - [chain] (от внутреннего к внешнему, как DeformStack на холсте).
 * Раньше учитывалась только форма сетки: голова, которую XY поворачивает трансформацией группы, на мини-холсте стояла,
 * а слои внутри группы (лицо) не попадали в окно вовсе.
 */
class PhysPreviewLayer(
    val id: Int,
    /** Своя сетка слоя или null (рисуется рамкой или равномерной сеткой под деформацией). */
    val mesh: Mesh?,
    /** Рамка текстуры слоя на холсте: 4 угла (0,0), (1,0), (1,1), (0,1) = 8 чисел. */
    rawQuad: FloatArray,
    /** Свои смещения вершин (ручные + ключи + пины) на кадре открытия; null - нули. */
    val v0: FloatArray?,
    /** 0.8.27: Warp/Perspective самого слоя (в осях слоя) или null. */
    val def: PhysPreviewDef? = null,
    /** 0.8.27: узлы на пути к холсту от слоя к корню: трансформации контроллеров и деформации групп. */
    val chain: List<PhysPreviewLevel> = emptyList(),
    /** 0.8.28: итоговая прозрачность слоя на холсте (с группами над ним), 0..1. */
    val alpha: Float = 1f,
    /** 0.8.28: обтравочный слой (рисуется только поверх своей основы, как на холсте). */
    val clipped: Boolean = false,
    /** 0.8.40: под-прямоугольник обрезанной формы символа [x, y, w, h] в долях квадрата экземпляра (TexAlias.h) или null. */
    aliasRect: FloatArray? = null
) {
    /** Сетка рисования: своя или (слой без сетки под деформацией) равномерная [GRID_CELLS]×[GRID_CELLS]. */
    val shape: Mesh? = mesh ?: if (def != null || chain.any { it.def != null }) DeformStack.sharedGrid(GRID_CELLS) else null
    private val subRect: FloatArray? = aliasRect?.takeIf {
        it.size >= 4 && it[2] > 1e-5f && it[3] > 1e-5f &&
            !(it[0] == 0f && it[1] == 0f && it[2] == 1f && it[3] == 1f)
    }
    /** 0.8.40: у символа без сетки/деформации [quad] сужается до под-прямоугольника формы (рот рисуется на своём месте и в своём масштабе). */
    val quad: FloatArray = if (shape == null && subRect != null) narrowQuad(rawQuad, subRect) else rawQuad
    val count: Int = shape?.count ?: 4
    /** Вершины на мини-холсте (пиксели), 2 числа на вершину. */
    val pos = FloatArray(count * 2)
    /** Координаты в миниатюре слоя (пиксели), 2 числа на вершину. */
    val tex = FloatArray(count * 2)
    /** Треугольники (индексы вершин). */
    val idx: ShortArray = shape?.let { m -> ShortArray(m.tris.size) { m.tris[it].toShort() } } ?: shortArrayOf(0, 1, 2, 0, 2, 3)
    /** Ширина / высота текстуры миниатюры слоя (с учётом обрезанной формы символа). */
    val aspect: Float = run {
        val qForAspect = if (shape != null && subRect != null) narrowQuad(rawQuad, subRect) else quad
        val w = kotlin.math.hypot(qForAspect[2] - qForAspect[0], qForAspect[3] - qForAspect[1])
        val h = kotlin.math.hypot(qForAspect[6] - qForAspect[0], qForAspect[7] - qForAspect[1])
        if (w > 1e-3f && h > 1e-3f) w / h else 1f
    }

    fun u(k: Int): Float = shape?.u(k) ?: (if (k == 1 || k == 2) 1f else 0f)
    fun v(k: Int): Float = shape?.v(k) ?: (if (k >= 2) 1f else 0f)

    /** Координаты миниатюры размером [size]: она вписана по длинной стороне и отцентрована (как layerThumb). */
    fun texFor(size: Int) {
        val sx = if (aspect >= 1f) 1f else aspect
        val sy = if (aspect >= 1f) 1f / aspect else 1f
        val sr = subRect
        for (k in 0 until count) {
            val fu = if (shape != null && sr != null) (u(k) - sr[0]) / sr[2] else u(k)
            val fv = if (shape != null && sr != null) (v(k) - sr[1]) / sr[3] else v(k)
            tex[k * 2] = size * (0.5f + (fu - 0.5f) * sx)
            tex[k * 2 + 1] = size * (0.5f + (fv - 0.5f) * sy)
        }
    }

    /**
     * 0.8.40: адаптивное разрешение миниатюры слоя на мини-холсте «Физики»: мелкие детали на большом слое (рот, глаза,
     * брови с размахом UV < 0.35) и деформируемые символы получают 1024 px вместо 256 px, чтобы не размываться в пятно.
     */
    fun recommendedThumbSize(): Int {
        val s = shape ?: return 256
        if (subRect != null) return 1024
        var u0 = 1f; var u1 = 0f; var v0 = 1f; var v1 = 0f
        for (k in 0 until s.count) {
            val uk = s.u(k); val vk = s.v(k)
            if (uk < u0) u0 = uk; if (uk > u1) u1 = uk
            if (vk < v0) v0 = vk; if (vk > v1) v1 = vk
        }
        val span = maxOf(u1 - u0, v1 - v0)
        return when {
            span < 0.35f -> 1024
            span < 0.65f -> 512
            else -> 256
        }
    }

    companion object {
        /** Ячеек равномерной сетки слоя без своей сетки под Warp/Perspective (81 вершина - дёшево на слабых телефонах). */
        const val GRID_CELLS = 8

        /** Сужает квадрат [q] (4 угла (0,0),(1,0),(1,1),(0,1)) до под-прямоугольника [r] = [x, y, w, h] (TexAlias::subRect). */
        fun narrowQuad(q: FloatArray, r: FloatArray): FloatArray {
            if (q.size < 8 || r.size < 4) return q
            val ax = q[2] - q[0]; val ay = q[3] - q[1]
            val bx = q[6] - q[0]; val by = q[7] - q[1]
            val x0 = r[0]; val y0 = r[1]; val x1 = r[0] + r[2]; val y1 = r[1] + r[3]
            return floatArrayOf(
                q[0] + x0 * ax + y0 * bx, q[1] + x0 * ay + y0 * by,
                q[0] + x1 * ax + y0 * bx, q[1] + x1 * ay + y0 * by,
                q[0] + x1 * ax + y1 * bx, q[1] + x1 * ay + y1 * by,
                q[0] + x0 * ax + y1 * bx, q[1] + x0 * ay + y1 * by
            )
        }
    }
}

/**
 * 0.8.27: Warp/Perspective узла [id] для мини-холста. Свои смещения (ключи, база, незаписанная правка) без контроллеров;
 * деформации в ключах контроллеров ([PadDef]) прибавляются на каждом шаге. [world] и [bounds] - у группы (деформация
 * в её фиксированных осях, как на холсте); у слоя - null (деформация в осях слоя, единичный квадрат).
 */
class PhysPreviewDef(
    val id: Int,
    /** Свои точки Warp (ширина×высота×2) или null - у узла нет Warp. */
    val warp: FloatArray?,
    val warpW: Int = 4,
    val warpH: Int = 4,
    /** Свои смещения 4 углов Perspective (8 чисел) или null - у узла нет Perspective. */
    val persp: FloatArray?,
    val world: Affine2D? = null,
    val bounds: GroupDeformationMesh.Bounds? = null
) {
    internal val inv: Affine2D? = world?.inverse()
    internal val cubic = FloatArray(32)
    internal val homo = FloatArray(9)
    internal var hasWarp = false
    internal var hasPersp = false
    internal var sign = 1f
    private val raw = FloatArray(maxOf(warp?.size ?: 0, 2))
    private val off = FloatArray(8)

    /** Деформация на этом шаге: свои + [add] (сумма [PadDef], null - нет). */
    internal fun prepare(add: FloatArray?) {
        val w = warp
        hasWarp = w != null && warpW * warpH * 2 <= w.size
        if (w != null && hasWarp) {
            val n = warpW * warpH
            for (i in 0 until n * 2) raw[i] = w[i] + (if (add != null && i < PadDef.WARP * 2) add[i] else 0f)
            if (warpW == 4 && warpH == 4) System.arraycopy(raw, 0, cubic, 0, 32)
            else {
                // редкая сетка 2×2 / 3×3: точное приведение к 4×4 (как CubicWarpGrid на холсте; выделяет - сетка не 4×4)
                val c = RectWarpGridMath.convert(raw.copyOf(n * 2), warpW, warpH, 4, 4)
                if (c != null && c.size >= 32) System.arraycopy(c, 0, cubic, 0, 32) else java.util.Arrays.fill(cubic, 0f)
            }
            for (i in 0 until 32) if (!cubic[i].isFinite()) cubic[i] = 0f
        }
        val p = persp
        hasPersp = p != null && p.size >= 8
        if (p != null && hasPersp) {
            for (i in 0 until 8) off[i] = p[i] + (if (add != null) add[PadDef.WARP * 2 + i] else 0f)
            PhysPreviewMath.homography(off, homo)
            sign = DeformStack.perspectiveSign(homo)
        }
    }

    /** (x, y) в единичном квадрате узла -> деформированная точка в [out]. */
    internal fun mapUnit(x: Float, y: Float, out: FloatArray, tmp: FloatArray) {
        var a = x; var c = y
        if (hasWarp) { DeformStack.warpAt(cubic, a, c, tmp); a += tmp[0]; c += tmp[1] }
        if (hasPersp) { DeformStack.perspective(homo, a, c, sign, tmp); a = tmp[0]; c = tmp[1] }
        out[0] = a; out[1] = c
    }
}

/**
 * 0.8.27: узел на пути слоя к холсту для мини-холста: [def] - Warp/Perspective группы (null - нет), [xf] - трансформация
 * узла в ключах контроллеров (null - нет).
 */
class PhysPreviewLevel(val def: PhysPreviewDef?, val xf: PhysPreviewXf?)

/**
 * 0.8.27: трансформация узла [id] в ключах контроллеров. [parent] - мировая матрица родителя узла, [px], [py] - опорная
 * точка (в осях узла до трансформации), [t0] - вид узла без контроллеров (ключи, база, незаписанная правка), [x0] - сумма
 * трансформаций контроллеров, с которой нарисована рамка слоя (кадр открытия окна). На шаге: точка холста переносится
 * матрицей parent · L(T0 ⊕ X) · L(T0 ⊕ X0)⁻¹ · parent⁻¹ (как узел на холсте, без пересборки сцены).
 */
class PhysPreviewXf(
    val id: Int,
    val parent: Affine2D,
    val px: Float,
    val py: Float,
    val t0: LayerTransform,
    val x0: FloatArray?
) {
    /** (L(T0 ⊕ X0))⁻¹ · parent⁻¹ - постоянная часть (6 чисел: a, b, c, d, tx, ty). */
    private val pre = FloatArray(6)
    internal val m = FloatArray(6)
    internal var valid = false

    init {
        val l0 = PhysPreviewMath.local(PadXf.apply(t0, x0), px, py, FloatArray(6))
        val inv = PhysPreviewMath.invert(l0, FloatArray(6))
        val pInv = parent.inverse()
        if (inv != null && pInv != null) {
            PhysPreviewMath.mul(inv, floatArrayOf(pInv.a, pInv.b, pInv.c, pInv.d, pInv.tx, pInv.ty), pre)
            valid = pre.all { it.isFinite() }
        }
    }

    private val lt = FloatArray(6)
    private val tmp = FloatArray(6)

    /** Матрица переноса для суммы трансформаций контроллеров [x] (null - ноль). false - не переносить. */
    internal fun prepare(x: FloatArray?): Boolean {
        if (!valid) return false
        PhysPreviewMath.localPad(t0, x, px, py, lt)
        PhysPreviewMath.mul(floatArrayOf6(parent, tmp), lt, m)
        PhysPreviewMath.mul(m, pre, tmp)
        System.arraycopy(tmp, 0, m, 0, 6)
        return m.all { it.isFinite() }
    }

    private fun floatArrayOf6(a: Affine2D, out: FloatArray): FloatArray {
        out[0] = a.a; out[1] = a.b; out[2] = a.c; out[3] = a.d; out[4] = a.tx; out[5] = a.ty
        return out
    }
}

/** 0.8.27: аффинные матрицы 6 числами (a, b, c, d, tx, ty как [Affine2D]) без выделений. */
object PhysPreviewMath {
    /** out = a · b (сначала b). out может совпадать только с отдельным массивом. */
    fun mul(a: FloatArray, b: FloatArray, out: FloatArray) {
        val na = a[0] * b[0] + a[2] * b[1]; val nb = a[1] * b[0] + a[3] * b[1]
        val nc = a[0] * b[2] + a[2] * b[3]; val nd = a[1] * b[2] + a[3] * b[3]
        val tx = a[0] * b[4] + a[2] * b[5] + a[4]; val ty = a[1] * b[4] + a[3] * b[5] + a[5]
        out[0] = na; out[1] = nb; out[2] = nc; out[3] = nd; out[4] = tx; out[5] = ty
    }

    fun invert(m: FloatArray, out: FloatArray): FloatArray? {
        val det = m[0] * m[3] - m[1] * m[2]
        if (!det.isFinite() || kotlin.math.abs(det) < 1e-12f) return null
        val ia = m[3] / det; val ib = -m[1] / det; val ic = -m[2] / det; val id = m[0] / det
        out[0] = ia; out[1] = ib; out[2] = ic; out[3] = id
        out[4] = -(ia * m[4] + ic * m[5]); out[5] = -(ib * m[4] + id * m[5])
        return out
    }

    /** L(t) = T(p + d) · R(θ) · S(sx, sy) · T(−p) - как SceneBuilder.local (без пути и растяжения: они сокращаются). */
    fun local(t: LayerTransform, px: Float, py: Float, out: FloatArray): FloatArray =
        localOf(t.dx, t.dy, t.scaleX, t.scaleY, t.rotation, px, py, out)

    /** L(t ⊕ x) без промежуточного LayerTransform ([PadXf.apply] по компонентам). */
    fun localPad(t: LayerTransform, x: FloatArray?, px: Float, py: Float, out: FloatArray): FloatArray {
        if (x == null || x.size < PadXf.SIZE) return local(t, px, py, out)
        fun f(v: Float, lim: Float) = if (!v.isFinite()) 0f else v.coerceIn(-lim, lim)
        val sx = t.scaleX * kotlin.math.exp(f(x[PadXf.LSX], 8f)); val sy = t.scaleY * kotlin.math.exp(f(x[PadXf.LSY], 8f))
        return localOf(t.dx + f(x[PadXf.DX], PadXf.MOVE_MAX), t.dy + f(x[PadXf.DY], PadXf.MOVE_MAX),
            if (sx.isFinite()) sx else t.scaleX, if (sy.isFinite()) sy else t.scaleY, t.rotation + f(x[PadXf.ROT], PadXf.ROT_MAX), px, py, out)
    }

    private fun localOf(dx: Float, dy: Float, sx: Float, sy: Float, rot: Float, px: Float, py: Float, out: FloatArray): FloatArray {
        val cs = kotlin.math.cos(rot); val sn = kotlin.math.sin(rot)
        // R·S
        out[0] = cs * sx; out[1] = sn * sx; out[2] = -sn * sy; out[3] = cs * sy
        // T(p + d) · RS · T(−p)
        out[4] = px + dx - (out[0] * px + out[2] * py)
        out[5] = py + dy - (out[1] * px + out[3] * py)
        return out
    }

    /** Гомография 4 углов (как [PerspectiveMath.matrix]) в [out] (9 чисел по столбцам) без выделений. */
    fun homography(off: FloatArray, out: FloatArray) {
        val x0 = off[0]; val y0 = off[1]
        val x1 = 1f + off[2]; val y1 = off[3]
        val x2 = 1f + off[4]; val y2 = 1f + off[5]
        val x3 = off[6]; val y3 = 1f + off[7]
        val dx1 = x1 - x2; val dx2 = x3 - x2; val dx3 = x0 - x1 + x2 - x3
        val dy1 = y1 - y2; val dy2 = y3 - y2; val dy3 = y0 - y1 + y2 - y3
        val a: Float; val b: Float; val d: Float; val e: Float; var g = 0f; var h = 0f
        val den = dx1 * dy2 - dx2 * dy1
        if ((dx3 == 0f && dy3 == 0f) || kotlin.math.abs(den) < 1e-9f) {
            a = x1 - x0; b = x3 - x0; d = y1 - y0; e = y3 - y0
        } else {
            g = (dx3 * dy2 - dx2 * dy3) / den
            h = (dx1 * dy3 - dx3 * dy1) / den
            a = x1 - x0 + g * x1; b = x3 - x0 + h * x3
            d = y1 - y0 + g * y1; e = y3 - y0 + h * y3
        }
        out[0] = a; out[1] = d; out[2] = g; out[3] = b; out[4] = e; out[5] = h; out[6] = x0; out[7] = y0; out[8] = 1f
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
        // запас 25 % вокруг: качание волос и поворот головы выходят за рамки слоёв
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

    // рабочие массивы шага (без выделений на кадр)
    private val defBuf = FloatArray(PadDef.SIZE)
    private val defKeyed = BooleanArray(ParamPad.MAX_NODES)
    private val defW = FloatArray(ParamPad.MAX_NODES)
    private val pt = FloatArray(2)
    private val tmp = FloatArray(2)
    private var levelOn = BooleanArray(8)

    private fun prepareDef(d: PhysPreviewDef, pads: List<ParamPad>, frame: Float, drive: PadDrive?) {
        val add = if (pads.isNotEmpty() && PadDef.sumInto(pads, d.id, frame, drive, defBuf, defKeyed, defW)) defBuf else null
        d.prepare(add)
    }

    /** Пересчитать вершины всех слоёв на кадре [frame] с записью осей [drive] (null - по ключам). */
    fun update(pads: List<ParamPad>, rig: ParamPadRig, frame: Float, drive: PadDrive?) {
        updates++
        for (li in layers.indices) {
            val l = layers[li]
            val m = l.mesh
            val d = if (m != null && pads.isNotEmpty()) rig.delta(pads, l.id, m.count, frame, drive)?.takeIf { it.size == m.count * 2 } else null
            l.def?.let { prepareDef(it, pads, frame, drive) }
            val chain = l.chain
            if (levelOn.size < chain.size) levelOn = BooleanArray(chain.size * 2)
            for (ci in chain.indices) {
                val lv = chain[ci]
                lv.def?.let { prepareDef(it, pads, frame, drive) }
                val xf = lv.xf
                levelOn[ci] = xf != null && xf.prepare(if (pads.isEmpty()) null else rig.xform(pads, xf.id, frame, drive))
            }
            val q = l.quad
            val ax = q[2] - q[0]; val ay = q[3] - q[1]; val bx = q[6] - q[0]; val by = q[7] - q[1]
            val ld = l.def
            for (k in 0 until l.count) {
                var u = l.u(k); var v = l.v(k)
                if (m != null) {
                    val v0 = l.v0
                    if (v0 != null && v0.size >= (k + 1) * 2) { u += v0[k * 2]; v += v0[k * 2 + 1] }
                    if (d != null) { u += d[k * 2]; v += d[k * 2 + 1] }
                }
                if (!u.isFinite()) u = l.u(k); if (!v.isFinite()) v = l.v(k)
                if (ld != null) { ld.mapUnit(u, v, pt, tmp); if (pt[0].isFinite() && pt[1].isFinite()) { u = pt[0]; v = pt[1] } }
                var x = q[0] + u * ax + v * bx
                var y = q[1] + u * ay + v * by
                for (ci in chain.indices) {
                    val lv = chain[ci]
                    val gd = lv.def
                    val inv = gd?.inv; val w = gd?.world; val b = gd?.bounds
                    if (gd != null && inv != null && w != null && b != null && b.w > 1e-6f && b.h > 1e-6f) {
                        val gx = (inv.applyX(x, y) - b.x) / b.w; val gy = (inv.applyY(x, y) - b.y) / b.h
                        gd.mapUnit(gx, gy, pt, tmp)
                        val lx = b.x + pt[0] * b.w; val ly = b.y + pt[1] * b.h
                        val nx = w.applyX(lx, ly); val ny = w.applyY(lx, ly)
                        if (nx.isFinite() && ny.isFinite()) { x = nx; y = ny }
                    }
                    if (levelOn[ci]) {
                        val mm = lv.xf!!.m
                        val nx = mm[0] * x + mm[2] * y + mm[4]; val ny = mm[1] * x + mm[3] * y + mm[5]
                        x = nx; y = ny
                    }
                }
                l.pos[k * 2] = x * scale + offX
                l.pos[k * 2 + 1] = y * scale + offY
            }
        }
    }
}
