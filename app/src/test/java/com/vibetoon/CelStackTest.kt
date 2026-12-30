package com.vibetoon

import com.vibetoon.domain.project.BlendMode
import com.vibetoon.domain.project.CelLayer
import com.vibetoon.domain.project.CelStack
import com.vibetoon.domain.project.FrameCell
import com.vibetoon.domain.project.MediaItem
import com.vibetoon.domain.project.MediaKind
import com.vibetoon.domain.project.ProjectData
import com.vibetoon.domain.project.ProjectJson
import com.vibetoon.domain.project.ProjectMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.9.0 (Блок 2): стек слоёв кадра. Миграция однослойных кадров без изменения файлов и тайминга, инварианты слоя 0,
 * режимы смешивания по W3C, обтравка, хэш композита и сохранение в .tsproj (старый формат читается без изменений).
 */
class CelStackTest {
    private fun argb(a: Int, r: Int, g: Int, b: Int): Int = (a shl 24) or (r shl 16) or (g shl 8) or b
    private val white = argb(255, 255, 255, 255)
    private val black = argb(255, 0, 0, 0)

    private val legacy = FrameCell(start = 4, file = "assets/a.png", hold = 3)

    // ---- миграция и инварианты ----

    @Test fun legacyCellIsOneBaseLayerWithItsOwnFile() {
        assertTrue(CelStack.isLegacy(legacy))
        assertEquals(listOf(CelLayer(CelStack.BASE_ID, "assets/a.png")), CelStack.effective(legacy))
        assertEquals(1, CelStack.count(legacy))
    }

    @Test fun firstAddKeepsBasePixelsStartAndHold() {
        val c = CelStack.added(legacy, "assets/b.png")
        assertEquals("assets/a.png", c.file)           // рисунок кадра не подменён
        assertEquals(4, c.start)
        assertEquals(3, c.hold)                         // экспозиция сохранена
        val eff = CelStack.effective(c)
        assertEquals(2, eff.size)
        assertEquals(CelStack.BASE_ID, eff[0].id)
        assertEquals("assets/a.png", eff[0].file)      // слой 0 берёт файл кадра
        assertEquals("assets/b.png", eff[1].file)
        assertEquals(1, eff[1].id)
    }

    @Test fun baseLayerCannotBeRemovedOrMovedDown() {
        val c = CelStack.added(legacy, "assets/b.png")
        assertEquals(c, CelStack.removed(c, CelStack.BASE_ID))
        val one = CelStack.added(c, "assets/c.png")     // ids 0,1,2
        assertEquals(one, CelStack.moved(one, 1, up = false))   // уже над основой - ниже нельзя
        assertEquals(one, CelStack.moved(one, CelStack.BASE_ID, up = true))
    }

    @Test fun removingLastExtraReturnsToLegacyShape() {
        val c = CelStack.removed(CelStack.added(legacy, "assets/b.png"), 1)
        assertEquals(legacy, c)                         // байт-в-байт тот же кадр, без пустого стека
        assertTrue(CelStack.isLegacy(c))
    }

    @Test fun reorderSwapsOnlyExtraLayers() {
        val c = CelStack.added(CelStack.added(CelStack.added(legacy, "assets/b.png"), "assets/c.png"), "assets/d.png") // 0,1,2,3
        val up = CelStack.moved(c, 1, up = true)
        assertEquals(listOf(0, 2, 1, 3), CelStack.effective(up).map { it.id })
        val back = CelStack.moved(up, 1, up = false)
        assertEquals(listOf(0, 1, 2, 3), CelStack.effective(back).map { it.id })
    }

    @Test fun replacingTheFrameDrawingDoesNotBreakTheStack() {
        val c = CelStack.added(legacy, "assets/b.png")
        val replaced = c.copy(file = "assets/new.png")      // FrameMath.replaceActive меняет только файл кадра
        assertEquals("assets/new.png", CelStack.effective(replaced)[0].file)
        assertEquals("assets/b.png", CelStack.effective(replaced)[1].file)
    }

