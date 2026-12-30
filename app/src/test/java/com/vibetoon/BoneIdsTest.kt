package com.vibetoon

import com.vibetoon.domain.anim.BoneIds
import com.vibetoon.domain.anim.MeshMath
import com.vibetoon.domain.project.BONE_ID_BASE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoneIdsTest {
    private val b = BONE_ID_BASE

    @Test fun emptyProjectStartsAtBase() {
        assertEquals(b, BoneIds.next(emptyList(), emptyMap(), emptyList(), emptyList(), emptyList()))
    }

    @Test fun nextFollowsLiveBones() {
        assertEquals(b + 2, BoneIds.next(listOf(b, b + 1), emptyMap(), emptyList(), emptyList(), emptyList()))
    }

    /** Удалённая кость b+5 ещё в таргете контроллера: новая кость не получает её id. */
    @Test fun deletedBoneIdIsNotReusedWhileTargetRemains() {
        assertEquals(b + 6, BoneIds.next(listOf(b), emptyMap(), listOf(b + 5), emptyList(), emptyList()))
    }

    @Test fun staleTrackAndBaseIdsCountToo() {
        assertEquals(b + 4, BoneIds.next(listOf(b), emptyMap(), emptyList(), listOf(b + 3), emptyList()))
        assertEquals(b + 8, BoneIds.next(listOf(b), emptyMap(), emptyList(), emptyList(), listOf(b + 7)))
    }

    @Test fun linksCountBothEnds() {
        assertEquals(b + 10, BoneIds.next(listOf(b), mapOf((b + 9) to b), emptyList(), emptyList(), emptyList()))
        assertEquals(b + 12, BoneIds.next(listOf(b), mapOf(b to (b + 11)), emptyList(), emptyList(), emptyList()))
    }

    /** Вершины сеток (от [MeshMath.ID_BASE]) и эффекты (отрицательные) не сдвигают id костей. */
    @Test fun vertexAndEffectIdsAreIgnored() {
        val vertex = MeshMath.vertexId(3, 0)
        assertEquals(b, BoneIds.next(emptyList(), emptyMap(), emptyList(), listOf(vertex, -5), emptyList()))
        assertFalse(BoneIds.isBoneRange(vertex))
        assertTrue(BoneIds.isBoneRange(b))
        assertTrue(BoneIds.isBoneRange(MeshMath.ID_BASE - 1))
    }

    /** Во view-модели: id костей - через [BoneIds] по всем ссылкам; удаление костей снимает их таргеты с контроллеров. */
    @Test fun viewModelUsesReferencesAndPrunesPadTargets() {
        val vm = java.io.File("src/main/java/com/vibetoon/ui/MainViewModel.kt").readText()
        val next = vm.substring(vm.indexOf("private fun nextBoneId()"), vm.indexOf("private fun nextBoneId()") + 400)
        assertTrue(next.contains("BoneIds.next("))
        assertTrue(next.contains("_pads.value.flatMap"))
        val del = vm.substring(vm.indexOf("private fun deleteBones("), vm.indexOf("private fun deleteBones(") + 1200)
        assertTrue(del.contains("_pads.value = _pads.value.map { p -> all.fold(p) { acc, id -> acc.withoutLayer(id) } }"))
    }
}
