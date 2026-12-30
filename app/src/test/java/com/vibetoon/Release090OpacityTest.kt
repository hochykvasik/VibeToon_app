package com.vibetoon

import com.vibetoon.domain.anim.LayerClone
import com.vibetoon.domain.anim.PadDef
import com.vibetoon.domain.anim.PadXf
import com.vibetoon.domain.render.LayerTransform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.9.0: прозрачность (opacity) в трансформации 2D-контроллера: старые 5-числовые массивы и дубли не теряют яркость. */
class Release090OpacityTest {

    @Test fun legacyFiveNumberTransformKeepsOpacity() {
        // массив из 5 чисел (проект до прозрачности): сдвиг применяется, яркость слоя не меняется
        val r = PadXf.apply(LayerTransform(opacity = 0.6f), floatArrayOf(10f, 0f, 0f, 0f, 0f))
        assertEquals(10f, r.dx, 1e-5f)
        assertEquals(0.6f, r.opacity, 1e-6f)
    }

    @Test fun neutralOpacityIsNotAPendingEdit() {
        val base = HashMap<Int, LayerTransform>()
        val raw = LayerTransform(dx = 1f)
        PadXf.store(base, 3, raw, raw)
        assertNull(base[PadXf.id(3)])
        assertNull(PadXf.pending(base, 3))
    }

    @Test fun opacityDeltaIsRecordedAndClampedToRange() {
        val base = HashMap<Int, LayerTransform>()
        val raw = LayerTransform(opacity = 1f)
        PadXf.store(base, 3, raw, raw.copy(opacity = 0.25f))
        assertEquals(-0.75f, PadXf.pending(base, 3)!![PadXf.OPA], 1e-5f)
        // 0.5 + (-0.75) уходит ниже нуля: итог зажат в [0, 1]
        assertEquals(0f, PadXf.applyPending(LayerTransform(opacity = 0.5f), base[PadXf.id(3)]).opacity, 1e-6f)
    }

    @Test fun cloneCarriesPendingTransformAndDeformationToCopy() {
        val base = HashMap<Int, LayerTransform>()
        base[PadXf.id(3)] = LayerTransform(dx = 4f, opacity = 0.5f)
        base[PadDef.pendingId(3, 2)] = LayerTransform(dx = 0.1f)
        val out = LayerClone.pending(3, 7, base, 2f)
        assertEquals(8f, out[PadXf.id(7)]!!.dx, 1e-5f)            // PSD-копия: сдвиг умножается на масштаб
        assertEquals(0.5f, out[PadXf.id(7)]!!.opacity, 1e-6f)     // прозрачность масштабом не меняется
        assertEquals(0.1f, out[PadDef.pendingId(7, 2)]!!.dx, 1e-6f)
        assertTrue("чужой слой не копируется", LayerClone.pending(5, 7, base).isEmpty())
    }
}
