package com.vibetoon

import com.vibetoon.domain.perf.OnionTaskGate
import com.vibetoon.domain.project.CelLayer
import com.vibetoon.domain.project.CelStack
import com.vibetoon.domain.project.CelTrackLayer
import com.vibetoon.domain.project.CelTrackStack
import com.vibetoon.domain.project.FrameCell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CelTrackLayersTest {
    @Test fun legacyCellStillHasOnlyBaseLayer() {
        val cell = FrameCell(0, "assets/a.png")
        assertTrue(CelStack.isLegacy(cell))
        assertEquals(1, CelStack.effective(cell).size)
    }

    @Test fun sharedLayersAreBelowLocalLayersAndRoundTripMaps() {
        val common = listOf(CelTrackLayer(0, "assets/line.png", name = "Line"))
        val cell = FrameCell(0, "assets/base.png", layers = listOf(CelLayer(1, "assets/color.png")))
        val effective = CelTrackStack.effective(common, cell)
        assertEquals(listOf(CelTrackStack.COMMON_BASE_ID, 0, 1), effective.map { it.id })
        assertEquals(common.single(), CelTrackStack.parse(listOf(CelTrackStack.toMap(common.single()))).single())
    }

    @Test fun onionGateDropsStaleGeneration() {
        val gate = OnionTaskGate()
        val old = gate.next()
        val now = gate.next()
        assertFalse(gate.isCurrent(old))
        assertTrue(gate.isCurrent(now))
    }
}