    @Test fun valuesAreClampedAndBadBlendIsSafe() {
        val c = CelStack.added(legacy, "assets/b.png")
        val o = CelStack.updated(c, 1) { it.copy(opacity = 3f, blend = 99) }
        assertEquals(1f, CelStack.effective(o)[1].opacity, 0f)
        assertEquals(BlendMode.LIGHTEN, CelStack.effective(o)[1].blend)
        val nan = CelStack.updated(c, 1) { it.copy(opacity = Float.NaN) }
        assertEquals(1f, CelStack.effective(nan)[1].opacity, 0f)
    }

    @Test fun updatingBaseToDefaultsGoesBackToLegacy() {
        // стек только из основы (скрытой), затем основа снова видима и с настройками по умолчанию - кадр однослойный
        val hidden = CelStack.updated(legacy, CelStack.BASE_ID) { it.copy(visible = false) }
        assertFalse(CelStack.effective(hidden)[0].visible)
        assertNotEquals(legacy, hidden)
        val back = CelStack.updated(hidden, CelStack.BASE_ID) { it.copy(visible = true) }
        assertTrue(CelStack.isLegacy(back))
        assertEquals(legacy, back)
    }

    @Test fun remapFilesTouchesOnlyExtraLayers() {
        val layers = listOf(CelLayer(0, ""), CelLayer(1, "assets/x.png"), CelLayer(2, "assets/y.png"))
        val mapped = CelStack.remapped(layers) { it.replace("assets/", "assets/copy_") }
        assertEquals(listOf("", "assets/copy_x.png", "assets/copy_y.png"), mapped.map { it.file })
    }

    @Test fun limitIsTechnicalAndNoopAboveIt() {
        var c = legacy
        repeat(CelStack.MAX_LAYERS) { c = CelStack.added(c, "assets/l$it.png") }
        assertEquals(CelStack.MAX_LAYERS, CelStack.count(c))
        assertEquals(c, CelStack.added(c, "assets/over.png"))
    }

    // ---- хэш композита ----

    @Test fun hashIsStableForSameStackAndChangesWithEdits() {
        val a = CelStack.added(legacy, "assets/b.png")
        assertEquals(CelStack.hash(a), CelStack.hash(CelStack.added(legacy, "assets/b.png")))
        val faded = CelStack.updated(a, 1) { it.copy(opacity = 0.5f) }
        assertNotEquals(CelStack.hash(a), CelStack.hash(faded))
        assertNotEquals(CelStack.hash(legacy), CelStack.hash(a))
    }

    // ---- режимы смешивания (W3C) ----

    @Test fun blendFormulasMatchSpec() {
        assertEquals(0.3f, BlendMode.channel(BlendMode.MULTIPLY, 1f, 0.3f), 1e-6f)
        assertEquals(0.3f, BlendMode.channel(BlendMode.SCREEN, 0f, 0.3f), 1e-6f)
        assertEquals(0f, BlendMode.channel(BlendMode.COLOR_BURN, 0.5f, 0f), 1e-6f)
        assertEquals(0.25f, BlendMode.channel(BlendMode.OVERLAY, 0.25f, 0.5f), 1e-6f)
        assertEquals(0.2f, BlendMode.channel(BlendMode.DARKEN, 0.2f, 0.7f), 1e-6f)
        assertEquals(0.7f, BlendMode.channel(BlendMode.LIGHTEN, 0.2f, 0.7f), 1e-6f)
    }

    @Test fun normalOpaqueSourceReplacesDestination() {
        assertEquals(argb(255, 68, 85, 102), CelStack.blendPixel(argb(255, 17, 34, 51), argb(255, 68, 85, 102), BlendMode.NORMAL, 1f))
    }

