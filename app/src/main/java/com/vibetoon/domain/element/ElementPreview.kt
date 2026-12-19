package com.vibetoon.domain.element

import com.vibetoon.domain.model.Affine2D
import com.vibetoon.domain.model.SceneTree
import com.vibetoon.domain.project.MediaKind
import com.vibetoon.domain.project.ProjectData
import com.vibetoon.domain.render.LayerTransform
import com.vibetoon.domain.render.SceneBuilder
import com.vibetoon.nativebridge.LayerInfo
import com.vibetoon.nativebridge.LayerKind

/**
 * 0.8.32: превью элемента (preview.png / thumbnail.png) без открытого редактора. Слои элемента собираются тем же
 * построителем сцены, что у холста ([SceneBuilder.buildTree]): порядок, группы, видимость, прозрачность, режимы наложения,
 * трансформации кадра 0 и вписывание PSD. Сетки, деформеры, эффекты и маски в этот снимок не входят - снимок холста
 * из редактора (при закрытии элемента) точнее и заменяет его. Здесь - чистый план отрисовки; пиксели рисует слой data.
 */
object ElementPreview {
    /** Большая сторона превью, px (как у снимка холста в редакторе). */
    const val MAX_SIDE = 480
    /** Превью старше project.json больше чем на эту величину - устарело. */
    const val STALE_MS = 60_000L

    /** Слой в превью: [m] - единичный квадрат текстуры -> пиксели превью; [opacity] - с прозрачностью групп. */
    class Draw(val id: Int, val m: Affine2D, val opacity: Float, val blend: Int, val clipped: Boolean)

    class Plan(val width: Int, val height: Int, val background: Long, val draws: List<Draw>)

    /** Нужен новый снимок: файла нет, он пуст или старше project.json больше чем на [STALE_MS]. */
    fun needsPreview(exists: Boolean, length: Long, previewModified: Long, jsonModified: Long): Boolean =
        !exists || length <= 0L || jsonModified - previewModified > STALE_MS

    /** Размер превью для холста [w]×[h]: большая сторона не больше [MAX_SIDE]. */
    fun size(w: Int, h: Int): Pair<Int, Int> {
        val cw = w.coerceAtLeast(1); val ch = h.coerceAtLeast(1)
        val k = minOf(1f, MAX_SIDE.toFloat() / maxOf(cw, ch))
        return (cw * k).toInt().coerceAtLeast(1) to (ch * k).toInt().coerceAtLeast(1)
    }

    /**
     * План отрисовки элемента [src] (PSD-источник - [psd] с вписыванием [fit]). Камера, служебные слои (Transform Layer,
     * путь, кости) и слои-маски не рисуются; скрытые слои и группы (глаз в списке слоёв) - тоже.
     */
    fun plan(src: ProjectData, psd: List<LayerInfo>?, fit: Affine2D): Plan {
        val (pw, ph) = size(src.meta.width, src.meta.height)
        val k = pw.toFloat() / src.meta.width.coerceAtLeast(1)
        val cameras = src.media.filter { it.kind == MediaKind.CAMERA }.mapTo(HashSet()) { it.id }
        val rigs = src.media.filter { it.isRig }.mapTo(HashSet()) { it.id }
        val masks = src.layerProps.values.mapNotNullTo(HashSet()) { p -> p.mask.takeIf { it >= 0 } }
        val layers = ElementInsert.layersOf(src, psd).filter { it.id !in cameras }.map { l ->
            val p = src.layerProps[l.id] ?: return@map l
            l.copy(name = p.name ?: l.name, opacity = p.opacity, isVisible = l.isVisible && p.visible, blendMode = p.blend,
                isClipped = p.clip && l.kind == LayerKind.LAYER)
        }
        val ids = layers.mapTo(HashSet()) { it.id }
        val transforms = HashMap<Int, LayerTransform>()
        for (id in ids) {
            val t = src.tracks[id]?.evaluate(0) ?: src.base[id] ?: continue
            transforms[id] = t
        }
        val roots = SceneTree.build(layers, src.pivots.filterKeys { it in ids })
        val scene = SceneBuilder.buildTree(roots, src.meta.width, src.meta.height, transforms, rootWorld0 = fit,
            nullIds = rigs, maskSources = masks)
        val toPreview = Affine2D.scale(k, k)
        val draws = ArrayList<Draw>()
        val stack = ArrayList<Float>()
        var alpha = 1f
        val ops = scene.ops; val pr = scene.params
        var i = 0; var j = 0
        while (i + 3 < ops.size && j + 7 < pr.size) {
            val op = ops[i]; val id = ops[i + 1]; val blend = ops[i + 2]; val flags = ops[i + 3]
            val opacity = pr[j + 6]
            when (op) {
                SceneBuilder.OP_BEGIN_GROUP -> { stack += alpha; if (flags and SceneBuilder.FLAG_MASK_SRC == 0) alpha *= opacity }
                SceneBuilder.OP_END_GROUP -> { alpha = if (stack.isEmpty()) 1f else stack.removeAt(stack.size - 1) }
                SceneBuilder.OP_LAYER -> if (flags and SceneBuilder.FLAG_MASK_SRC == 0 && id !in masks && id !in rigs) {
                    val m = Affine2D(pr[j], pr[j + 1], pr[j + 2], pr[j + 3], pr[j + 4], pr[j + 5])
                    val a = (opacity * alpha).coerceIn(0f, 1f)
                    if (a > 0f) draws += Draw(id, toPreview * m, a, blend, flags and SceneBuilder.FLAG_CLIPPED != 0)
                }
            }
            i += 4; j += 8
        }
        return Plan(pw, ph, src.meta.background, draws)
    }
}
