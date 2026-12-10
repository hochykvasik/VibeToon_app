package com.vibetoon.domain.anim

/**
 * 0.8.8 (Бета): 2D-контроллер параметров (как в Live2D / Keyflow) поверх сетки Mesh.
 *
 * У контроллера две оси (например «form» × «open» для рта или «X» × «Y» для зрачка). Каждая ось хранится отдельно:
 * своё имя, число делений, подписи узлов, текущее значение 0..1 и свои ключи таймлайна. [ParamPad.linked] только
 * переключает вид (одна 2D-площадка или два независимых ползунка) - пересчёта нет, ключи и формы не трогаются.
 *
 * Формы лежат в узлах сетки [ParamPad.shapes] как смещения вершин от исходной сетки: ΔV = V_k − V0 (2 числа на
 * вершину, доли слоя - как у смещений [MeshMath]). Итог на кадре всегда считается заново: V = V0 + ΔV(u, v), поэтому
 * ничего не накапливается. Всё в этом файле - чистый Kotlin без Android: проверяется юнит-тестами.
 */
class PadAxis(
    val name: String,
    /** Число делений (отрезков): узлов на оси = divisions + 1. Ось X: 1..[ParamPad.MAX_DIV]; ось Y: 0 - одна ось. */
    val divisions: Int,
    /** Подписи узлов (может быть короче числа узлов; пустая строка - без подписи). */
    val labels: List<String> = emptyList(),
    /** Значение без ключей таймлайна, 0..1. */
    val value: Float = 0f,
    /** Ключи таймлайна этой оси, по возрастанию кадра, без повторов кадра. */
    val keys: List<PadKey> = emptyList()
) {
    val nodes: Int get() = divisions + 1

    fun label(i: Int): String = labels.getOrNull(i).orEmpty()

    fun copy(name: String = this.name, divisions: Int = this.divisions, labels: List<String> = this.labels,
             value: Float = this.value, keys: List<PadKey> = this.keys) = PadAxis(name, divisions, labels, value, keys)

    /** Значение оси на кадре: есть ключи - по ним (гладко, без выбросов за 0..1), нет - [value]. */
    fun valueAt(frame: Float): Float = if (keys.isEmpty()) ParamPadMath.clamp01(value) else ParamPadMath.keyValue(keys, frame)

    fun keyAt(frame: Int): PadKey? { for (i in keys.indices) if (keys[i].frame == frame) return keys[i]; return null }

    fun withKey(frame: Int, v: Float): PadAxis {
        val k = PadKey(frame, ParamPadMath.clamp01(v))
        val out = ArrayList<PadKey>(keys.size + 1)
        var put = false
        for (e in keys) {
            if (!put && e.frame >= frame) { out += k; put = true }
            if (e.frame != frame) out += e
        }
        if (!put) out += k
        return copy(keys = out)
    }

    fun withoutKey(frame: Int): PadAxis = if (keyAt(frame) == null) this else copy(keys = keys.filter { it.frame != frame })

    override fun equals(other: Any?): Boolean = other is PadAxis && name == other.name && divisions == other.divisions &&
        labels == other.labels && value == other.value && keys == other.keys

    override fun hashCode(): Int = ((name.hashCode() * 31 + divisions) * 31 + labels.hashCode()) * 31 + keys.hashCode()
}

data class PadKey(val frame: Int, val value: Float)

/**
 * Контроллер: id, имя, слой с сеткой ([layer], -1 - не выбран), оси, связаны ли оси, число вершин сетки, под которое
 * записаны формы ([vertexCount]; другая сетка - формы не действуют, ничего не ломается), формы по узлам.
 * Узел n = iy * x.nodes + ix. Неизменяемый: правки возвращают новый объект (история Undo/Redo - по ссылкам).
 */
