package com.vibetoon.domain.project

import com.vibetoon.domain.anim.PadDef
import com.vibetoon.domain.anim.PadXf
import com.vibetoon.domain.anim.TrackGroups

/**
 * 0.8.37: слой-владелец id дорожки или записи `base`. Дорожки вершин сеток, пинов, точек Warp/Perspective, эффектов,
 * текста лежат в своих диапазонах id, но принадлежат слою ([TrackGroups.ownerOf]); незаписанные формы и трансформации
 * 2D-контроллеров в `base` - тоже ([PadDef], [PadXf]). Нужно, чтобы (1) новый слой никогда не получал id слоя, чьи
 * данные ещё лежат в проекте ([MediaIdAllocator] видит и такие id), (2) проверка целостности находила записи слоёв,
 * которых нет.
 */
object LayerIdSpace {
    /** Владелец [id]: id слоя или узла (в том числе кость, если это id кости); null - не принадлежит слою. */
    fun owner(id: Int): Int? = when {
        PadDef.isPendingId(id) -> PadDef.layerOf(id)
        PadXf.isId(id) -> PadXf.layerOf(id)
        else -> TrackGroups.ownerOf(id)
    }

    /** Владельцы всех [ids] (без повторов). */
    fun owners(ids: Iterable<Int>): Set<Int> {
        val out = HashSet<Int>()
        for (id in ids) owner(id)?.let { out += it }
        return out
    }
}
