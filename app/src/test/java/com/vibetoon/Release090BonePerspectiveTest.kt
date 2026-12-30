package com.vibetoon

import com.vibetoon.domain.anim.BonePerspective
import com.vibetoon.domain.anim.BoneSeg
import org.junit.Assert.assertEquals
import org.junit.Test

/** 0.9.0: перспектива кости - математика локальной системы кости и тождественность без смещений. */
class Release090BonePerspectiveTest {

    private val horizontal = BoneSeg(id = 200_001, hx = 0f, hy = 0f, tx = 100f, ty = 0f)
    private val vertical = BoneSeg(id = 200_002, hx = 0f, hy = 0f, tx = 0f, ty = 100f)
    // правые углы (1 и 2) шире на половину длины кости, левые на месте
    private val widenTail = floatArrayOf(0f, 0f, 0.5f, 0f, 0.5f, 0f, 0f, 0f)

    private fun assertPoint(x: Float, y: Float, p: Pair<Float, Float>) {
        assertEquals(x, p.first, 1e-3f)
        assertEquals(y, p.second, 1e-3f)
    }

    @Test fun withoutOffsetsThePointStaysPut() {
        assertPoint(37f, -12f, BonePerspective.map(37f, -12f, horizontal, null))
        assertPoint(37f, -12f, BonePerspective.map(37f, -12f, horizontal, FloatArray(8)))
    }

    @Test fun jointStaysFixedWhenTheTailIsWidened() {
        assertPoint(0f, 0f, BonePerspective.map(0f, 0f, horizontal, widenTail))
    }

    @Test fun tailMovesAlongTheBoneWithTheCorner() {
        // конец кости (100, 0) уезжает на 1.5 длины вдоль кости
        assertPoint(150f, 0f, BonePerspective.map(100f, 0f, horizontal, widenTail))
    }

    @Test fun worksForAnyBoneDirection() {
        // та же перспектива для вертикальной кости: конец (0, 100) уезжает на (0, 150)
        assertPoint(0f, 150f, BonePerspective.map(0f, 100f, vertical, widenTail))
        assertPoint(0f, 0f, BonePerspective.map(0f, 0f, vertical, widenTail))
    }

    @Test fun degenerateBoneIsLeftAlone() {
        val dot = BoneSeg(id = 200_003, hx = 5f, hy = 5f, tx = 5f, ty = 5f)
        assertPoint(9f, 9f, BonePerspective.map(9f, 9f, dot, widenTail))
    }
}