class ParamPad(
    val id: Int,
    val name: String,
    val layer: Int,
    val x: PadAxis,
    val y: PadAxis,
    val linked: Boolean = true,
    val vertexCount: Int = 0,
    /** Размер = x.nodes * y.nodes; null - у узла нет ключа формы. Массивы не изменяются после записи. */
    val shapes: List<FloatArray?> = List(x.nodes * y.nodes) { null }
) {
    val nodeCount: Int get() = x.nodes * y.nodes

    fun node(ix: Int, iy: Int): Int = iy * x.nodes + ix

    fun shape(n: Int): FloatArray? = shapes.getOrNull(n)

    fun isKeyed(n: Int): Boolean = shapes.getOrNull(n) != null

    /** Число узлов с ключом формы (считается один раз: горячий путь не перебирает список). */
    val keyedCount: Int = shapes.count { it != null }

    /** Формы подходят к сетке из [count] вершин. */
    fun fits(count: Int): Boolean = count > 0 && vertexCount == count

    fun copy(name: String = this.name, layer: Int = this.layer, x: PadAxis = this.x, y: PadAxis = this.y,
             linked: Boolean = this.linked, vertexCount: Int = this.vertexCount, shapes: List<FloatArray?> = this.shapes) =
        ParamPad(id, name, layer, x, y, linked, vertexCount, shapes)

    fun withShape(n: Int, delta: FloatArray?, count: Int): ParamPad {
        if (n !in 0 until nodeCount) return this
        val list = ArrayList(shapes)
        while (list.size < nodeCount) list += null
        // первая форма под новую сетку: старые формы другой сетки больше не подходят - убираются
        if (delta != null && vertexCount != count) for (i in list.indices) list[i] = null
        list[n] = delta
        return copy(vertexCount = if (delta != null) count else vertexCount, shapes = list)
    }

    /** Связать/развязать оси: меняется только вид; значения осей, ключи таймлайна и формы - те же объекты. */
    fun withLinked(on: Boolean): ParamPad = if (on == linked) this else copy(linked = on)

    override fun equals(other: Any?): Boolean {
        if (other !is ParamPad) return false
        if (id != other.id || name != other.name || layer != other.layer || x != other.x || y != other.y ||
            linked != other.linked || vertexCount != other.vertexCount || shapes.size != other.shapes.size) return false
        for (i in shapes.indices) {
            val a = shapes[i]; val b = other.shapes[i]
            if (a === b) continue
            if (a == null || b == null || !a.contentEquals(b)) return false
        }
        return true
    }

    override fun hashCode(): Int = (id * 31 + name.hashCode()) * 31 + layer

    companion object {
        const val MAX_DIV = 8
        const val MAX_PADS = 32
        /** Ключ переключателя «Бета» в настройках приложения (vt_app). */
        const val PREF = "beta_param_pad"
        const val MAX_NODES = (MAX_DIV + 1) * (MAX_DIV + 1)

        fun create(id: Int, name: String, layer: Int, xName: String = "X", yName: String = "Y", xDiv: Int = 2, yDiv: Int = 2): ParamPad {
            val xa = PadAxis(xName, xDiv.coerceIn(1, MAX_DIV), value = 0.5f)
            val ya = PadAxis(yName, yDiv.coerceIn(0, MAX_DIV), value = 0f)
            return ParamPad(id, name, layer, xa, ya)
        }
    }
}

/** Математика контроллера: веса узлов (3 шага), ключи таймлайна, смена сетки делений. Без выделений памяти в горячем пути. */
object ParamPadMath {
    /** Точка ближе этой доли деления к узлу считается стоящей на узле (погрешность float). */
    const val NODE_EPS = 1e-4f
    /** Отпускание пальца ближе этой доли деления к узлу примагничивает точку к узлу. */
    const val SNAP = 0.18f

    fun clamp01(v: Float): Float = if (v.isNaN()) 0f else if (v < 0f) 0f else if (v > 1f) 1f else v

    /** Координата на оси в делениях (0..div) с прилипанием к узлу при погрешности float. */
    fun grid(v: Float, div: Int): Float {
        if (div <= 0) return 0f
        val g = clamp01(v) * div
        val r = Math.round(g).toFloat()
        return if (kotlin.math.abs(g - r) < NODE_EPS) r else g
    }

    /** Ближайший узел оси, если значение стоит на нём (с допуском [tol] деления); иначе -1. */
    fun nodeOnAxis(v: Float, div: Int, tol: Float = NODE_EPS): Int {
        if (div <= 0) return 0
        val g = clamp01(v) * div
        val r = Math.round(g)
        return if (kotlin.math.abs(g - r) <= tol) r else -1
    }

