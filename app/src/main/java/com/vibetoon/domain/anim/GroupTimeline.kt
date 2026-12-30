package com.vibetoon.domain.anim

import com.vibetoon.domain.project.Clip
import com.vibetoon.domain.project.TimelineSplit

/**
 * Спринт 1 / шаг 1: операции таймлайна папки над её содержимым (чистая логика, без Android и GL).
 *
 * Перенос, растяжка, разрезка и сжатие действуют на все плашки содержимого [members] (слои, вложенные папки и их
 * ворота). Ключи содержимого едут вместе с плашками, если включена настройка «Ключи вместе с папкой» ([keysFollow]);
 * выключена - плашки меняются, а ключи стоят на месте по кадрам. Всё возвращается новыми картами, исходные не меняются.
 */
object GroupTimeline {
    /** Логический ключ настройки «ключи вместе с папкой» (хранение и переключатель в UI - следующий блок шага). По умолчанию - включено. */
    const val KEYS_FOLLOW_PREF = "timeline_group_keys_follow"
    const val KEYS_FOLLOW_DEFAULT = true

    /** Сохранённое значение настройки или по умолчанию (включено). */
    fun keysFollow(stored: Boolean?): Boolean = stored ?: KEYS_FOLLOW_DEFAULT

    /** Плашки и дорожки после операции. */
    class Result(val clips: Map<Int, Clip>, val tracks: Map<Int, AnimationTrack>)

    /**
     * Перенос содержимого папки на [delta] кадров целиком (длины сохраняются). Сдвиг ограничен началом проекта, концом
     * [duration] и - при [follow] - кадрами ключей: ни одна плашка и ни один ключ не уходит за границы, поэтому
     * ограничивается весь перенос, а не отдельный слой (относительный ритм сохраняется).
     */
    fun move(
        clips: Map<Int, Clip>, tracks: Map<Int, AnimationTrack>, members: Collection<Int>,
        delta: Int, duration: Int, follow: Boolean,
    ): Result {
        val d = duration.coerceAtLeast(1)
        val inClips = members.mapNotNull { id -> clips[id]?.let { id to it } }
        val keyFrames = if (follow) members.flatMap { tracksOf(it, tracks) }.map { it.frame } else emptyList()
        val lo = listOfNotNull(inClips.minOfOrNull { it.second.start }?.let { -it }, keyFrames.minOrNull()?.let { -it })
            .maxOrNull() ?: Int.MIN_VALUE
        val hi = listOfNotNull(
            inClips.minOfOrNull { d - it.second.end },
            keyFrames.maxOrNull()?.let { d - 1 - it },
        ).minOrNull() ?: Int.MAX_VALUE
        val s = if (lo > hi) 0 else delta.coerceIn(lo, hi)
        val outClips = LinkedHashMap(clips)
        for ((id, c) in inClips) outClips[id] = c.copy(start = c.start + s, end = c.end + s)
        val outTracks = if (follow) KeyFollow.shiftLayers(tracks, members, s) else tracks
        return Result(outClips, outTracks)
    }

    /**
     * Растяжка или сжатие содержимого: отрезок папки [oldStart, oldEnd) переходит в [newStart, newEnd), плашки
     * пропорционально ([GroupRescale.rescale]). Ключи - той же формулой ([KeyFollow.rescaleLayers]) при [follow].
     */
    fun stretch(
        clips: Map<Int, Clip>, tracks: Map<Int, AnimationTrack>, members: Collection<Int>,
        oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int, duration: Int, follow: Boolean,
    ): Result {
        val inClips = LinkedHashMap<Int, Clip>()
        for (id in members) clips[id]?.let { inClips[id] = it }
        val scaled = GroupRescale.rescale(inClips, oldStart, oldEnd, newStart, newEnd, duration)
        val outClips = LinkedHashMap(clips)
        outClips.putAll(scaled)
        val outTracks = if (follow) KeyFollow.rescaleLayers(tracks, members, oldStart, oldEnd, newStart, newEnd) else tracks
        return Result(outClips, outTracks)
    }

    /**
     * Разрезка содержимого на кадре [frame]: плашки, внутри которых кадр (строго внутри), делятся на две части.
     * Результат - id плашки -> (левая, правая). Ключи при разрезке не трогаются: они остаются на своих кадрах.
     */
    fun cut(clips: Map<Int, Clip>, members: Collection<Int>, frame: Int): Map<Int, Pair<Clip, Clip>> {
        val ids = members.filter { clips[it] != null }
        val inside = TimelineSplit.clipsInside(ids.map { clips.getValue(it) }, frame)
        return inside.mapKeys { ids[it.key] }
    }

    private fun tracksOf(layer: Int, tracks: Map<Int, AnimationTrack>): List<Keyframe> =
        TrackGroups.ids(layer, tracks).flatMap { tracks[it]?.keys.orEmpty() }
}
