package com.vibetoon.domain.project

import com.vibetoon.domain.anim.AnimationTrack
import com.vibetoon.domain.anim.PadTarget
import com.vibetoon.domain.anim.PadXf
import com.vibetoon.domain.raster.LayerDetach
import com.vibetoon.domain.vector.VectorShape

/** Координаты PSD редактор вписывает сам. Здесь переносим только то, что задано в пикселях холста. */
internal fun ProjectData.fitArchiveCanvas(): ProjectData {
    val w = meta.width
    val h = meta.height
    if (maxOf(w, h) <= ProjectMath.MAX_SIZE) {
        if (minOf(w, h) >= ProjectMath.MIN_SIZE) return this
        return copy(meta = meta.copy(width = ProjectMath.clampSize(w), height = ProjectMath.clampSize(h)))
    }

    val (width, height) = ProjectArchive.psdCanvas(w, h)
    val fit = ProjectMath.fit(w, h, width, height)
    val scale = fit.a
    fun x(v: Float) = v * scale + fit.tx
    fun y(v: Float) = v * scale + fit.ty

    // В base и tracks хранятся также доли деформаций, проценты пути и другие параметры.
    val canvasIds = media.filter { it.isVisual }.mapTo(mutableSetOf()) { it.id }
    bones.mapTo(canvasIds) { it.id }
    fun inCanvas(id: Int) = id in canvasIds || (PadXf.isId(id) && PadXf.layerOf(id) in canvasIds)

    fun shape(v: VectorShape): VectorShape = v.copy(
        pts = v.pts.mapIndexed { i, p -> if (i % 2 == 0) x(p) else y(p) },
        handles = v.handles.map { it * scale }, width = v.width * scale,
        parts = v.parts.map(::shape)
    )

    fun layer(item: MediaItem): MediaItem {
        if (!item.isVisual) return item
        return item.copy(
            x = x(item.x), y = y(item.y), w = item.w * scale, h = item.h * scale,
            textSize = if (item.isText) item.textSize * scale else item.textSize,
            strokeWidth = if (item.isText) item.strokeWidth * scale else item.strokeWidth,
            vectors = item.vectors.map(::shape)
        )
    }

    fun target(t: PadTarget): PadTarget {
        if (t.layer !in canvasIds || t.xforms.isEmpty()) return t
        return t.withXforms(t.xforms.map { values ->
            values?.copyOf()?.apply {
                this[PadXf.DX] *= scale
                this[PadXf.DY] *= scale
            }
        })
    }

    return copy(
        meta = meta.copy(width = width, height = height),
        media = media.map(::layer),
        base = base.mapValues { (id, t) -> if (inCanvas(id)) LayerDetach.transform(t, scale) else t },
        tracks = tracks.mapValues { (id, track) ->
            if (inCanvas(id)) AnimationTrack(track.layerId, LayerDetach.keys(track.keys, scale)) else track
        },
        bones = bones.map { it.copy(hx = x(it.hx), hy = y(it.hy), tx = x(it.tx), ty = y(it.ty)) },
        pivots = pivots.mapValues { (id, p) -> if (id in canvasIds) LayerDetach.pivot(fit, p) else p },
        groupDeformationAnchors = groupDeformationAnchors.mapValues { (id, a) ->
            if (id in canvasIds) GroupDeformationAnchor(x(a.x), y(a.y), a.width * scale, a.height * scale) else a
        },
        paramPads = paramPads.map { pad -> pad.copy(targets = pad.targets.map(::target)) }
    )
}
