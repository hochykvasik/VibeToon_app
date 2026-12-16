package com.vibetoon

import com.vibetoon.domain.anim.Animation
import com.vibetoon.domain.anim.CubicWarpGrid
import com.vibetoon.domain.anim.PadAxis
import com.vibetoon.domain.anim.PadDef
import com.vibetoon.domain.anim.PadPreset
import com.vibetoon.domain.anim.PadPresetCards
import com.vibetoon.domain.anim.PadStudio
import com.vibetoon.domain.anim.PadXf
import com.vibetoon.domain.anim.ParamPad
import com.vibetoon.domain.anim.ParamPadMath
import com.vibetoon.domain.anim.PerspectiveMath
import com.vibetoon.domain.anim.PhysGroup
import com.vibetoon.domain.anim.PhysIo
import com.vibetoon.domain.anim.PhysMath
import com.vibetoon.domain.anim.PhysOut
import com.vibetoon.domain.anim.WarpMath
import com.vibetoon.domain.project.MiniJson
import com.vibetoon.domain.project.ParamPadJson
import com.vibetoon.domain.render.GroupSceneInputs
import com.vibetoon.domain.render.LayerTransform
import com.vibetoon.domain.render.SceneHotPath
import com.vibetoon.domain.ui.LayerDeselect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 0.8.26 (Бета): группы в 2D-контроллере (Warp, Perspective, трансформация и сдвиг группы пишутся ADD KEY и
 * воспроизводятся при движении контроллера), окно «Физика» с явными вкладками «Вход» / «Выход» (как Live2D Physics
 * Settings), кнопка «Снять выделение» в панели слоёв и карточки окна «Новый контроллер».
 */
class Release0826Test {
    private fun file(path: String): File = File(path).takeIf { it.exists() } ?: File("../$path").takeIf { it.exists() } ?: File("app/$path")
    private val vm by lazy { file("src/main/java/com/vibetoon/ui/MainViewModel.kt").readText() }
    private val dialog by lazy { file("src/main/java/com/vibetoon/ui/PadPhysicsDialog.kt").readText() }
    private val overlay by lazy { file("src/main/java/com/vibetoon/ui/ParamPadOverlay.kt").readText() }
    private val shell by lazy { file("src/main/java/com/vibetoon/ui/shell/EditorShell.kt").readText() }

    private val G = 7          // группа «Волосы»
    private val EPS = 1e-5f

    /** Ползунок 0..1 с 2 делениями (узлы 0, 0.5, 1), точка в [u]. */
    private fun slider(u: Float) = ParamPad(1, "Волосы", emptyList(), PadAxis("X", 2, value = u), PadAxis("Y", 0, value = 0f))
    private fun at(p: ParamPad, u: Float) = p.copy(x = p.x.copy(value = u))

    /** Сценарий устройства: группа выделена, ADD KEY в 0 (вид «как сейчас»), Warp + Perspective группы в 1, ADD KEY. */
    private class World { val base = HashMap<Int, LayerTransform>(); var anim = Animation() }

    private fun twoKeys(w: World): ParamPad {
        val b0 = PadStudio.bake(slider(0f), null, emptyList(), w.base, w.anim, 0, false, extraBind = mapOf(G to true))!!
        assertEquals(listOf(G), b0.bound)
        assertEquals(listOf(G), b0.defKeyed)
        PadDef.storePending(w.base, G, PadDef.warpSlot(5), 0.2f, -0.1f)
        PadDef.storePending(w.base, G, PadDef.perspSlot(1), 0.05f, 0f)
        val pend = mapOf(G to PadDef.pending(w.base, G)!!)
        val b1 = PadStudio.bake(at(b0.pad, 1f), null, emptyList(), w.base, w.anim, 0, false, defPending = pend)!!
        assertEquals(listOf(G), b1.defCleared)
        w.anim = PadStudio.restore(b1, w.base, w.anim)
        return b1.pad
    }

    @Test fun groupAddKeyRecordsWarpAndPerspectiveAndReplays() {
        val w = World()
        val p = twoKeys(w)
        val t = p.target(G)!!
        assertEquals(2, t.defCount)
        assertEquals(0f, t.def(0)!![PadDef.warpSlot(5) * 2], EPS)                 // ключ «как было»
        assertEquals(0.2f, t.def(2)!![PadDef.warpSlot(5) * 2], EPS)               // ключ с Warp группы
        assertEquals(0.05f, t.def(2)!![PadDef.perspSlot(1) * 2], EPS)             // и с Perspective
        assertNull("правка ушла в ключ", PadDef.pending(w.base, G))
        // движение контроллера: середина - половина, края - ровно ключи (возврат к записанному)
        assertEquals(0.1f, PadDef.of(at(p, 0.5f), G, 0.5f, 0f)[PadDef.warpSlot(5) * 2], 1e-4f)
        assertEquals(-0.05f, PadDef.of(at(p, 0.5f), G, 0.5f, 0f)[PadDef.warpSlot(5) * 2 + 1], 1e-4f)
        assertEquals(0f, PadDef.of(p, G, 0f, 0f)[PadDef.warpSlot(5) * 2], EPS)
        assertEquals(0.2f, PadDef.of(p, G, 1f, 0f)[PadDef.warpSlot(5) * 2], EPS)
    }

