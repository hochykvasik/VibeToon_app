package com.vibetoon

import com.vibetoon.domain.anim.ParamPad
import com.vibetoon.domain.anim.PadAxis
import com.vibetoon.domain.anim.PadBindings
import com.vibetoon.domain.anim.PadTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Дубль 2D-контроллера: привязка слоя переходит на копию с теми же формами, трансформациями и деформациями узлов;
 * контроллеры без исходного слоя не меняются (тот же объект), повторный перенос ничего не добавляет.
 */
class PadBindingsTest {

    private fun pad(id: Int, vararg targets: PadTarget) =
        ParamPad(id, "p$id", targets.toList(), PadAxis("X", 2), PadAxis("Y", 0))

    private val shape = floatArrayOf(1f, 2f, 3f, 4f, 5f, 6f)
    private val xf = floatArrayOf(10f, 0f, 0f, 0f, 0.5f, 0f)

    @Test fun copyGetsTheSameBindingAndKeepsTheOriginal() {
        val src = pad(1, PadTarget(10, 3, listOf(null, shape, null), listOf(xf, null, null), emptyList()))
        val out = PadBindings.cloned(listOf(src), 10, 20)
        val p = out.single()
        assertNotNull(p.target(20))
        val copy = p.target(20)!!
        assertEquals(3, copy.vertexCount)
        assertSame(shape, copy.shape(1))
        assertSame(xf, copy.xform(0))
        assertNotNull("исходная привязка на месте", p.target(10))
        assertEquals(setOf(10, 20), p.layers.toSet())
        assertTrue("ключ узла 1 виден у копии", p.isKeyed(1))
    }

    @Test fun padsWithoutSourceAreTheSameObjects() {
        val other = pad(2, PadTarget(99, 3, listOf(shape), emptyList(), emptyList()))
        val out = PadBindings.cloned(listOf(other), 10, 20)
        assertSame(other, out.single())
    }

    @Test fun repeatedCloneAddsNothing() {
        val src = pad(1, PadTarget(10, 3, listOf(shape), emptyList(), emptyList()))
        val once = PadBindings.cloned(listOf(src), 10, 20)
        val twice = PadBindings.cloned(once, 10, 20)
        assertSame(once, twice)
        assertEquals(2, twice.single().targets.size)
    }

    @Test fun sameOrNegativeIdsAreIgnored() {
        val src = listOf(pad(1, PadTarget(10, 3, listOf(shape), emptyList(), emptyList())))
        assertSame(src, PadBindings.cloned(src, 10, 10))
        assertSame(src, PadBindings.cloned(src, -1, 20))
        assertSame(src, PadBindings.cloned(src, 10, -1))
    }

    @Test fun copyOfAControllerWithoutMeshKeepsTransformOnly() {
        val src = pad(1, PadTarget(10, 0, emptyList(), listOf(xf), emptyList()))
        val withCopy = PadBindings.cloned(listOf(src), 10, 20).single()
        assertNotNull(withCopy.target(20))
        val copy = withCopy.target(20)!!
        assertEquals(0, copy.vertexCount)
        assertNull(copy.shape(0))
        assertSame(xf, copy.xform(0))
    }

    @Test fun wiringMainViewModelUsesTheHelper() {
        val vm = File(listOf("src/main/java/com/vibetoon/ui/MainViewModel.kt", "app/src/main/java/com/vibetoon/ui/MainViewModel.kt").first { File(it).exists() }).readText()
        assertTrue("cloneDeformers переносит привязку контроллера", vm.contains("PadBindings.cloned(_pads.value, from, to)"))
        val copyBody = vm.substringAfter("private fun copyMediaLayer(").substringBefore("fun duplicateLayer(")
        assertTrue("привязка к костям у копии всегда", copyBody.contains("_links.value[id]?.let { _links.value = _links.value + (newId to it) }"))
        assertTrue("точка вращения у копии", copyBody.contains("pivotOverrides[id]?.let { pivotOverrides = pivotOverrides + (newId to it) }"))
        val drag = vm.substringAfter("fun padDrag(").substringBefore("\n        val f = _frame.value")
        assertTrue("жест без активного контроллера даёт подсказку при отпускании", drag.contains("if (end) padMsg(padStatus(null))"))
        assertTrue("сообщение о цели деформации", vm.contains("private val DEFORM_TARGET_HINT"))
        assertTrue(vm.substringAfter("fun setPerspTool(").substringBefore("private fun ensurePersp").contains("padMsg(DEFORM_TARGET_HINT)"))
        assertTrue(vm.substringAfter("fun setWarpTool(").substringBefore("/** Временный").contains("padMsg(DEFORM_TARGET_HINT)"))
    }
}
