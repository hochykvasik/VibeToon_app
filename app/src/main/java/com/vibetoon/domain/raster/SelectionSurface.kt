package com.vibetoon.domain.raster

import com.vibetoon.domain.project.MediaItem

/** Destination for a transform in source coordinates. Keep the original texture for Undo. */
internal class SelectionSurface private constructor(
    val before: ExpandedLayerSnapshot.State,
    val after: ExpandedLayerSnapshot.State,
    val left: Int, val top: Int
) {
    val selection = ByteArray(after.width * after.height)
    fun index(x: Int, y: Int) = (y - top) * after.width + x - left

    companion object {
        fun create(media: MediaItem, rgba: ByteArray, offset: Int, w: Int, h: Int, mask: ByteArray,
                   l: Double, t: Double, r: Double, b: Double, budget: Long, expand: Boolean): SelectionSurface? {
            if (!(l < r && t < b)) return null
            val left = minOf(0.0, l)
            val top = minOf(0.0, t)
            val width = maxOf(w.toDouble(), r) - left
            val height = maxOf(h.toDouble(), b) - top
            if (width > ExpandedSelectionMove.EXPANDED_MAX_SIDE || height > ExpandedSelectionMove.EXPANDED_MAX_SIDE) return null
            val nw = width.toInt()
            val nh = height.toInt()
            val changed = nw != w || nh != h
            if (changed && !expand) return null
            val pixels = nw.toLong() * nh
            if (pixels > ExpandedSelectionMove.EXPANDED_MAX_PIXELS ||
                9L * w * h + 13L * pixels + 8L * 1024 * 1024 > budget) return null
            val updated = if (!changed) media else media.copy(
                srcWidth = nw, srcHeight = nh, x = media.x + left.toFloat() * (media.w / w),
                y = media.y + top.toFloat() * (media.h / h), w = nw * (media.w / w), h = nh * (media.h / h))
            if (!updated.x.isFinite() || !updated.y.isFinite() || !updated.w.isFinite() || !updated.h.isFinite()) return null
            val before = rgba.copyOfRange(offset, offset + w * h * 4)
            val after = ByteArray(nw * nh * 4)
            val surface = SelectionSurface(ExpandedLayerSnapshot.State(media, w, h, before),
                ExpandedLayerSnapshot.State(updated, nw, nh, after), left.toInt(), top.toInt())
            for (y in 0 until h) {
                val start = surface.index(0, y) * 4
                System.arraycopy(before, y * w * 4, after, start, w * 4)
                for (x in 0 until w) if (mask[y * w + x].toInt() != 0)
                    after.fill(0, start + x * 4, start + x * 4 + 4)
            }
            return surface
        }
    }
}