    @Test fun overlayFeedsWarpAndPerspectiveOfGroupScene() {
        val w = World()
        val p = twoKeys(w)
        w.base[WarpMath.pointId(G, 5)] = LayerTransform(dx = 0.05f)            // форма привязки Warp группы
        val ov = PadDef.overlay(w.base, listOf(at(p, 0.5f)), listOf(G), 0f)
        assertEquals(0.15f, ov[WarpMath.pointId(G, 5)]!!.dx, 1e-4f)
        assertEquals(0.025f, ov[PerspectiveMath.pointId(G, 1)]!!.dx, 1e-4f)
        assertSame(w.base[42], ov[42])                                            // остальное - из той же таблицы
        assertEquals(0.15f, CubicWarpGrid.raw(G, CubicWarpGrid.DEFAULT, 0, ov, w.anim, false)[10], 1e-4f)
        val split = GroupSceneInputs.build(emptyMap(), setOf(G), setOf(G), 0, ov, w.anim, false)
        assertTrue(split.warps[G]!!.any { it != 0f })
        assertNotNull(split.perspectives[G])
        assertEquals(0.05f, w.base[WarpMath.pointId(G, 5)]!!.dx, EPS)            // base не меняется
    }

    @Test fun overlayKeepsSameBaseWithoutControllerDeformations() {
        val base = HashMap<Int, LayerTransform>().apply { put(WarpMath.pointId(G, 0), LayerTransform(dx = 0.1f)) }
        assertSame(base, PadDef.overlay(base, emptyList(), listOf(G), 0f))
        assertSame(base, PadDef.overlay(base, listOf(slider(0.5f)), listOf(G), 0f))
        assertSame(base, PadDef.overlay(base, listOf(slider(0.5f)), emptyList(), 0f))
    }

    @Test fun pendingWithPlaceHoldAndNoDoubleAdd() {
        val base = HashMap<Int, LayerTransform>()
        // контроллер открыт: видимое 0.3 = своё 0.1 + контроллер 0.05 + правка 0.15
        assertNull(PadDef.place(base, G, 3, 0.3f, 0f, 0.1f, 0f, 0.05f, 0f, hold = true))
        assertEquals(0.15f, base[PadDef.pendingId(G, 3)]!!.dx, EPS)
        // контроллер закрыт: своё смещение = видимое − добавка контроллера (без удвоения)
        assertEquals(0.25f, PadDef.place(base, G, 3, 0.3f, 0f, 0.1f, 0f, 0.05f, 0f, hold = false)!!.first, EPS)
        PadDef.clearPending(base, G)
        assertTrue(base.isEmpty())
    }

    @Test fun groupTransformAndMoveRecordedByAddKey() {
        val base = HashMap<Int, LayerTransform>()
        PadXf.store(base, G, LayerTransform(), LayerTransform(dx = 40f, rotation = 0.3f))
        val pend = mapOf(G to PadXf.pending(base, G)!!)
        val b = PadStudio.bake(slider(1f), null, emptyList(), base, Animation(), 0, false, xfPending = pend)!!
        assertEquals(listOf(G), b.xfKeyed)
        assertEquals(40f, b.pad.target(G)!!.xform(2)!![PadXf.DX], 1e-3f)
        PadStudio.restore(b, base, Animation())
        assertNull(PadXf.pending(base, G))
    }

    @Test fun selectedGroupWithoutDeformerGetsTransformRestKey() {
        val b = PadStudio.bake(slider(0f), null, emptyList(), HashMap(), Animation(), 0, false, extraBind = mapOf(G to false))!!
        assertEquals(listOf(G), b.bound)
        assertEquals(listOf(G), b.xfKeyed)
        assertTrue(b.pad.isKeyed(0))
        assertNull("без Warp/Perspective деформация не пишется", b.pad.target(G)!!.def(0))
    }