    /** Узел, на котором стоит точка (u, v), или -1. */
    fun nodeAt(pad: ParamPad, u: Float, v: Float, tol: Float = NODE_EPS): Int {
        val ix = nodeOnAxis(u, pad.x.divisions, tol); if (ix < 0) return -1
        val iy = nodeOnAxis(v, pad.y.divisions, tol); if (iy < 0) return -1
        return pad.node(ix, iy)
    }

    /** Значение, примагниченное к ближайшему узлу оси, если оно ближе [SNAP] деления. */
    fun snap(v: Float, div: Int): Float {
        if (div <= 0) return 0f
        val g = clamp01(v) * div
        val r = Math.round(g)
        return if (kotlin.math.abs(g - r) <= SNAP) r.toFloat() / div else clamp01(v)
    }

    /**
     * Веса узлов в точке (u, v), сумма = 1 (или все 0, если ключей нет - тогда возвращается false).
     * [keyed] - есть ли у узла ключ формы (nx * ny), [w] - выход (не меньше nx * ny).
     *  1) точка на узле с ключом - этот узел точно (вес 1);
     *  2) ячейка со всеми ключами по углам - билинейно;
     *  3) иначе - раздельная интерполяция вдоль осей: в каждой строке (столбце) - между ближайшими ключами слева и справа,
     *     пустые строки (столбцы) заполняются по расстоянию до ближайших строк с ключами; за краем - ближайший ключ.
     *     Считаются оба порядка (сначала X, затем Y и наоборот) и усредняются - результат не зависит от того, какая
     *     ось «первая». Веса всегда неотрицательны и нормированы, деления на ноль нет, координаты зажаты в сетку.
     */
    fun weights(nx: Int, ny: Int, keyed: BooleanArray, u: Float, v: Float, w: FloatArray): Boolean {
        val n = nx * ny
        for (i in 0 until n) w[i] = 0f
        if (nx <= 0 || ny <= 0) return false
        var any = false
        for (i in 0 until n) if (keyed[i]) { any = true; break }
        if (!any) return false
        val gx = grid(u, nx - 1); val gy = grid(v, ny - 1)
        val ix0 = cell(gx, nx); val iy0 = cell(gy, ny)
        val fx = gx - ix0; val fy = gy - iy0
        // шаг 1: точка на узле с ключом
        if ((fx == 0f || fx == 1f) && (fy == 0f || fy == 1f)) {
            val ix = if (fx == 1f) ix0 + 1 else ix0; val iy = if (fy == 1f) iy0 + 1 else iy0
            val k = iy * nx + ix
            if (keyed[k]) { w[k] = 1f; return true }
        }
        // шаг 2: ячейка с ключами во всех углах (у одной оси - оба конца отрезка)
        val ix1 = if (nx > 1) ix0 + 1 else ix0; val iy1 = if (ny > 1) iy0 + 1 else iy0
        val a = iy0 * nx + ix0; val b = iy0 * nx + ix1; val c = iy1 * nx + ix0; val d = iy1 * nx + ix1
        if (keyed[a] && keyed[b] && keyed[c] && keyed[d]) {
            w[a] += (1f - fx) * (1f - fy); w[b] += fx * (1f - fy)
            w[c] += (1f - fx) * fy; w[d] += fx * fy
            return true
        }
        // шаг 3: вдоль осей + заполнение по расстоянию
        separable(nx, ny, keyed, gx, gy, w, 0.5f, rowsFirst = true)
        separable(nx, ny, keyed, gx, gy, w, 0.5f, rowsFirst = false)
        normalize(w, n)
        return true
    }

    private fun cell(g: Float, nodes: Int): Int {
        if (nodes <= 1) return 0
        val i = g.toInt()
        return if (i >= nodes - 1) nodes - 2 else if (i < 0) 0 else i
    }

    /** Сумма весов = 1 (защита от погрешности); отрицательных и NaN не бывает, но на всякий случай обнуляются. */
    private fun normalize(w: FloatArray, n: Int) {
        var s = 0f
        for (i in 0 until n) { val x = w[i]; if (x.isNaN() || x < 0f) w[i] = 0f else s += x }
        if (s <= 0f) return
        val inv = 1f / s
        for (i in 0 until n) w[i] *= inv
    }