    @Test fun zeroOpacityOrTransparentSourceKeepsDestination() {
        val d = argb(255, 10, 20, 30)
        assertEquals(d, CelStack.blendPixel(d, black, BlendMode.NORMAL, 0f))
        assertEquals(d, CelStack.blendPixel(d, argb(0, 255, 0, 0), BlendMode.MULTIPLY, 1f))
    }

    @Test fun halfOpacityBlackOverWhiteIsMidGrey() {
        val g = (CelStack.blendPixel(white, black, BlendMode.NORMAL, 0.5f) ushr 8) and 0xFF
        assertTrue("green=$g", g in 127..128)
    }

    @Test fun multiplyWhiteKeepsColourAndScreenBlackKeepsIt() {
        val grey = argb(255, 128, 128, 128)
        assertEquals(grey, CelStack.blendPixel(white, grey, BlendMode.MULTIPLY, 1f))
        assertEquals(grey, CelStack.blendPixel(grey, black, BlendMode.SCREEN, 1f))
    }

    // ---- композит и обтравка ----

    @Test fun composeSkipsHiddenAndZeroOpacityLayers() {
        val base = intArrayOf(argb(255, 255, 0, 0), argb(255, 255, 0, 0))
        val over = intArrayOf(argb(255, 0, 0, 255), argb(255, 0, 0, 255))
        val hidden = CelLayer(1, "h", visible = false)
        val out = CelStack.compose(2, 1, listOf(CelLayer(0) to base, hidden to over))
        assertEquals(base.toList(), out.toList())
        val zero = CelLayer(1, "z", opacity = 0f)
        assertEquals(base.toList(), CelStack.compose(2, 1, listOf(CelLayer(0) to base, zero to over)).toList())
    }

    @Test fun clipLayerShowsOnlyWhereLayerBelowIsOpaque() {
        val base = intArrayOf(argb(255, 255, 0, 0), argb(0, 0, 0, 0))
        val over = intArrayOf(argb(255, 0, 0, 255), argb(255, 0, 0, 255))
        val out = CelStack.compose(2, 1, listOf(CelLayer(0) to base, CelLayer(1, "c", clip = true) to over))
        assertEquals(argb(255, 0, 0, 255), out[0])     // под слоем непрозрачно - виден
        assertEquals(0, out[1])                         // под слоем прозрачно - обрезан
    }

    @Test fun clipWithoutLayerBelowIsInvisible() {
        val over = intArrayOf(argb(255, 0, 0, 255))
        val out = CelStack.compose(1, 1, listOf(CelLayer(1, "c", clip = true) to over))
        assertEquals(0, out[0])
    }

    // ---- сохранение в .tsproj ----

    private fun project(cells: List<FrameCell>) = ProjectData(
        meta = ProjectMeta("p1", "test", 100, 100),
        media = listOf(MediaItem(id = 7, kind = MediaKind.IMAGE, name = "Drawing", file = "assets/a.png", cells = cells))
    )

    @Test fun namedFoldersAndEffectScopeSurviveProjectReload() {
        val frame = CelStack.added(legacy, "assets/b.png").let { c ->
            c.copy(layers = c.layers.map { it.copy(group = 1, groupName = "Ink") })
        }
        val other = FrameCell(9, "assets/c.png")
        val doc = project(listOf(frame, other))
        val shared = com.vibetoon.domain.project.CelTrackLayer(0, "assets/d.png", group = 1, groupName = "Sky")
        val fx = com.vibetoon.domain.anim.EffectMath.create(1)!!.copy(frameGroup = "Dream", cells = setOf(frame.file))
        val data = doc.copy(media = listOf(doc.media.single().copy(celLayers = listOf(shared))), fx = mapOf(7 to listOf(fx)))
        val saved = ProjectJson.decode(ProjectJson.encode(data)).getOrThrow()
        val track = saved.media.single()
        assertEquals("Sky", track.celLayers.single().asLayer().groupName)
        assertEquals(listOf("Ink", "Ink"), track.cells.first().layers.map { it.groupName })
        val chain = saved.fx.getValue(7)
        assertEquals("Dream", com.vibetoon.domain.project.EffectScope.at(chain, track.cells, 5).single().frameGroup)
        assertTrue(com.vibetoon.domain.project.EffectScope.at(chain, track.cells, 9).isEmpty())
    }