    @Test fun idRangesDoNotCollide() {
        for (layer in listOf(0, 1, 90_000, 950_000, 1_000_000)) for (s in 0 until PadDef.SLOTS) {
            val id = PadDef.pendingId(layer, s)
            assertTrue(PadDef.isPendingId(id)); assertEquals(layer, PadDef.layerOf(id))
            assertFalse(PadXf.isId(id)); assertFalse(SceneHotPath.isNodeId(id)); assertTrue(id < 1_400_000_000)
        }
        assertEquals(WarpMath.pointId(G, 15), PadDef.pointId(G, 15))
        assertEquals(PerspectiveMath.pointId(G, 3), PadDef.pointId(G, 19))
        assertEquals(40, PadDef.SIZE)
    }

    @Test fun tsprojRoundTripAndOldFiles() {
        val p = twoKeys(World())
        // как в файле: запись в текст и чтение
        @Suppress("UNCHECKED_CAST")
        val json = MiniJson.parse(MiniJson.stringify(ParamPadJson.toJson(listOf(p)), pretty = false)) as List<Map<String, Any?>>
        val back = ParamPadJson.fromJson(json).single()
        assertEquals(p, back)
        assertTrue(back.target(G)!!.def(2)!!.contentEquals(p.target(G)!!.def(2)!!))
        @Suppress("UNCHECKED_CAST")
        val t = (json[0]["t"] as List<Map<String, Any?>>).map { LinkedHashMap(it).also { m -> m.remove("df") } }
        val old = ParamPadJson.fromJson(listOf(LinkedHashMap(json[0]).also { it["t"] = t })).single()
        assertEquals(0, old.target(G)!!.defCount)
        // повреждённая длина пропускается
        val bad = (json[0]["t"] as List<Map<String, Any?>>).map { LinkedHashMap(it).also { m -> m["df"] = mapOf("0" to listOf(1.0, 2.0)) } }
        assertEquals(0, ParamPadJson.fromJson(listOf(LinkedHashMap(json[0]).also { it["t"] = bad })).single().target(G)!!.defCount)
    }

    @Test fun undoSeesDeformationChangesAndNodeEdits() {
        val p = twoKeys(World())
        assertNotEquals(p, p.withDef(G, 2, FloatArray(PadDef.SIZE)))             // replacePad -> запись Undo
        val un = p.withoutNode(2)
        assertNull(un.target(G)!!.def(2))
        assertEquals(1, un.target(G)!!.defCount)
        val rg = ParamPadMath.regrid(p, 4, 0)!!
        assertEquals(0.2f, rg.target(G)!!.def(4)!![PadDef.warpSlot(5) * 2], EPS)   // деформации переезжают с узлами
    }

    @Test fun physicsInputOutputTables() {
        val g = PhysGroup(1, "x-y physics", 10, outs = listOf(PhysOut(20, 0, 0)))
        val head = ParamPad(10, "XY", emptyList(), PadAxis("X", 2), PadAxis("Y", 2))
        val hair = ParamPad(20, "Hair", emptyList(), PadAxis("Sway", 2), PadAxis("Y", 0))
        val pads = listOf(head, hair)
        assertEquals(PhysIo.OK, PhysIo.issue(g, pads))
        val r = PhysIo.withIn(g, 1, 0.7f, true)
        assertEquals(-0.7f, r.inY, EPS); assertEquals(0.7f, PhysIo.inEffect(r, 1), EPS); assertTrue(PhysIo.inReflect(r, 1))
        assertEquals(g.inX, r.inX, EPS)
        assertEquals(PhysMath.MAX_IN, PhysIo.inEffect(PhysIo.withIn(g, 0, 9f, false), 0), EPS)
        assertEquals(2, PhysIo.inputAxes(head)); assertEquals(1, PhysIo.inputAxes(hair)); assertEquals(0, PhysIo.inputAxes(null))
        val o = PhysIo.withOut(PhysOut(20, 0, 0), 1.5f, true)
        assertEquals(-1.5f, o.scale, EPS); assertTrue(PhysIo.outReflect(o)); assertEquals(1.5f, PhysIo.outEffect(o), EPS)
        assertEquals(0, PhysIo.fixOut(PhysOut(20, 1, 0), pads).axis)                // у ползунка нет оси Y
        assertEquals(PhysIo.NO_OUTPUT, PhysIo.issue(g.copy(outs = emptyList()), pads))
        assertEquals(PhysIo.NO_INPUT, PhysIo.issue(g.copy(input = 99), pads))
        assertEquals(PhysIo.NO_EFFECT, PhysIo.issue(g.copy(inX = 0f, inY = 0f), pads))
        assertEquals(PhysIo.SAME_AXIS, PhysIo.issue(g.copy(outs = listOf(PhysOut(10, 0, 0))), pads))
        assertEquals(2, PhysIo.segNumber(PhysOut(20, 0, 0, seg = -1), 2))
    }