    /**
     * Один порядок раздельной интерполяции с долей [share]: сначала вдоль «внутренней» оси в каждой линии с ключами,
     * затем вдоль «внешней» оси между ближайшими линиями с ключами (вес по расстоянию), за краем - ближайшая линия.
     */
    private fun separable(nx: Int, ny: Int, keyed: BooleanArray, gx: Float, gy: Float, w: FloatArray, share: Float, rowsFirst: Boolean) {
        val lines = if (rowsFirst) ny else nx          // линии: строки (по Y) или столбцы (по X)
        val along = if (rowsFirst) nx else ny          // узлов вдоль линии
        val gl = if (rowsFirst) gy else gx             // положение среди линий
        val ga = if (rowsFirst) gx else gy             // положение вдоль линии
        // ближайшие линии с ключами снизу (<= gl) и сверху (>= gl)
        var lo = -1; var hi = -1
        for (j in 0 until lines) {
            if (!lineHasKeys(keyed, nx, rowsFirst, j, along)) continue
            if (j <= gl) lo = j
            if (j >= gl && hi < 0) hi = j
        }
        if (lo < 0 && hi < 0) return
        if (lo < 0) lo = hi
        if (hi < 0) hi = lo
        val t = if (hi == lo) 0f else ((gl - lo) / (hi - lo)).coerceIn(0f, 1f)
        addLine(keyed, nx, rowsFirst, lo, along, ga, w, share * (1f - t))
        if (hi != lo) addLine(keyed, nx, rowsFirst, hi, along, ga, w, share * t)
    }

    private fun idx(nx: Int, rowsFirst: Boolean, line: Int, i: Int): Int = if (rowsFirst) line * nx + i else i * nx + line

    private fun lineHasKeys(keyed: BooleanArray, nx: Int, rowsFirst: Boolean, line: Int, along: Int): Boolean {
        for (i in 0 until along) if (keyed[idx(nx, rowsFirst, line, i)]) return true
        return false
    }

    /** Вдоль линии: между ближайшими ключами слева/справа (линейно), за краем - ближайший ключ. */
    private fun addLine(keyed: BooleanArray, nx: Int, rowsFirst: Boolean, line: Int, along: Int, ga: Float, w: FloatArray, share: Float) {
        if (share <= 0f) return
        var lo = -1; var hi = -1
        for (i in 0 until along) {
            if (!keyed[idx(nx, rowsFirst, line, i)]) continue
            if (i <= ga) lo = i
            if (i >= ga && hi < 0) hi = i
        }
        if (lo < 0 && hi < 0) return
        if (lo < 0) lo = hi
        if (hi < 0) hi = lo
        val t = if (hi == lo) 0f else ((ga - lo) / (hi - lo)).coerceIn(0f, 1f)
        w[idx(nx, rowsFirst, line, lo)] += share * (1f - t)
        if (hi != lo) w[idx(nx, rowsFirst, line, hi)] += share * t
    }

    /**
     * Значение оси по ключам таймлайна на (дробном) кадре: до первого и после последнего - держится; между ключами -
     * монотонная кубическая (PCHIP, Фрич-Карлсон): плавно, без выбросов за соседние значения и за 0..1.
     */
    fun keyValue(keys: List<PadKey>, frame: Float): Float {
        val n = keys.size
        if (n == 0) return 0f
        if (n == 1 || frame.isNaN() || frame <= keys[0].frame) return clamp01(keys[0].value)
        if (frame >= keys[n - 1].frame) return clamp01(keys[n - 1].value)
        var i = 0
        while (i < n - 2 && frame >= keys[i + 1].frame) i++
        val k0 = keys[i]; val k1 = keys[i + 1]
        val h = (k1.frame - k0.frame).toFloat()
        if (h <= 0f) return clamp01(k1.value)
        val t = (frame - k0.frame) / h
        val y0 = clamp01(k0.value); val y1 = clamp01(k1.value)
        val m0 = tangent(keys, i); val m1 = tangent(keys, i + 1)
        val t2 = t * t; val t3 = t2 * t
        val r = (2 * t3 - 3 * t2 + 1) * y0 + (t3 - 2 * t2 + t) * h * m0 + (-2 * t3 + 3 * t2) * y1 + (t3 - t2) * h * m1
        // монотонность между соседними ключами: результат не выходит за [min, max] двух значений
        val lo = if (y0 < y1) y0 else y1; val hi = if (y0 < y1) y1 else y0
        return if (r < lo) lo else if (r > hi) hi else r
    }

