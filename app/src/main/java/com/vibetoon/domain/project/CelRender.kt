package com.vibetoon.domain.project

import com.vibetoon.domain.model.GroupNode
import com.vibetoon.domain.model.LeafNode
import com.vibetoon.domain.model.Node

/**
 * 0.9.0 (Блок 2, проход 2): копии дополнительных слоёв кадра в сцене.
 *
 * Слой кадра с id [CelStack.BASE_ID]+k рисуется отдельным узлом сцены с id из диапазона [BASE]: узел встаёт в дерево
 * сразу НАД своим слоем-владельцем (тем же родителем, тем же z-порядком), получает его геометрию, трансформацию и
 * деформации (сетка, Warp, Perspective, скининг, связи, опорная точка) по карте владельца. Текстура копии - свой
 * рисунок слоя кадра, загруженный под этим id.
 *
 * Диапазон [1.7B, 1.9B) свободен: ниже - 1.5B (текстуры форм, растёт вверх), выше ничего не выдаётся.
 */
object CelRender {
    /** Нижняя граница id копий слоёв кадра. */
    const val BASE = 1_700_000_000
    /** Ёмкость под один слой-владельца: id слоёв кадра 1..[MAX_LAYER]. */
    const val SLOT = 256
    /** Верхняя граница id владельцев (id слоёв проекта): выше - копии не выдаются. */
    const val MAX_OWNER = (com.vibetoon.domain.anim.PadDef.BONE_START - BASE) / SLOT
    private const val SPAN = SLOT * MAX_OWNER

    /** Копия слоя [layer] владельца [owner] (id узла сцены - [id]). */
    data class Copy(val id: Int, val owner: Int, val layer: CelLayer, val belowBase: Boolean = false)

    /** id копии слоя [layer] владельца [owner] или null, если диапазон не вмещает. */
    fun id(owner: Int, layer: Int): Int? {
        if (owner < 0 || owner >= MAX_OWNER || layer <= CelStack.BASE_ID || layer >= SLOT) return null
        return BASE + owner * SLOT + layer
    }

    fun isId(id: Int): Boolean = id >= BASE && id - BASE < SPAN

    /** id слоя-владельца для копии [id] или -1, если это не копия. */
    fun ownerOf(id: Int): Int = if (isId(id)) (id - BASE) / SLOT else -1

    /** Ключ режима наложения для [LeafNode.blend] (как в SceneBuilder.blendCode). */
    fun blendKey(mode: Int): String = when (mode) {
        BlendMode.MULTIPLY -> "mul "
        BlendMode.SCREEN -> "scrn"
        BlendMode.OVERLAY -> "over"
        BlendMode.COLOR_BURN -> "idiv"
        BlendMode.DARKEN -> "dark"
        BlendMode.LIGHTEN -> "lite"
        else -> "norm"
    }

    /**
     * Встроить копии в дерево сцены: каждая копия - сразу над своим владельцем (слои стека в порядке снизу вверх).
     * Владелец не найден (слой удалён из проекта) - копия не встаёт. Без копий дерево не меняется (тот же объект).
     */
    fun insert(roots: List<Node>, copies: List<Copy>, bases: Map<Int, CelLayer> = emptyMap()): List<Node> {
        if (copies.isEmpty() && bases.isEmpty()) return roots
        val byOwner = HashMap<Int, MutableList<Copy>>()
        for (c in copies) byOwner.getOrPut(c.owner) { ArrayList() } += c
        return place(roots, byOwner, bases)
    }

    private fun place(list: List<Node>, byOwner: Map<Int, List<Copy>>, bases: Map<Int, CelLayer>): List<Node> {
        var out: ArrayList<Node>? = null
        for ((i, n) in list.withIndex()) {
            var keep: Node = n
            if (n is GroupNode) {
                val kids = place(n.children, byOwner, bases)
                if (kids !== n.children) keep = n.copy(children = kids)
            }
            if (n is LeafNode) bases[n.id]?.let { base ->
                keep = n.copy(opacity = if (base.visible) n.opacity * base.opacity else 0f,
                    clipped = n.clipped || base.clip,
                    blend = if (base.blend == BlendMode.NORMAL) n.blend else blendKey(base.blend))
            }
            val add = (n as? LeafNode)?.let { byOwner[it.id] }
            if (out == null && keep === n && add == null) continue
            val o = out ?: ArrayList<Node>(list.size + 4).also { it.addAll(list.subList(0, i)); out = it }
            // The common stack is below the local base in CelTrackStack.effective.
            if (add != null && n is LeafNode) for (c in add)
                if (c.layer.id >= CelTrackStack.COMMON_BASE_ID) o.add(leaf(n, c))
            if (add != null && n is LeafNode) for (c in add)
                if (c.layer.id < CelTrackStack.COMMON_BASE_ID && c.belowBase) o.add(leaf(n, c))
            o.add(keep)
            if (add != null && n is LeafNode) for (c in add)
                if (c.layer.id < CelTrackStack.COMMON_BASE_ID && !c.belowBase) o.add(leaf(n, c))
        }
        return out ?: list
    }

    private fun leaf(owner: LeafNode, c: Copy): LeafNode = owner.copy(
        id = c.id, name = "cel", visible = owner.visible && c.layer.visible, opacity = owner.opacity * c.layer.opacity,
        blend = blendKey(c.layer.blend), clipped = c.layer.clip
    )

    /**
     * Карта по id владельца, продублированная на копии: копия получает то же значение, что её владелец (сетка, Warp,
     * Perspective, скининг, связь, опорная точка). Владельцы без значения - без копии.
     */
    fun deformation(input: Map<Int, FloatArray>, copies: List<Copy>, bases: Map<Int, CelLayer>, perspective: Boolean): Map<Int, FloatArray> {
        val inherited = alias(input, copies)
        var changed: MutableMap<Int, FloatArray>? = null
        fun apply(id: Int, layer: CelLayer) {
            val values = if (perspective) layer.perspective else layer.warp
            if (values.isEmpty()) return
            val out = changed ?: HashMap(inherited).also { changed = it }
            val raw = values.toFloatArray()
            out[id] = if (perspective) com.vibetoon.domain.anim.PerspectiveMath.matrix(raw)
                else raw.also { a -> inherited[id]?.takeIf { it.size == a.size }?.let { b -> for (i in a.indices) a[i] += b[i] } }
        }
        bases.forEach { (id, l) -> apply(id, l) }
        copies.forEach { apply(it.id, it.layer) }
        return changed ?: inherited
    }

    fun <V> alias(map: Map<Int, V>, copies: List<Copy>): Map<Int, V> {
        if (copies.isEmpty() || map.isEmpty()) return map
        var out: HashMap<Int, V>? = null
        for (c in copies) {
            val v = map[c.owner] ?: continue
            (out ?: HashMap(map).also { out = it })[c.id] = v
        }
        return out ?: map
    }
}