    @Test fun legacyProjectWritesNoStackKeyAndReadsBack() {
        val text = ProjectJson.encode(project(listOf(legacy)))
        assertFalse(text.contains("\"${CelStack.JSON_KEY}\""))
        assertEquals(listOf(legacy), ProjectJson.decode(text).getOrThrow().media.single().cells)
    }

    @Test fun reorderedBaseRetainsIdAndFileOnReload() {
        val stack = CelStack.added(legacy, "assets/b.png")
        val moved = stack.copy(layers = CelStack.normalized(stack.layers.reversed()))
        val text = ProjectJson.encode(project(listOf(moved)))
        val back = ProjectJson.decode(text).getOrThrow().media.single().cells.single()
        assertEquals(listOf(1, 0), CelStack.effective(back).map { it.id })
        assertEquals(legacy.file, CelStack.effective(back).last().file)
        assertTrue(CelStack.belowBase(back, 1))
    }

    @Test fun stackedCellRoundTripsWithAllFields() {
        val stacked = CelStack.updated(CelStack.added(legacy, "assets/b.png", name = "Line"), 1) {
            it.copy(blend = BlendMode.MULTIPLY, opacity = 0.4f, visible = false, clip = true)
        }
        val text = ProjectJson.encode(project(listOf(stacked)))
        assertTrue(text.contains("\"${CelStack.JSON_KEY}\""))
        val back = ProjectJson.decode(text).getOrThrow().media.single().cells.single()
        assertEquals(stacked, back)
        assertEquals(CelStack.hash(stacked), CelStack.hash(back))
    }

    @Test fun brokenStackEntriesAreSkippedAndFramesStillOpen() {
        val raw = "{\"format\":2,\"version\":8,\"id\":\"p\",\"media\":[{\"id\":7,\"kind\":\"IMAGE\",\"name\":\"D\",\"file\":\"assets/a.png\"," +
            "\"cells\":[{\"s\":2,\"f\":\"assets/a.png\",\"ls\":[{\"id\":0},\"junk\",{\"id\":3},{\"id\":1,\"f\":\"\"},{\"id\":2,\"f\":\"assets/ok.png\",\"o\":0.5}]}]}]}"
        val cell = ProjectJson.decode(raw).getOrThrow().media.single().cells.single()
        assertEquals(2, cell.start)
        assertEquals("assets/a.png", cell.file)
        // битые записи (не объект, без id, слой без файла) отброшены; остались слой 0 и ok.png
        assertEquals(listOf(0, 2), CelStack.effective(cell).map { it.id })
        assertEquals(0.5f, CelStack.effective(cell)[1].opacity, 1e-6f)
    }

    @Test fun localIdsAtOrAboveSharedRangeAreDroppedOnNormalize() {
        val out = CelStack.normalized(listOf(
            CelLayer(0),
            CelLayer(127, "assets/top.png"),
            CelLayer(128, "assets/shared-looking.png"),
            CelLayer(255, "assets/max.png"),
            CelLayer(256, "assets/overflow.png")
        ))
        assertEquals(listOf(0, 127), out.map { it.id })
    }

    @Test fun nextIdStaysInsideLocalRange() {
        val layers = (0..5).map { CelLayer(it, if (it == 0) "" else "assets/$it.png") }
        assertEquals(6, CelStack.nextId(layers))
        assertTrue(CelStack.nextId(layers) <= CelStack.MAX_LOCAL_ID)
    }

}
