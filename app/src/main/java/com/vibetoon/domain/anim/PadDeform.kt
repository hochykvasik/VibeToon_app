package com.vibetoon.domain.anim

import com.vibetoon.domain.render.LayerTransform

/**
 * 0.8.26 (Бета): Warp и Perspective слоя или группы в ключах 2D-контроллера (как деформаторы-сетки у групп в Live2D:
 * один ключ ведёт всю группу - пряди волос не надо двигать по одной).
 *
 * Деформация узла - [SIZE] чисел: Δ смещений 16 точек Warp (dx, dy по [WarpMath.pointId], доли слоя) и 4 углов
 * Perspective (dx, dy по [PerspectiveMath.pointId]) от формы привязки. Итог кадра: смещение точки = своё (base + ключи
 * таймлайна) + Σ_k w_k(u, v)·D_k - всегда заново, без накопления; веса те же w_k, что у форм сетки и трансформаций.
 *
 * Пока контроллер открыт, правка точек Warp/углов Perspective не пишет ключи таймлайна: она копится как «незаписанная
 * деформация» в общей таблице смещений `base` под своими id ([pendingId]) - попадает в Undo/Redo и «.tsproj» без
 * новых полей снимка. ADD KEY переносит её в узел (вместе с формами сеток и трансформациями).
 */
object PadDef {
    const val WARP = WarpMath.POINTS
    const val PERSP = PerspectiveMath.CORNERS
    /** Мест (точек) на слой: 16 точек Warp, затем 4 угла Perspective. */
    const val SLOTS = WARP + PERSP
    const val SIZE = SLOTS * 2
    /** Id незаписанных деформаций в `base`: свободный диапазон (ниже - трансформации PadXf до 900 000 000). */
    const val ID_BASE = 1_000_000_000
    private const val SPAN = 400_000_000
    /** Предел смещения точки (доли слоя) - как у перетаскивания точек Warp/Perspective. */
    const val LIMIT = 1.5f
    const val EPS = 1e-5f

    fun pendingId(layer: Int, slot: Int): Int = ID_BASE + layer * SLOTS + slot
    // Keep the legacy encoding readable. Only bone perspective needs four slots in the high range.
    const val BONE_START = 1_900_000_000
    const val BONE_END = 2_050_000_000
    private const val FIRST = com.vibetoon.domain.project.BONE_ID_BASE
    fun storageId(layer: Int, slot: Int): Int =
        if (layer in FIRST until (FIRST + (BONE_END - BONE_START) / PERSP) && slot in WARP until SLOTS)
            BONE_START + (layer - FIRST) * PERSP + slot - WARP
        else pendingId(layer, slot)
    fun isPendingId(id: Int): Boolean = id in ID_BASE until ID_BASE + SPAN || id in BONE_START until BONE_END
    fun layerOf(id: Int): Int = if (id >= BONE_START) FIRST + (id - BONE_START) / PERSP else (id - ID_BASE) / SLOTS
    fun slotOf(id: Int): Int = if (id >= BONE_START) WARP + (id - BONE_START) % PERSP else (id - ID_BASE) % SLOTS
    fun removePending(base: MutableMap<Int, LayerTransform>, layer: Int, slot: Int) {
        val old = pendingId(layer, slot)
        val current = storageId(layer, slot)
        base.remove(current)
        if (old != current) base.remove(old)
    }

    /** Id смещения точки слоя: места 0..15 - точки Warp, 16..19 - углы Perspective. */
    fun pointId(layer: Int, slot: Int): Int = if (slot < WARP) WarpMath.pointId(layer, slot) else PerspectiveMath.pointId(layer, slot - WARP)

    /** Место точки Warp [k] / угла Perspective [k]. */
    fun warpSlot(k: Int): Int = k
    fun perspSlot(k: Int): Int = WARP + k

    private fun fin(x: Float): Float = if (!x.isFinite()) 0f else x.coerceIn(-LIMIT, LIMIT)

    /** Копия из [SIZE] чисел: нечисловое - 0, значения в пределах. */
    fun clean(d: FloatArray): FloatArray = FloatArray(SIZE) { fin(d.getOrElse(it) { 0f }) }