    @Test fun physicsDialogHasExplicitInputOutputTabs() {
        assertTrue(dialog.contains("PhysTab(L(\"Вход\")") && dialog.contains("PhysTab(L(\"Выход\")"))
        assertTrue(dialog.contains("\"Отражение\"") && dialog.contains("EffectRow("))
        assertTrue(dialog.contains("\"Маятник\""))
        assertTrue(dialog.contains("PhysIo.issue(g, pads)"))
        assertFalse("старые веса «Вес X/Y» заменены таблицей входа", dialog.contains("L(\"Вес X\")"))
        // живая проверка на мини-холсте и упрощённом таймлайне осталась
        assertTrue(dialog.contains("phys.tick(liveU, liveV, dt)") && dialog.contains("KeyStrip("))
    }

    @Test fun deselectButton() {
        assertFalse(LayerDeselect.show(false, 1)); assertTrue(LayerDeselect.show(false, 2))
        assertTrue(LayerDeselect.show(true, 1)); assertFalse(LayerDeselect.show(true, 0))
        assertTrue(shell.contains("vm.deselectLayers()") && shell.contains("\"Снять выделение (\${selection.size})\""))
        assertTrue(vm.contains("fun deselectLayers()"))
    }

    @Test fun newControllerDialogCards() {
        val grid = PadPresetCards.grid()
        assertEquals(3, grid.size); assertTrue(grid.all { it.size == 2 })
        assertEquals(PadPreset.values().toList(), grid.flatten())
        assertEquals(3 to 1, PadPresetCards.nodes(PadPreset.SLIDER_CENTER))
        assertEquals(1 to 0, PadPresetCards.start(PadPreset.SLIDER_CENTER))
        assertEquals(3 to 2, PadPresetCards.nodes(PadPreset.MOUTH))
        assertTrue(overlay.contains("PresetCard(pr, Modifier.weight(1f))"))
        val dlg = overlay.substring(overlay.indexOf("private fun PresetDialog("), overlay.indexOf("private fun PresetCard("))
        assertFalse("подпись под «Ползунок с центром» убрана", dlg.contains("Нейтраль в центре"))
    }

    @Test fun viewModelWiring() {
        assertTrue(vm.contains("k == LayerKind.LAYER || k == LayerKind.GROUP_OPEN || k == LayerKind.GROUP_CLOSED"))
        assertTrue(vm.contains("_frame.value, deformBase(), _animation.value, _fx.value, warpGridSizes)"))
        assertTrue(vm.contains("GroupSceneInputs.build(groupAnchorsExp, wl, pl, pf, defBaseExp, anim, true, warpSizesExp)"))
        assertTrue(vm.contains("defPending = dfp, extraBind = grp"))
        assertTrue(vm.contains("deformPlace(t, com.vibetoon.domain.anim.PadDef.warpSlot(k), ox0, oy0)"))
        assertTrue(vm.contains("deformPlace(t, com.vibetoon.domain.anim.PadDef.perspSlot(k), ox0, oy0)"))
        // прежние пины snapshot() не тронуты
        assertTrue(vm.contains("drafts = meshDrafts)") && vm.contains("pads = _pads.value, markers = _markers.value"))
    }

    @Test fun versionTranslationsAndDocs() {
        val g = file("build.gradle.kts").readText()
        val code = Regex("versionCode = (\\d+)").find(g)!!.groupValues[1].toInt()
        assertTrue(code >= 106)
        val table = file("src/main/java/com/vibetoon/ui/i18n/I18nTable.kt").readText()
        for (s in listOf("Маятник", "Отражение", "Warp/Perspective и трансформация", "Что раскачивает цепочку: контроллер и его оси")) assertTrue(s, table.contains("\"$s\""))
        for (lang in listOf("values-en", "values-zh-rCN", "values-ja")) {
            val x = file("src/main/res/$lang/strings.xml").readText()
            assertFalse(lang, x.contains(">Снять выделение ({})<"))
        }
        val base = file("src/main/res/values/strings.xml").readText()
        assertTrue(base.contains("Снять выделение ({})"))
        for (d in listOf("docs/CHANGELOG_RU.md", "docs/RELEASE_NOTES_RU.md", "docs/SPRINT_SETTINGS_RU.md", "docs/testing/TESTING_GUIDE_RU.md")) {
            assertTrue(d, file("../$d").readText().contains("0.8.26"))
        }
    }
}