    /** Касательная PCHIP в ключе [k]; на крайних ключах - 0 (плавный старт и остановка). */
    private fun tangent(keys: List<PadKey>, k: Int): Float {
        if (k <= 0 || k >= keys.size - 1) return 0f
        val a = keys[k - 1]; val b = keys[k]; val c = keys[k + 1]
        val h0 = (b.frame - a.frame).toFloat(); val h1 = (c.frame - b.frame).toFloat()
        if (h0 <= 0f || h1 <= 0f) return 0f
        val d0 = (clamp01(b.value) - clamp01(a.value)) / h0
        val d1 = (clamp01(c.value) - clamp01(b.value)) / h1
        if (d0 == 0f || d1 == 0f || (d0 > 0f) != (d1 > 0f)) return 0f
        val w1 = 2 * h1 + h0; val w2 = h1 + 2 * h0
        val m = (w1 + w2) / (w1 / d0 + w2 / d1)
        return if (m.isNaN() || m.isInfinite()) 0f else m
    }

    /**
     * Новое число делений осей: ключи форм переносятся в узел с тем же положением (0..1) или ближайший; значения
     * ключей таймлайна не меняются (они в долях оси). Два ключа в одном узле - null (ключи не теряются молча).
     */
    fun regrid(pad: ParamPad, xDiv: Int, yDiv: Int): ParamPad? {
        val xd = xDiv.coerceIn(1, ParamPad.MAX_DIV); val yd = yDiv.coerceIn(0, ParamPad.MAX_DIV)
        if (xd == pad.x.divisions && yd == pad.y.divisions) return pad
        val nxN = xd + 1; val nyN = yd + 1
        val out = arrayOfNulls<FloatArray>(nxN * nyN)
        for (iy in 0 until pad.y.nodes) for (ix in 0 until pad.x.nodes) {
            val s = pad.shape(pad.node(ix, iy)) ?: continue
            val fu = if (pad.x.divisions == 0) 0f else ix.toFloat() / pad.x.divisions
            val fv = if (pad.y.divisions == 0) 0f else iy.toFloat() / pad.y.divisions
            val jx = Math.round(fu * xd); val jy = if (yd == 0) 0 else Math.round(fv * yd)
            val k = jy * nxN + jx
            if (out[k] != null) return null
            out[k] = s
        }
        fun labels(a: PadAxis, d: Int): List<String> = if (a.labels.isEmpty()) emptyList() else List(d + 1) { i ->
            // подпись остаётся у узла с тем же положением на оси
            val f = if (d == 0) 0f else i.toFloat() / d
            val src = f * a.divisions
            val r = Math.round(src)
            if (kotlin.math.abs(src - r) < 1e-3f) a.label(r) else ""
        }
        return pad.copy(x = pad.x.copy(divisions = xd, labels = labels(pad.x, xd)), y = pad.y.copy(divisions = yd, labels = labels(pad.y, yd)),
            shapes = out.toList())
    }
}

/**
 * Сумма смещений всех контроллеров слоя на кадре: ΔV(u, v) каждого контроллера складываются (рот и глаз на одной сетке).
 * Буферы выделяются один раз на слой и переиспользуются; повторный вызов без изменений (те же объекты контроллеров,
 * те же значения осей) возвращает готовый буфер без пересчёта. Возвращённый массив изменяется следующим вызовом для
 * этого слоя: потребитель копирует его, если хранит ([stamp] меняется при каждом пересчёте).
 */
