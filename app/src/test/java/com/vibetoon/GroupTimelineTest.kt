package com.vibetoon

import com.vibetoon.domain.anim.AnimationTrack
import com.vibetoon.domain.anim.GroupTimeline
import com.vibetoon.domain.anim.Keyframe
import com.vibetoon.domain.project.Clip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupTimelineTest {
    private fun key(f: Int, dx: Float = 0f) = Keyframe(f, dx, 0f, 1f, 1f, 0f)

    private val clips = mapOf(2 to Clip(10, 30), 3 to Clip(20, 40))
    private val tracks = mapOf(2 to AnimationTrack(2, listOf(key(12), key(25, 5f))))

    @Test
    fun keysFollowDefaultsToOn() {
        assertTrue(GroupTimeline.keysFollow(null))
        assertEquals(false, GroupTimeline.keysFollow(false))
    }

    @Test
    fun moveShiftsClipsAndKeysTogether() {
        val r = GroupTimeline.move(clips, tracks, listOf(2, 3), 5, 100, follow = true)
        assertEquals(Clip(15, 35), r.clips[2])
        assertEquals(Clip(25, 45), r.clips[3])
        assertEquals(listOf(17, 30), r.tracks[2]!!.keys.map { it.frame })
    }

    @Test
    fun moveWithoutFollowKeepsKeysInPlace() {
        val r = GroupTimeline.move(clips, tracks, listOf(2, 3), 5, 100, follow = false)
        assertEquals(Clip(15, 35), r.clips[2])
        assertEquals(listOf(12, 25), r.tracks[2]!!.keys.map { it.frame })
    }

    @Test
    fun moveClampedToProjectStart() {
        val r = GroupTimeline.move(clips, tracks, listOf(2, 3), -50, 100, follow = true)
        assertEquals(Clip(0, 20), r.clips[2])
        assertEquals(Clip(10, 30), r.clips[3])
        assertEquals(listOf(2, 15), r.tracks[2]!!.keys.map { it.frame })
    }

    @Test
    fun moveClampedToProjectEnd() {
        val r = GroupTimeline.move(clips, tracks, listOf(2, 3), 500, 60, follow = false)
        assertEquals(Clip(30, 50), r.clips[2])
        assertEquals(Clip(40, 60), r.clips[3])
    }

    @Test
    fun stretchScalesClipsAndKeysProportionally() {
        // [10,40) -> [10,70): коэффициент 2
        val r = GroupTimeline.stretch(clips, tracks, listOf(2, 3), 10, 40, 10, 70, 100, follow = true)
        assertEquals(Clip(10, 50), r.clips[2])
        assertEquals(Clip(30, 70), r.clips[3])
        assertEquals(listOf(14, 40), r.tracks[2]!!.keys.map { it.frame })
    }

    @Test
    fun stretchWithoutFollowKeepsKeys() {
        val r = GroupTimeline.stretch(clips, tracks, listOf(2, 3), 10, 40, 10, 70, 100, follow = false)
        assertEquals(listOf(12, 25), r.tracks[2]!!.keys.map { it.frame })
        assertEquals(Clip(10, 50), r.clips[2])
    }

    @Test
    fun compressionShrinksClips() {
        // [10,40) -> [10,25): коэффициент 0.5
        val r = GroupTimeline.stretch(clips, tracks, listOf(2, 3), 10, 40, 10, 25, 100, follow = true)
        assertEquals(Clip(10, 20), r.clips[2])
        assertEquals(Clip(15, 25), r.clips[3])
    }

    @Test
    fun cutSplitsClipsStrictlyInside() {
        val parts = GroupTimeline.cut(clips, listOf(2, 3), 25)
        assertEquals(setOf(2, 3), parts.keys)
        assertEquals(Clip(10, 25), parts[2]!!.first)
        // правая половина читает источник со смещения 15 (кадры от начала левой части)
        assertEquals(Clip(25, 30, offset = 15), parts[2]!!.second)
    }

    @Test
    fun cutOnEdgeSkipsClipsWhereFrameIsOnBoundary() {
        // кадр 30 - край плашки 2 (10..30): её не режем; внутри плашки 3 (20..40) - режем
        val parts = GroupTimeline.cut(clips, listOf(2, 3), 30)
        assertEquals(setOf(3), parts.keys)
    }
}
