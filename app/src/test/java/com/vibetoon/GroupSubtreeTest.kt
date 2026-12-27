package com.vibetoon

import com.vibetoon.domain.project.Clip
import com.vibetoon.domain.project.GroupSubtree
import com.vibetoon.domain.project.GroupSubtree.Node
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GroupSubtreeTest {
    private fun counter(start: Int): () -> Int {
        var next = start
        return { next++ }
    }

    // Папка 1 содержит слой 2, вложенную папку 3 (с слоем 4 и PSD-ребёнком 5), PSD-слой 6. Слой 7 вне папки.
    private val tree = listOf(
        Node(1, -1, false), Node(2, 1, false), Node(3, 1, false), Node(4, 3, false),
        Node(5, 3, true), Node(6, 1, true), Node(7, -1, false),
    )

    @Test
    fun copiesWholeSubtreeWithFreshIds() {
        val plan = GroupSubtree.plan(1, tree, counter(20))!!
        assertEquals(20, plan.root)
        assertEquals(mapOf(1 to 20, 2 to 21, 3 to 22, 4 to 23, 5 to 24, 6 to 25), plan.idMap)
    }

    @Test
    fun outsideLayersAreNotCopied() {
        val plan = GroupSubtree.plan(1, tree, counter(20))!!
        assertNull(plan.idMap[7])
    }

    @Test
    fun regroupKeepsNestingInCopy() {
        val plan = GroupSubtree.plan(1, tree, counter(20))!!
        assertEquals(setOf(21 to 20, 22 to 20, 23 to 22, 24 to 22, 25 to 20), plan.regroup.toSet())
    }

    @Test
    fun psdChildrenGoToQueueAndPlainGoToNormalCopy() {
        val plan = GroupSubtree.plan(1, tree, counter(20))!!
        assertEquals(listOf(5, 6), plan.psdIds)
        assertEquals(listOf(2, 3, 4), plan.plainIds)
    }

    @Test
    fun missingFolderGivesNull() {
        assertNull(GroupSubtree.plan(99, tree, counter(20)))
    }

    @Test
    fun cycleInDataDoesNotLoop() {
        val cyclic = listOf(Node(1, -1, false), Node(2, 3, false), Node(3, 2, false))
        val plan = GroupSubtree.plan(1, cyclic, counter(10))!!
        assertEquals(mapOf(1 to 10), plan.idMap)
    }

    @Test
    fun remapKeepsClipLengthAndStart() {
        val plan = GroupSubtree.plan(1, tree, counter(20))!!
        val clips = mapOf(2 to Clip(3, 13), 3 to Clip(0, 30), 4 to Clip(5, 9))
        val out = GroupSubtree.remapClips(clips, plan.idMap)
        assertEquals(Clip(3, 13), out[21])
        assertEquals(Clip(0, 30), out[22])
        assertEquals(Clip(5, 9), out[23])
        assertNull(out[7])
    }

    @Test
    fun expandAddsAllDescendantsOfSelectedFolder() {
        // папка 1: слой 2, папка 3 (слой 4, PSD 5), PSD 6; 7 вне папки
        val all = GroupSubtree.expand(listOf(1), tree)
        assertEquals(setOf(1, 2, 3, 4, 5, 6), all)
        assertEquals(setOf(3, 4, 5), GroupSubtree.expand(listOf(3), tree))
    }

    @Test
    fun expandKeepsOutsideLayersOutAndSurvivesCycles() {
        assertEquals(setOf(7), GroupSubtree.expand(listOf(7), tree))
        val cyclic = listOf(Node(1, 2, false), Node(2, 1, false), Node(3, -1, false))
        assertEquals(setOf(1, 2), GroupSubtree.expand(listOf(1), cyclic))
    }
}