    fun isZero(d: FloatArray?): Boolean {
        if (d == null) return true
        for (c in 0 until minOf(SIZE, d.size)) if (kotlin.math.abs(d[c]) > EPS) return false
        return true
    }

    /** Покомпонентная сумма (null - ноль), в пределах. */
    fun add(a: FloatArray?, b: FloatArray?): FloatArray = FloatArray(SIZE) { c -> fin((a?.getOrNull(c) ?: 0f) + (b?.getOrNull(c) ?: 0f)) }

    /** Незаписанная деформация слоя [layer] ([SIZE] чисел) или null (нет / нули). */
    fun pending(base: Map<Int, LayerTransform>, layer: Int): FloatArray? {
        var out: FloatArray? = null
        for (s in 0 until SLOTS) {
            val id = storageId(layer, s)
            val t = base[id] ?: (if (id >= BONE_START) base[pendingId(layer, s)] else null) ?: continue
            if (kotlin.math.abs(t.dx) <= EPS && kotlin.math.abs(t.dy) <= EPS) continue
            val o = out ?: FloatArray(SIZE).also { out = it }
            o[s * 2] = fin(t.dx); o[s * 2 + 1] = fin(t.dy)
        }
        return out
    }

    /** Записать незаписанную деформацию точки [slot] слоя (ноль - запись убирается). */
    fun storePending(base: MutableMap<Int, LayerTransform>, layer: Int, slot: Int, dx: Float, dy: Float) {
        if (slot !in 0 until SLOTS) return
        val x = fin(dx); val y = fin(dy)
        val id = storageId(layer, slot)
        if (id >= BONE_START) base.remove(pendingId(layer, slot))
        if (kotlin.math.abs(x) <= EPS && kotlin.math.abs(y) <= EPS) base.remove(id) else base[id] = LayerTransform(dx = x, dy = y)
    }

    /** Убрать незаписанную деформацию слоя (после ADD KEY или сброса Warp/Perspective). */
    fun clearPending(base: MutableMap<Int, LayerTransform>, layer: Int) {
        for (s in 0 until SLOTS) removePending(base, layer, s)
    }

    /** Слои с деформациями в ключах контроллеров. */
    fun layers(pads: List<ParamPad>): Set<Int> {
        val out = HashSet<Int>()
        for (p in pads) for (t in p.targets) if (t.defCount > 0) out.add(t.layer)
        return out
    }

    /** Привязанный слой [layer] контроллера [p], если у него есть деформации узлов. */
    fun target(p: ParamPad, layer: Int): PadTarget? = p.target(layer)?.takeIf { it.defCount > 0 }

    /** Деформация слоя [layer] контроллера [p] в точке (u, v) в новый массив (нули - деформаций нет). */
    fun of(p: ParamPad, layer: Int, u: Float, v: Float): FloatArray {
        val out = FloatArray(SIZE)
        val t = target(p, layer) ?: return out
        val nx = p.x.nodes; val ny = p.y.nodes; val nn = nx * ny
        val keyed = BooleanArray(nn) { t.def(it) != null }
        val w = FloatArray(nn)
        if (!ParamPadMath.weights(nx, ny, keyed, u, v, w)) return out
        for (i in 0 until nn) {
            val wi = w[i]; if (wi == 0f) continue
            val d = t.def(i) ?: continue
            for (c in 0 until SIZE) { val x = d[c]; if (x == x) out[c] += wi * x }
        }
        return out
    }

    /**
     * 0.8.27: сумма деформаций контроллеров слоя [layer] на кадре в [out] (размер [SIZE], обнуляется) без выделений
     * памяти (мини-холст окна «Физика» на каждом шаге качания). [keyed], [w] - рабочие массивы на [ParamPad.MAX_NODES].
     * false - деформаций нет ([out] - нули).
     */
    fun sumInto(pads: List<ParamPad>, layer: Int, frame: Float, drive: PadDrive?, out: FloatArray, keyed: BooleanArray, w: FloatArray): Boolean {
        java.util.Arrays.fill(out, 0, SIZE, 0f)
        var any = false
        for (pi in pads.indices) {
            val p = pads[pi]
            val t = target(p, layer) ?: continue
            val nx = p.x.nodes; val ny = p.y.nodes; val nn = nx * ny
            if (nn > keyed.size || nn > w.size) continue
            for (i in 0 until nn) keyed[i] = t.def(i) != null
            if (!ParamPadMath.weights(nx, ny, keyed, PadDrive.u(drive, p, frame), PadDrive.v(drive, p, frame), w)) continue
            for (i in 0 until nn) {
                val wi = w[i]; if (wi == 0f) continue
                val d = t.def(i) ?: continue
                for (c in 0 until SIZE) { val x = d[c]; if (x == x) out[c] += wi * x }
            }
            any = true
        }
        if (any) for (c in 0 until SIZE) out[c] = fin(out[c])
        return any
    }

