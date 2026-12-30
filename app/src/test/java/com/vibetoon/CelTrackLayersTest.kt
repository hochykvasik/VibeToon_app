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
    @Test fun deformationRoundTripAndIsolation() {
        val warp = List(32) { if (it == 2) .25f else 0f }
        val corners = List(8) { if (it == 0) .1f else 0f }
        val local = CelLayer(1, "assets/color.png", group = 2, warp = warp, perspective = corners)
        val common = CelTrackLayer(1, "assets/ink.png", group = 2, warp = warp, perspective = corners)
        assertEquals(local, CelStack.parse(listOf(CelStack.toMap(CelLayer(0)), CelStack.toMap(local))).last())
        assertEquals(common, CelTrackStack.parse(listOf(CelTrackStack.toMap(common))).single())
        val owner = FloatArray(32) { .5f }
        val copy = com.vibetoon.domain.project.CelRender.Copy(123, 1, local)
        val out = com.vibetoon.domain.project.CelRender.deformation(mapOf(1 to owner), listOf(copy), emptyMap(), false)
        assertEquals(.75f, out.getValue(123)[2], .0001f)
        assertEquals(.5f, owner[2], .0001f)
    }

    @Test fun bonePerspectivePendingSurvivesLegacyReadCloneAndClear() {
        val bone = com.vibetoon.domain.project.BONE_ID_BASE
        val pad = com.vibetoon.domain.anim.PadDef
        val slot = pad.perspSlot(3)
        val old = pad.pendingId(bone, slot)
        val base = hashMapOf(old to com.vibetoon.domain.render.LayerTransform(dx = 0.25f))
        assertEquals(0.25f, pad.pending(base, bone)!![slot * 2], 0f)
        pad.storePending(base, bone, slot, 0.5f, 0f)
        assertFalse(old in base)
        assertEquals(1_900_000_003, base.keys.single())
        assertFalse(pad.isPendingId(2_050_000_000))
        assertFalse(com.vibetoon.domain.project.CelRender.isId(pad.BONE_START))
        val copy = com.vibetoon.domain.anim.LayerClone.pending(bone, bone + 1, base)
        assertEquals(0.5f, pad.pending(copy, bone + 1)!![slot * 2], 0f)
        pad.clearPending(base, bone)
        assertTrue(base.isEmpty())
    }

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
        val archive = com.vibetoon.domain.project.ProjectArchive
        val bytes = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(bytes).use { zip ->
            fun put(name: String, payload: ByteArray) {
                zip.putNextEntry(java.util.zip.ZipEntry(name))
                zip.write(payload)
                zip.closeEntry()
            }
            put("project.json", second.toByteArray())
            put("tsproj.json", archive.manifest(ProjectJson.VERSION, "P").toByteArray())
            for (file in archive.referencedFiles(decoded)) put(file, file.toByteArray())
        }
        val dir = java.nio.file.Files.createTempDirectory("cel-backup").toFile()
        try {
            archive.unzip(bytes.toByteArray().inputStream(), dir)
            val restored = archive.prepare(dir, "restored", 20L, emptyList())
            assertTrue(restored.missing.isEmpty())
            assertEquals(decoded.media.single().cells, restored.data.media.single().cells)
            assertEquals(common, restored.data.media.single().celLayers)
            for (file in archive.referencedFiles(decoded)) assertEquals(file, java.io.File(dir, file).readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun sharedRawIdsAbove126AreDropped() {
        val out = CelTrackStack.normalized(listOf(
            CelTrackLayer(126, "assets/s.png"),
            CelTrackLayer(127, "assets/t.png"),
            CelTrackLayer(300, "assets/u.png")
        ))
        assertEquals(listOf(126), out.map { it.id })
        assertEquals(254, out.single().asLayer().id)
    }

    @Test fun onionGateCancelInvalidatesTokens() {
        val gate = OnionTaskGate()
        val a = gate.next(); val b = gate.next()
        assertFalse(gate.isCurrent(a)); assertTrue(gate.isCurrent(b))
        gate.cancel()
        assertFalse(gate.isCurrent(b))
    }

    @Test fun onionGateTokensAreUniqueUnderConcurrency() {
        val gate = OnionTaskGate()
        val tokens = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
        val threads = (1..8).map { Thread { repeat(250) { tokens.add(gate.next()) } } }
        threads.forEach { it.start() }; threads.forEach { it.join() }
        assertEquals(2000, tokens.size)
    }

}
