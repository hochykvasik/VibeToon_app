package com.vibetoon.domain.anim

/**
 * 0.8.12 (Бета): сетка без складок (треугольник вывернулся или сплющился в линию - «кожа наезжает» на соседнюю,
 * image-239). Складку дают сильный сдвиг пина (путь через пины тянет губу на 40-60 px, а кожа ниже стоит на месте),
 * смешивание двух форм по весам и грубая правка одной вершины.
 *
 * Правило: ориентация каждого треугольника сравнивается с покоем [ref] (по умолчанию - исходная сетка картинки, она
 * без складок по построению). Треугольник «плохой», если площадь сменила знак или стала меньше [MIN_RATIO] исходной.
 *
 * Исправление - как у кожи: ведущие вершины (локальные максимумы сдвига - точка пина, перетаскиваемая вершина, центр
 * формы) остаются на месте и идут за пальцем до конца, а кожа вокруг тянется за ними конусом с пологим спадом ([SLOPE]
 * - такое поле не выворачивает треугольники): кожа под губой не наезжает, а отодвигается. Остаток складок сглаживается
 * по соседям (Якоби, область растёт кольцами). Если ведущие вершины сами сталкиваются (два пина навстречу), они тоже отпускаются; крайний запас - сдвиг
 * вершин плохих треугольников уменьшается к покою. Итог всегда без складок.
 *
 * Применяется ТОЛЬКО к показу (кадр редактора, экспорт): записанные формы, правка вершин и пинов хранятся как есть.
 * Результат зависит только от входа - туда-обратно сетка возвращается ровно в исходное положение, без накопления. Без
 * складок возвращается тот же массив (без выделений памяти: горячий путь кадра).
 */
object MeshFold {
    /** Треугольник сплющен меньше этой доли исходной площади (или вывернут) - плохой. */
    const val MIN_RATIO = 0.02f
    /** Шагов сглаживания; после [FREE_AT] ведущие вершины тоже сглаживаются; после - запасной шаг к покою. */
    const val ITER = 60
    const val FREE_AT = 40
    /** Каждые [GROW] шагов область сглаживания расширяется на кольцо соседей. */
    const val GROW = 3
    const val HALVINGS = 6
    /** Уклон конуса «кожа тянется за ведущей вершиной»: сдвиг спадает не круче этого (поле без складок). */
    const val SLOPE = 0.5f

    private val adjMemo = java.util.WeakHashMap<Mesh, Array<IntArray>>()

    private fun adjacency(m: Mesh): Array<IntArray> {
        synchronized(adjMemo) { adjMemo[m]?.let { return it } }
        val a = MeshGraph.adjacency(m.count, m.tris)
        synchronized(adjMemo) { adjMemo[m] = a }
        return a
    }

    private fun area(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float): Float =
        (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)

    /** Плох ли треугольник (a, b, c) при смещениях [off] (+ постоянная добавка [add]); null [off] - покой картинки. */
    private fun badAt(m: Mesh, a: Int, b: Int, c: Int, off: FloatArray?, add: FloatArray? = null): Boolean {
        val a0 = area(m.u(a), m.v(a), m.u(b), m.v(b), m.u(c), m.v(c))
        if (kotlin.math.abs(a0) < 1e-9f) return false   // вырожден уже в картинке - не судим
        fun x(k: Int) = m.u(k) + (off?.get(k * 2) ?: 0f) + (add?.get(k * 2) ?: 0f)
        fun y(k: Int) = m.v(k) + (off?.get(k * 2 + 1) ?: 0f) + (add?.get(k * 2 + 1) ?: 0f)
        val r = area(x(a), y(a), x(b), y(b), x(c), y(c)) / a0
        return !(r >= MIN_RATIO)   // NaN - тоже плохой
    }

    private fun valid(m: Mesh, off: FloatArray?): Boolean = off != null && off.size >= m.count * 2