class ParamPadRig {
    private class LayerState(val layer: Int) {
        var sum = FloatArray(0)
        val w = FloatArray(ParamPad.MAX_NODES)
        val keyed = BooleanArray(ParamPad.MAX_NODES)
        var memoPads = arrayOfNulls<ParamPad>(4)
        var memoU = FloatArray(4)
        var memoV = FloatArray(4)
        var memoN = -1
        var memoCount = -1
        var has = false
        var stamp = 0L
    }

    private var states = arrayOfNulls<LayerState>(4)
    private var used = 0
    /** Число пересчётов (для тестов «нет пересчёта без изменений»). */
    var computeCount = 0L
        private set

    private fun state(layer: Int): LayerState {
        for (i in 0 until used) { val s = states[i]!!; if (s.layer == layer) return s }
        if (used == states.size) states = states.copyOf(used * 2)
        return LayerState(layer).also { states[used++] = it }
    }

    /** Номер пересчёта слоя: меняется, когда меняется содержимое буфера [delta]. */
    fun stamp(layer: Int): Long { for (i in 0 until used) { val s = states[i]!!; if (s.layer == layer) return s.stamp }; return 0L }

    /** Забыть слои, которых нет в [keep] (удалённые слои, закрытый проект). */
    fun clear() { states = arrayOfNulls(4); used = 0 }

    /**
     * ΔV слоя [layer] (сетка из [count] вершин) на кадре [frame] или null, если ни один контроллер не действует
     * (нет привязанных, нет ключей форм, формы записаны под другую сетку).
     */
    fun delta(pads: List<ParamPad>, layer: Int, count: Int, frame: Float): FloatArray? {
        if (count <= 0 || pads.isEmpty()) return null
        // сколько контроллеров действуют на этот слой
        var n = 0
        for (i in pads.indices) { val p = pads[i]; if (p.layer == layer && p.fits(count) && p.keyedCount > 0) n++ }
        if (n == 0) return null
        val s = state(layer)
        if (s.memoPads.size < n) { s.memoPads = arrayOfNulls(n * 2); s.memoU = FloatArray(n * 2); s.memoV = FloatArray(n * 2); s.memoN = -1 }
        // мемо: те же контроллеры (по ссылке) и те же значения осей - буфер уже готов
        var same = s.memoN == n && s.memoCount == count
        var j = 0
        for (i in pads.indices) {
            val p = pads[i]
            if (p.layer != layer || !p.fits(count) || p.keyedCount == 0) continue
            val u = p.x.valueAt(frame); val v = p.y.valueAt(frame)
            if (same && (s.memoPads[j] !== p || s.memoU[j] != u || s.memoV[j] != v)) same = false
            s.memoPads[j] = p; s.memoU[j] = u; s.memoV[j] = v
            j++
        }
        if (same) return if (s.has) s.sum else null
        s.memoN = n; s.memoCount = count
        computeCount++
        if (s.sum.size != count * 2) s.sum = FloatArray(count * 2) else java.util.Arrays.fill(s.sum, 0f)
        var has = false
        for (k in 0 until n) has = accumulate(s, s.memoPads[k]!!, s.memoU[k], s.memoV[k], count) || has
        s.has = has
        s.stamp++
        return if (has) s.sum else null
    }

    private fun accumulate(s: LayerState, p: ParamPad, u: Float, v: Float, count: Int): Boolean {
        val nx = p.x.nodes; val ny = p.y.nodes; val nn = nx * ny
        if (nn > ParamPad.MAX_NODES) return false
        for (i in 0 until nn) s.keyed[i] = p.shape(i)?.let { it.size >= count * 2 } == true
        if (!ParamPadMath.weights(nx, ny, s.keyed, u, v, s.w)) return false
        val out = s.sum; val len = count * 2
        for (i in 0 until nn) {
            val wi = s.w[i]
            if (wi == 0f) continue
            val sh = p.shape(i) ?: continue
            for (k in 0 until len) {
                val d = sh[k]
                if (d == d) out[k] += wi * d   // NaN в форме (повреждённый файл) не портит сетку
            }
        }
        return true
    }

