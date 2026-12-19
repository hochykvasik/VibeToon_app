package com.vibetoon.domain.anim

import com.vibetoon.domain.project.Bone

/**
 * 0.8.32: ветвление костей из одной точки и наследование поворота родителя.
 *
 * Ветвление: новая кость, начатая у конца любой кости своего слоя (не только выбранной), становится её ребёнком -
 * от одной точки (таз, плечи) можно вывести 3 и больше веток (тело и обе руки). Начатая у сустава кости - встаёт её
 * сестрой (тот же родитель). Начало новой кости притягивается к точке сустава, чтобы ветки сходились ровно.
 *
 * Наследование поворота: полное (как раньше), частичное (доля угла родителя) или нет (прежний «Независимый поворот»).
 * Позиция и масштаб родителя наследуются всегда.
 */
object BoneBranch {
    /** Притяжение начала новой кости к выбранной кости (точки позы привязки, px холста) - как раньше. */
    const val SNAP_SELECTED = 3f
    /** Притяжение к концу или суставу любой кости слоя (px холста). */
    const val SNAP_ANY = 12f

    /** Куда встала новая кость: родитель-кость (null - корневая) и точка начала (притянутая к суставу). */
    data class Attach(val parent: Int?, val x: Float, val y: Float, val sibling: Boolean)

    private fun d(ax: Float, ay: Float, bx: Float, by: Float) = kotlin.math.hypot(ax - bx, ay - by)

    /**
     * Родитель для кости, начатой в ([x], [y]) (поза привязки) в слое [layer]: сначала выбранная кость [selected] (её
     * конец ближе [SNAP_SELECTED]), затем ближайший конец любой кости слоя (ближе [snap]) - ребёнок; затем ближайший
     * сустав - сестра (родитель той кости, если это кость). [links] - привязки (ребёнок -> родитель).
     */
    fun attach(bones: List<Bone>, links: Map<Int, Int>, selected: Bone?, layer: Int, x: Float, y: Float, snap: Float = SNAP_ANY): Attach {
        if (selected != null && d(x, y, selected.tx, selected.ty) < SNAP_SELECTED) return Attach(selected.id, selected.tx, selected.ty, false)
        val same = bones.filter { it.layer == layer }
        val ids = bones.mapTo(HashSet()) { it.id }
        val tail = same.minByOrNull { d(x, y, it.tx, it.ty) }?.takeIf { d(x, y, it.tx, it.ty) < snap }
        val head = same.minByOrNull { d(x, y, it.hx, it.hy) }?.takeIf { d(x, y, it.hx, it.hy) < snap }
        if (tail != null && (head == null || d(x, y, tail.tx, tail.ty) <= d(x, y, head.hx, head.hy))) return Attach(tail.id, tail.tx, tail.ty, false)
        if (head != null) return Attach(links[head.id]?.takeIf { it in ids }, head.hx, head.hy, true)
        return Attach(null, x, y, false)
    }

    /** Дети кости [id] (ветки из её конца или сустава), по порядку костей. */
    fun children(bones: List<Bone>, links: Map<Int, Int>, id: Int): List<Int> = bones.filter { links[it.id] == id }.map { it.id }

    // ---------------------------------------------------------------- наследование поворота

    enum class Inherit { FULL, PARTIAL, NONE }

    /** Доля частичного наследования по умолчанию. */
    const val PARTIAL_DEFAULT = 0.5f

    fun mode(b: Bone): Inherit = when {
        b.independentRot -> Inherit.NONE
        b.rotInherit < 0.999f -> Inherit.PARTIAL
        else -> Inherit.FULL
    }

    /** Доля угла родителя, которую кость наследует: 1 - полное, 0 - нет. */
    fun share(b: Bone): Float = if (b.independentRot) 0f else b.rotInherit.coerceIn(0f, 1f)

    /** Кость с режимом [m]; [partial] - доля для частичного (0.05..0.95, иначе по умолчанию). */
    fun withMode(b: Bone, m: Inherit, partial: Float = b.rotInherit): Bone = when (m) {
        Inherit.FULL -> b.copy(independentRot = false, rotInherit = 1f)
        Inherit.NONE -> b.copy(independentRot = true, rotInherit = 1f)
        Inherit.PARTIAL -> b.copy(independentRot = false, rotInherit = partialShare(partial))
    }

    fun partialShare(v: Float): Float = if (v.isFinite() && v > 0.0499f && v < 0.9501f) v else PARTIAL_DEFAULT

    /** Кости с частичным наследованием -> доля (для построителя сцены; полное и «нет» - не здесь). */
    fun partialShares(bones: List<Bone>): Map<Int, Float> {
        var out: HashMap<Int, Float>? = null
        for (b in bones) if (!b.independentRot && b.rotInherit < 0.999f) { if (out == null) out = HashMap(); out[b.id] = b.rotInherit.coerceIn(0f, 1f) }
        return out ?: emptyMap()
    }

    /** Угол, который вычитается из поворота родителя [theta] (рад) для доли [share]: 0 - полное, theta - нет. */
    fun dropAngle(theta: Float, share: Float): Float = theta * (1f - share.coerceIn(0f, 1f))
}
