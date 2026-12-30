package com.vibetoon

import com.vibetoon.domain.model.GroupSelection
import org.junit.Assert.assertEquals
import org.junit.Test

class GroupSelectionTest {
    // 1 - папка: в ней 2 (слой) и 3 (вложенная папка с 4); 5 - слой вне папки; 150 - кость (id от 100)
    private val parentOf = mapOf(2 to 1, 3 to 1, 4 to 3, 5 to -1, 150 to 1)

    @Test fun folderSelectsAllNestedLayersAndSubfolders() {
        assertEquals(listOf(1, 2, 3, 4), GroupSelection.withContents(1, parentOf, 100).toList())
    }

    @Test fun nestedFolderSelectsOnlyItsOwnContents() {
        assertEquals(listOf(3, 4), GroupSelection.withContents(3, parentOf, 100).toList())
    }

    @Test fun plainLayerSelectsOnlyItself() {
        assertEquals(listOf(5), GroupSelection.withContents(5, parentOf, 100).toList())
    }

    @Test fun boneChildrenAreNotPulledIntoFolderSelection() {
        assertEquals(listOf(1, 2, 3, 4), GroupSelection.withContents(1, parentOf, 100).toList())
    }

    @Test fun selectedBoneItselfIsKept() {
        assertEquals(listOf(150), GroupSelection.withContents(150, parentOf, 100).toList())
    }

    @Test fun selectedFolderComesFirst() {
        assertEquals(1, GroupSelection.withContents(1, parentOf, 100).first())
    }
}