    private fun inRange(m: Mesh, a: Int, b: Int, c: Int): Boolean = a in 0 until m.count && b in 0 until m.count && c in 0 until m.count

    /** Число плохих треугольников при смещениях [off] (2 числа на вершину, доли слоя) относительно картинки. */
    fun bad(m: Mesh, off: FloatArray): Int {
        if (!valid(m, off)) return 0
        var n = 0
        val t = m.tris; var i = 0
        while (i + 2 < t.size) {
            val a = t[i]; val b = t[i + 1]; val c = t[i + 2]; i += 3
            if (inRange(m, a, b, c) && badAt(m, a, b, c, off)) n++
        }
        return n
    }

    /** Смещения [off] без складок относительно исходной сетки картинки (тот же массив, если складок нет). */
    fun unfold(m: Mesh, off: FloatArray): FloatArray = relax(m, null, off)

    /**
     * Смещения без новых складок: [target] (желаемые), [ref] (состояние без складок; null - покой картинки).
     * Треугольники, плохие уже в [ref], не исправляются (их не из чего чинить) и не мешают остальным. Нет новых складок -
     * тот же [target]. [add] - постоянная добавка к обоим, не меняется.
     */
    fun relax(m: Mesh, ref: FloatArray?, target: FloatArray, add: FloatArray? = null): FloatArray {
        if (!valid(m, target) || (ref != null && !valid(m, ref)) || m.tris.size < 3) return target
        val ad = add?.takeIf { valid(m, it) }
        val t = m.tris; val n = m.count
        // быстрый путь: складок нет (без выделений памяти)
        var any = false
        run {
            var i = 0
            while (i + 2 < t.size) {
                val a = t[i]; val b = t[i + 1]; val c = t[i + 2]; i += 3
                if (!inRange(m, a, b, c)) continue
                if (badAt(m, a, b, c, target, ad) && !badAt(m, a, b, c, ref, ad)) { any = true; return@run }
            }
        }
        if (!any) return target
        val tc = t.size / 3
        val refBad = BooleanArray(tc)
        for (q in 0 until tc) {
            val a = t[q * 3]; val b = t[q * 3 + 1]; val c = t[q * 3 + 2]
            refBad[q] = !inRange(m, a, b, c) || badAt(m, a, b, c, ref, ad)
        }
        val adj = adjacency(m)
        // сдвиг от покоя; ведущие вершины - локальные максимумы величины сдвига
        val len = n * 2
        val d = FloatArray(len) { k -> target[k] - (ref?.get(k) ?: 0f) }
        val mag = FloatArray(n) { k -> d[k * 2] * d[k * 2] + d[k * 2 + 1] * d[k * 2 + 1] }
        val lead = BooleanArray(n) { k ->
            var top = mag[k] > 1e-12f
            if (top) for (j in adj[k]) if (j in 0 until n && mag[j] > mag[k] * 1.0001f) { top = false; break }
            top
        }
        val cur = target.copyOf()
        fun build() { for (k in 0 until len) cur[k] = (ref?.get(k) ?: 0f) + d[k] }
        val region = BooleanArray(n)
        val next = FloatArray(len)
        fun markBad(): Boolean {
            var found = false
            for (q in 0 until tc) {
                if (refBad[q]) continue
                val a = t[q * 3]; val b = t[q * 3 + 1]; val c = t[q * 3 + 2]
                if (badAt(m, a, b, c, cur, ad)) { region[a] = true; region[b] = true; region[c] = true; found = true }
            }
            return found
        }
        fun grow() {
            val g = region.copyOf()
            for (k in 0 until n) if (region[k]) for (j in adj[k]) if (j in 0 until n) g[j] = true
            System.arraycopy(g, 0, region, 0, n)
        }
        // шаг 1 - «кожа тянется за ведущей вершиной»: у ведущих вершин рядом со складкой - конус спада сдвига с уклоном
        // не круче [SLOPE] (такое поле не выворачивает треугольники); вершина берёт конус, если он сильнее её сдвига
        build()
        markBad(); grow(); grow()
        var leads: IntArray? = null
        run {
            var c = 0
            for (k in 0 until n) if (lead[k] && region[k]) c++
            if (c == 0) return@run
            val l = IntArray(c); var i = 0
            for (k in 0 until n) if (lead[k] && region[k]) l[i++] = k
            leads = l
        }
        leads?.let { ls ->
            for (k in 0 until n) {
                if (lead[k]) continue
                var bx = 0f; var by = 0f; var bm = mag[k]
                for (L in ls) {
                    val dm = kotlin.math.sqrt(mag[L])
                    val r = dm / SLOPE
                    if (r <= 0f) continue
                    val du = m.u(k) - m.u(L); val dv = m.v(k) - m.v(L)
                    val dist = kotlin.math.sqrt(du * du + dv * dv)
                    if (dist >= r) continue
                    val wgt = 1f - dist / r
                    val cx = d[L * 2] * wgt; val cy = d[L * 2 + 1] * wgt
                    val cm = cx * cx + cy * cy
                    if (cm > bm) { bm = cm; bx = cx; by = cy }
                }
                if (bm > mag[k]) { d[k * 2] = bx; d[k * 2 + 1] = by }
            }
        }
        // шаг 2 - сглаживание остатка по соседям (ведущие на месте), область растёт кольцами
        java.util.Arrays.fill(region, false)
        for (it in 0 until ITER) {
            build()
            if (!markBad()) return cur
            if (it > 0 && it % GROW == 0) grow()
            val free = it >= FREE_AT
            System.arraycopy(d, 0, next, 0, len)
            for (k in 0 until n) {
                if (!region[k] || (lead[k] && !free)) continue
                val nb = adj[k]
                if (nb.isEmpty()) continue
                var sx = 0f; var sy = 0f; var c = 0
                for (j in nb) if (j in 0 until n) { sx += d[j * 2]; sy += d[j * 2 + 1]; c++ }
                if (c == 0) continue
                next[k * 2] = sx / c; next[k * 2 + 1] = sy / c
            }
            System.arraycopy(next, 0, d, 0, len)
        }
        // запасной путь: вершины оставшихся плохих треугольников - к покою (вдвое, затем до нуля)
        val f = FloatArray(n) { 1f }
        val halv = IntArray(n)
        val hit = BooleanArray(n)
        for (it in 0 until ITER) {
            for (k in 0 until n) { val ff = f[k]; cur[k * 2] = (ref?.get(k * 2) ?: 0f) + ff * d[k * 2]; cur[k * 2 + 1] = (ref?.get(k * 2 + 1) ?: 0f) + ff * d[k * 2 + 1] }
            java.util.Arrays.fill(hit, false)
            var found = false
            for (q in 0 until tc) {
                if (refBad[q]) continue
                val a = t[q * 3]; val b = t[q * 3 + 1]; val c = t[q * 3 + 2]
                if (badAt(m, a, b, c, cur, ad)) { hit[a] = true; hit[b] = true; hit[c] = true; found = true }
            }
            if (!found) return cur
            for (k in 0 until n) if (hit[k] && f[k] > 0f) { halv[k]++; f[k] = if (halv[k] >= HALVINGS) 0f else f[k] * 0.5f }
        }
        return cur
    }

    /** То же для добавки: смещения [base] + [delta] без новых складок относительно [base]; возвращает добавку. */
    fun relaxDelta(m: Mesh, base: FloatArray, delta: FloatArray): FloatArray {
        if (!valid(m, base) || !valid(m, delta)) return delta
        val len = m.count * 2
        val target = FloatArray(len) { base[it] + delta[it] }
        val r = relax(m, base, target)
        if (r === target) return delta
        return FloatArray(delta.size) { k -> if (k < len) r[k] - base[k] else delta[k] }
    }
}
