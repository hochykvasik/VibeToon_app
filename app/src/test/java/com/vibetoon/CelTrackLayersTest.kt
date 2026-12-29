package com.vibetoon

import com.vibetoon.domain.perf.OnionTaskGate
import com.vibetoon.domain.project.CelLayer
import com.vibetoon.domain.project.CelStack
import com.vibetoon.domain.project.CelTrackLayer
import com.vibetoon.domain.project.CelTrackStack
import com.vibetoon.domain.project.FrameCell
import com.vibetoon.domain.project.MediaItem
import com.vibetoon.domain.project.MediaKind
import com.vibetoon.domain.project.ProjectData
import com.vibetoon.domain.project.ProjectJson
import com.vibetoon.domain.project.ProjectMeta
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

    @Test fun fullTsprojRoundTripKeepsLegacyAndHybridCellsIdempotent() {
        val common = listOf(CelTrackLayer(0, "assets/line.png", name = "Line"))
        val media = MediaItem(7, MediaKind.IMAGE, "draw", "assets/base.png", 32, 32,
            cells = listOf(FrameCell(0, "assets/base.png", 3, listOf(CelLayer(0), CelLayer(1, "assets/color.png")))), celLayers = common)
        val data = ProjectData(ProjectMeta("p", "P", 32, 32), media = listOf(media))
        val first = ProjectJson.encode(data)
        val decoded = ProjectJson.decode(first).getOrThrow()
        val second = ProjectJson.encode(decoded)
        assertEquals(first, second)
        assertEquals(common, decoded.media.single().celLayers)
        assertEquals(listOf(0, 1), decoded.media.single().cells.single().layers.map { it.id })
        val report = com.vibetoon.domain.project.ProjectArchive.prepareJson(second, "copy", 10L, emptyList()) { it == "assets/base.png" }
        assertEquals(setOf("assets/color.png", "assets/line.png"), report.missing.toSet())
    }
}