    companion object {
        /** ΔV одного контроллера в точке (u, v) в новый массив (вне горячего пути: ADD KEY, экспорт, тесты). */
        fun deltaOf(p: ParamPad, u: Float, v: Float, count: Int): FloatArray {
            val out = FloatArray(count * 2)
            if (!p.fits(count)) return out
            val nx = p.x.nodes; val ny = p.y.nodes
            val keyed = BooleanArray(nx * ny) { p.shape(it)?.let { s -> s.size >= count * 2 } == true }
            val w = FloatArray(nx * ny)
            if (!ParamPadMath.weights(nx, ny, keyed, u, v, w)) return out
            for (i in 0 until nx * ny) {
                val wi = w[i]; if (wi == 0f) continue
                val sh = p.shape(i) ?: continue
                for (k in 0 until count * 2) { val d = sh[k]; if (d == d) out[k] += wi * d }
            }
            return out
        }

        /** Сумма ΔV всех контроллеров слоя на кадре в новый массив или null (экспорт - свой поток, без общих буферов). */
        fun sumOf(pads: List<ParamPad>, layer: Int, count: Int, frame: Float): FloatArray? {
            var out: FloatArray? = null
            for (p in pads) {
                if (p.layer != layer || !p.fits(count) || p.keyedCount == 0) continue
                val d = deltaOf(p, p.x.valueAt(frame), p.y.valueAt(frame), count)
                val o = out ?: FloatArray(count * 2).also { out = it }
                for (k in d.indices) o[k] += d[k]
            }
            return out
        }
    }
}

/**
 * Начало правки формы: смещения вершин слоя (ручные в base и дорожки ключей) в момент выбора узла. ADD KEY берёт
 * разницу «сейчас − начало» (правка инструментами Mesh), переносит её в форму узла и возвращает вершины слоя к началу -
 * правка не удваивается (V = V0 + ΔV), анимация других слоёв не трогается.
 */
class PadEditRef private constructor(
    val layer: Int,
    val mesh: Mesh,
    private val base: Array<com.vibetoon.domain.render.LayerTransform?>,
    private val tracks: Array<AnimationTrack?>
) {
    /** Правка с начала: сейчас − начало, 2 числа на вершину (на кадре [frame]). */
    fun edit(frame: Int, fx: Boolean, nowBase: Map<Int, com.vibetoon.domain.render.LayerTransform>, nowAnim: Animation): FloatArray {
        val out = FloatArray(mesh.count * 2)
        for (k in 0 until mesh.count) {
            val id = MeshMath.vertexId(layer, k)
            var dx = (nowBase[id]?.dx ?: 0f) - (base[k]?.dx ?: 0f)
            var dy = (nowBase[id]?.dy ?: 0f) - (base[k]?.dy ?: 0f)
            if (fx) {
                nowAnim.tracks[id]?.evaluate(frame)?.let { dx += it.dx; dy += it.dy }
                tracks[k]?.evaluate(frame)?.let { dx -= it.dx; dy -= it.dy }
            }
            out[k * 2] = if (dx.isNaN()) 0f else dx
            out[k * 2 + 1] = if (dy.isNaN()) 0f else dy
        }
        return out
    }

    /** Вернуть вершины слоя к началу правки: [base] меняется на месте, возвращается анимация с прежними дорожками вершин. */
    fun restore(base: MutableMap<Int, com.vibetoon.domain.render.LayerTransform>, anim: Animation): Animation {
        var tracksOut: HashMap<Int, AnimationTrack>? = null
        for (k in 0 until mesh.count) {
            val id = MeshMath.vertexId(layer, k)
            val b = this.base[k]
            if (b == null) base.remove(id) else base[id] = b
            val cur = anim.tracks[id]; val old = tracks[k]
            if (cur !== old) {
                val m = tracksOut ?: HashMap(anim.tracks).also { tracksOut = it }
                if (old == null) m.remove(id) else m[id] = old
            }
        }
        return tracksOut?.let { anim.copy(tracks = it) } ?: anim
    }

    companion object {
        fun capture(layer: Int, mesh: Mesh, base: Map<Int, com.vibetoon.domain.render.LayerTransform>, anim: Animation): PadEditRef =
            PadEditRef(layer, mesh, Array(mesh.count) { base[MeshMath.vertexId(layer, it)] }, Array(mesh.count) { anim.tracks[MeshMath.vertexId(layer, it)] })
    }
}
