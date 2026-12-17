package com.vibetoon.domain.render

/**
 * 0.8.28: какие слои сцены действительно видны и с какой прозрачностью. Скрытый слой (глаз в панели слоёв, скрытая
 * группа, обтравка по скрытой основе, прозрачность 0 по анимации) в сцену не попадает или попадает с прозрачностью 0 -
 * мини-холст окна «Физика» показывает только видимые слои (раньше скрытый блик на волосах был виден в окне).
 * Слои-маски (рисуются только в буфер маски) видимыми не считаются.
 */
object SceneVisible {
    private const val OP_STRIDE = 4

    /** id видимого слоя -> итоговая прозрачность (с прозрачностью групп над ним), только > 0. */
    fun opacities(ops: IntArray, params: FloatArray): Map<Int, Float> {
        val out = HashMap<Int, Float>()
        val stack = FloatArray(64); var depth = 0
        var cur = 1f
        val n = ops.size / OP_STRIDE
        for (i in 0 until n) {
            val o = i * OP_STRIDE
            val op = ops[o]; val id = ops[o + 1]; val flags = ops[o + 3]
            val a = params.getOrElse(i * SceneData.PARAM_STRIDE + 6) { 1f }.let { if (it.isFinite()) it.coerceIn(0f, 1f) else 1f }
            val maskSrc = (flags and SceneBuilder.FLAG_MASK_SRC) != 0
            when (op) {
                SceneBuilder.OP_BEGIN_GROUP -> {
                    if (depth < stack.size) stack[depth] = cur
                    depth++
                    cur = if (maskSrc) 0f else cur * a
                }
                SceneBuilder.OP_END_GROUP -> {
                    if (depth > 0) { depth--; cur = if (depth < stack.size) stack[depth] else 1f }
                }
                SceneBuilder.OP_LAYER -> {
                    if (maskSrc) continue
                    val v = cur * a
                    if (v > 0.002f) out[id] = maxOf(out[id] ?: 0f, v)
                }
            }
        }
        return out
    }

    fun opacities(sc: SceneData): Map<Int, Float> = opacities(sc.ops, sc.params)

    /** Слои, которые сцена рисует обтравкой по основе ([SceneBuilder.FLAG_CLIPPED]). */
    fun clipped(ops: IntArray): Set<Int> {
        val out = HashSet<Int>()
        var i = 0
        while (i + OP_STRIDE <= ops.size) {
            if (ops[i] == SceneBuilder.OP_LAYER && (ops[i + 3] and SceneBuilder.FLAG_CLIPPED) != 0) out += ops[i + 1]
            i += OP_STRIDE
        }
        return out
    }

    /**
     * Слои дерева, которые видны по «глазу»: сам слой и все группы над ним видимы. [visibleOf] - видимость узла,
     * [parents] - id групп над слоем (от ближней к дальней).
     */
    fun shown(id: Int, visibleOf: (Int) -> Boolean, parents: List<Int>): Boolean = visibleOf(id) && parents.all(visibleOf)
}
