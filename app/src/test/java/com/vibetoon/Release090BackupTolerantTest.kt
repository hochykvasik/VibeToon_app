package com.vibetoon

import com.vibetoon.domain.project.GroupDeformationAnchor
import com.vibetoon.domain.project.ProjectJson
import org.junit.Assert.*
import org.junit.Test

/**
 * 0.9.0: обратная совместимость .tsproj. Необязательные расширения (области групп, размеры и плотные сетки Warp)
 * не отменяют импорт проекта целиком: повреждённая запись пропускается, валидные читаются как раньше.
 */
class Release090BackupTolerantTest {
    private fun json(extra: String, version: Int = 8) =
        "{\"version\":$version,\"id\":\"p1\",\"name\":\"Тест\",\"width\":100,\"height\":100,\"fps\":24" + (if (extra.isEmpty()) "" else ",$extra") + "}"

    @Test fun validAnchorIsReadAndBrokenEntriesAreSkipped() {
        val notes = ArrayList<String>()
        val r = ProjectJson.decode(json("\"groupDeformationAnchors\":{\"1\":[0,0,10,10],\"2\":[1,2],\"3\":[0,0,-1,5],\"4\":\"x\",\"y\":[0,0,1,1]}"), notes)
        assertTrue("проект с битыми областями должен открываться", r.isSuccess)
        assertEquals(mapOf(1 to GroupDeformationAnchor(0f, 0f, 10f, 10f)), r.getOrThrow().groupDeformationAnchors)
        assertEquals(listOf(ProjectJson.NOTE_ANCHORS), notes)
    }

    @Test fun brokenWarpSizeAndDenseGridDoNotFailImport() {
        val r = ProjectJson.decode(json(
            "\"warps\":[5,6],\"warpGridSizes\":{\"5\":[0,0],\"6\":[3.5,2]}," +
            "\"denseWarps\":{\"5\":{\"w\":2,\"h\":2,\"p\":[1,2]},\"6\":{\"w\":2.5,\"h\":2,\"p\":[]}}"))
        assertTrue(r.isSuccess)
        val d = r.getOrThrow()
        assertFalse(d.warpGridSizes.containsKey(5))
        assertFalse(d.warpGridSizes.containsKey(6))
        assertTrue(d.denseWarps.isEmpty())
        assertEquals(setOf(5, 6), d.warps)   // сами слои Warp не теряются
    }

    @Test fun oldVersionIgnoresExtensionSections() {
        // версия 1 с полем групп - такого файла приложение не пишет: секция не читается, проект открывается
        val notes = ArrayList<String>()
        val r = ProjectJson.decode(json("\"groupDeformationAnchors\":{\"1\":[0,0,10,10]}", version = 1), notes)
        assertTrue(r.isSuccess)
        assertTrue(r.getOrThrow().groupDeformationAnchors.isEmpty())
        assertEquals(listOf(ProjectJson.NOTE_ANCHORS), notes)
    }

    @Test fun newerSchemaIsStillRejectedAndGarbageStillDamaged() {
        assertTrue(ProjectJson.decode(json("", version = ProjectJson.VERSION + 1)).isFailure)
        assertTrue(ProjectJson.decode("не json").isFailure)
    }
}
