package com.vibetoon

import com.vibetoon.domain.model.GroupNode
import com.vibetoon.domain.model.LeafNode
import com.vibetoon.domain.model.Node
import com.vibetoon.domain.project.BlendMode
import com.vibetoon.domain.project.CelLayer
import com.vibetoon.domain.project.CelRender
import com.vibetoon.domain.project.CelStack
import com.vibetoon.domain.render.SceneBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.9.0 (Блок 2, проход 2): копии слоёв кадра в дереве сцены, их id и карты деформаций владельца. */
class CelRenderTest {
    private fun leaf(id: Int) = LeafNode(id, "L$id", true, 1f, "norm", false, 0, 0, 10, 10)
    private fun group(id: Int, vararg kids: Node) = GroupNode(id, "G$id", true, 1f, "norm", kids.toList(), 0f, 0f)
    private fun copy(owner: Int, layer: Int, blend: Int = BlendMode.NORMAL, clip: Boolean = false) =
        CelRender.Copy(CelRender.id(owner, layer)!!, owner, CelLayer(layer, "assets/c$layer.png", blend, 0.5f, true, clip))

    @Test fun hybridOrderAndFreshDuplicateSlots() {
        val shared = copy(2, 128)
        val local = copy(2, 1)
        val out = CelRender.insert(listOf(leaf(2)), listOf(shared, local), mapOf(2 to CelLayer(0, clip = true)))
        assertEquals(listOf(shared.id, 2, local.id), out.map { it.id })
        assertTrue((out[1] as LeafNode).clipped)
        val full = List(CelStack.MAX_LAYERS) { CelLayer(it, "assets/$it.png", group = 2) }
        val duplicate = CelStack.rekeyDuplicate(full)
        assertEquals(0, duplicate.first().id)
        assertEquals(full.size, duplicate.map { it.id }.distinct().size)
        assertTrue(duplicate.drop(1).all { it.id in full.size..127 && it.group == 2 })
    }

    @Test fun idRoundTripAndRanges() {
        val id = CelRender.id(12345, 7)!!
        assertTrue(CelRender.isId(id))
        assertEquals(12345, CelRender.ownerOf(id))
        assertEquals(-1, CelRender.ownerOf(12345))
        assertNull(CelRender.id(-1, 1))
        assertNull(CelRender.id(CelRender.MAX_OWNER, 1))
        assertNull(CelRender.id(3, 0))
        assertNull(CelRender.id(3, CelRender.SLOT))
    }

    @Test fun idsSitAbovePsdFormTexturesAndBelowIntMax() {
        val top = CelRender.id(CelRender.MAX_OWNER - 1, CelRender.SLOT - 1)!!
        assertTrue(top > 1_500_000_000)
        assertTrue(top < Int.MAX_VALUE)
        assertTrue(CelRender.isId(top))
    }

    @Test fun insertPlacesCopyRightAboveOwner() {
        val out = CelRender.insert(listOf(leaf(1), leaf(2), leaf(3)), listOf(copy(2, 1)))
        assertEquals(listOf(1, 2, CelRender.id(2, 1), 3), out.map { it.id })
        val c = out[2] as LeafNode
        assertEquals(false, c.clipped)
        assertEquals(0.5f, c.opacity, 0f)
        assertEquals(10, c.w)
    }

    @Test fun insertKeepsStackOrderInsideGroup() {
        val c1 = copy(2, 1)
        val c2 = copy(2, 2, BlendMode.MULTIPLY, clip = true)
        val out = CelRender.insert(listOf(group(10, leaf(1), leaf(2)), leaf(3)), listOf(c1, c2))
        val g = out[0] as GroupNode
        assertEquals(listOf(1, 2, c1.id, c2.id), g.children.map { it.id })
        val top = g.children[3] as LeafNode
        assertEquals(SceneBuilder.blendCode("mul "), SceneBuilder.blendCode(top.blend))
        assertTrue(top.clipped)
        assertEquals(listOf(10, 3), out.map { it.id })
    }

    @Test fun unchangedTreeKeepsIdentity() {
        val roots = listOf(group(10, leaf(1)), leaf(3))
        assertSame(roots, CelRender.insert(roots, emptyList()))
        assertSame(roots, CelRender.insert(roots, listOf(copy(99, 1))))
    }

    @Test fun aliasGivesCopyTheOwnerValue() {
        val m = mapOf(2 to "x", 5 to "y")
        val c = copy(2, 1)
        val out = CelRender.alias(m, listOf(c))
        assertEquals("x", out[c.id])
        assertEquals("x", out[2])
        assertEquals("y", out[5])
        assertSame(m, CelRender.alias(m, listOf(copy(9, 1))))
    }

    @Test fun blendKeysMatchSceneBuilderCodes() {
        assertEquals(SceneBuilder.BLEND_NORMAL, SceneBuilder.blendCode(CelRender.blendKey(BlendMode.NORMAL)))
        assertEquals(SceneBuilder.BLEND_MULTIPLY, SceneBuilder.blendCode(CelRender.blendKey(BlendMode.MULTIPLY)))
        assertEquals(SceneBuilder.BLEND_SCREEN, SceneBuilder.blendCode(CelRender.blendKey(BlendMode.SCREEN)))
        assertEquals(SceneBuilder.BLEND_OVERLAY, SceneBuilder.blendCode(CelRender.blendKey(BlendMode.OVERLAY)))
        assertEquals(SceneBuilder.BLEND_COLOR_BURN, SceneBuilder.blendCode(CelRender.blendKey(BlendMode.COLOR_BURN)))
        assertEquals(SceneBuilder.BLEND_DARKEN, SceneBuilder.blendCode(CelRender.blendKey(BlendMode.DARKEN)))
        assertEquals(SceneBuilder.BLEND_LIGHTEN, SceneBuilder.blendCode(CelRender.blendKey(BlendMode.LIGHTEN)))
    }

    @Test fun nextIdReusesSmallestFreeLayerId() {
        assertEquals(1, CelStack.nextId(listOf(CelLayer(0))))
        assertEquals(2, CelStack.nextId(listOf(CelLayer(0), CelLayer(1), CelLayer(3))))
    }

    @Test fun deterministicSlotSeparatesLayersOfSameOwner() {
        val a = CelRender.id(100_001, 1)!!
        val b = CelRender.id(100_001, 2)!!
        val shared = CelRender.id(100_001, 254)!!
        assertTrue(a != b && b != shared && a != shared)
        assertEquals(100_001, CelRender.ownerOf(a))
        assertEquals(100_001, CelRender.ownerOf(shared))
        assertEquals(a, CelRender.id(100_001, 1))   // тот же слот на любом кадре - файл в нём отслеживает celRenderFiles
    }

}