    /** Сумма деформаций контроллеров слоя на кадре в новый массив или null (нет деформаций). */
    fun sum(pads: List<ParamPad>, layer: Int, frame: Float, drive: PadDrive? = null): FloatArray? {
        var out: FloatArray? = null
        for (p in pads) {
            if (target(p, layer) == null) continue
            val d = of(p, layer, PadDrive.u(drive, p, frame), PadDrive.v(drive, p, frame))
            val o = out ?: FloatArray(SIZE).also { out = it }
            for (c in 0 until SIZE) o[c] += d[c]
        }
        return out
    }

    /**
     * Таблица смещений для Warp/Perspective кадра: [base], в которой у слоёв [layers] к смещениям точек прибавлены
     * деформации контроллеров (и незаписанная деформация при [withPending]). Нечего прибавлять - тот же объект [base]
     * (без выделений памяти: обычный кадр без контроллеров не меняется). Таблица только для чтения.
     */
    fun overlay(base: Map<Int, LayerTransform>, pads: List<ParamPad>, layers: Collection<Int>, frame: Float,
                drive: PadDrive? = null, withPending: Boolean = true): Map<Int, LayerTransform> {
        if (layers.isEmpty()) return base
        var over: HashMap<Int, LayerTransform>? = null
        for (l in layers) {
            val a = if (pads.isEmpty()) null else sum(pads, l, frame, drive)
            val pend = if (withPending) pending(base, l) else null
            if (a == null && pend == null) continue
            val o = over ?: HashMap<Int, LayerTransform>().also { over = it }
            for (s in 0 until SLOTS) {
                val dx = (a?.get(s * 2) ?: 0f) + (pend?.get(s * 2) ?: 0f)
                val dy = (a?.get(s * 2 + 1) ?: 0f) + (pend?.get(s * 2 + 1) ?: 0f)
                if (dx == 0f && dy == 0f) continue
                val id = pointId(l, s)
                val b = base[id]
                o[id] = (b ?: LayerTransform()).copy(dx = (b?.dx ?: 0f) + dx, dy = (b?.dy ?: 0f) + dy)
            }
        }
        val m = over ?: return base
        return Overlay(base, m)
    }

    /** Таблица «поверх»: свои значения для немногих id, остальное - из [under] (без копирования всей таблицы). */
    private class Overlay(private val under: Map<Int, LayerTransform>, private val over: Map<Int, LayerTransform>) : Map<Int, LayerTransform> by under {
        override fun get(key: Int): LayerTransform? = over[key] ?: under[key]
        override fun containsKey(key: Int): Boolean = over.containsKey(key) || under.containsKey(key)
    }

    /**
     * Куда пишется перетаскивание точки [slot] слоя [layer] в видимое смещение ([ox], [oy]): [own] - своё смещение
     * точки сейчас (base + ключи на кадре), [pad] - добавка контроллеров в точке. При [hold] (контроллер открыт) правка -
     * незаписанная деформация (возвращается null, `base` уже изменён); иначе - новое своё смещение без добавки
     * контроллеров (иначе она удвоилась бы).
     */
    fun place(base: MutableMap<Int, LayerTransform>, layer: Int, slot: Int, ox: Float, oy: Float,
              ownX: Float, ownY: Float, padX: Float, padY: Float, hold: Boolean): Pair<Float, Float>? {
        if (hold) { storePending(base, layer, slot, ox - ownX - padX, oy - ownY - padY); return null }
        return fin(ox - padX) to fin(oy - padY)
    }
}
