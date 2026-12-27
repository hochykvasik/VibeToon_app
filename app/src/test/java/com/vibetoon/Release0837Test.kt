package com.vibetoon

import com.vibetoon.domain.anim.AnimationTrack
import com.vibetoon.domain.anim.EffectTracks
import com.vibetoon.domain.anim.KeyFollow
import com.vibetoon.domain.anim.Keyframe
import com.vibetoon.domain.anim.MeshMath
import com.vibetoon.domain.anim.PadDef
import com.vibetoon.domain.anim.PadXf
import com.vibetoon.domain.anim.PuppetMath
import com.vibetoon.domain.anim.WarpMath
import com.vibetoon.domain.project.BONE_ID_BASE
import com.vibetoon.domain.project.LayerIdSpace
import com.vibetoon.domain.project.MEDIA_ID_BASE
import com.vibetoon.domain.project.MediaIdAllocator
import com.vibetoon.domain.project.ProjectIntegrity
import com.vibetoon.domain.project.PsdImportGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 0.8.37: изоляция PSD при повторном импорте (второй PSD в анимированном проекте не заменяет первый и не получает его
 * анимацию), владельцы id дорожек, проверка целостности проекта, протяжка без бюджета Play, ключи при растяжении группы.
 */
class Release0837Test {
    private fun src(path: String) = File("src/main/java/com/vibetoon/$path").readText()
    private val vm by lazy { src("ui/MainViewModel.kt") }
    private fun body(text: String, sig: String): String {
        val i = text.indexOf(sig)
        assertTrue("нет $sig", i >= 0)
        val e = text.indexOf("\n    }\n", i)
        return text.substring(i, if (e < 0) text.length else e)
    }
    private fun key(f: Int, dx: Float = 0f) = Keyframe(f, dx, 0f, 1f, 1f, 0f)

    // ---------------------------------------------------------------- 1. защита от замены PSD

    @Test fun replaceOnlyInEmptyProject() {
        assertEquals(PsdImportGuard.Action.REPLACE, PsdImportGuard.action(false, 0, 0, 0))
        assertEquals(PsdImportGuard.Action.INSERT, PsdImportGuard.action(true, 0, 0, 0))     // уже есть PSD
        assertEquals(PsdImportGuard.Action.INSERT, PsdImportGuard.action(false, 3, 0, 0))    // есть слои
        assertEquals(PsdImportGuard.Action.INSERT, PsdImportGuard.action(false, 0, 12, 0))   // есть ключи
        assertEquals(PsdImportGuard.Action.INSERT, PsdImportGuard.action(false, 0, 0, 1))    // есть 2D-контроллер
        assertTrue(PsdImportGuard.replaceAllowed(false, 0, 0, 0))
        assertFalse(PsdImportGuard.replaceAllowed(true, 51, 400, 1))   // сцена «супа супа кьют»
    }

    @Test fun psdFileButtonInsertsIntoNonEmptyProject() {
        val load = body(vm, "fun loadUserPsd(uri: Uri) {")
        assertTrue(load.contains("if (!psdReplaceAllowed())"))
        assertTrue(load.contains("insertPsdFromUri(uri)"))
        assertTrue(load.indexOf("insertPsdFromUri(uri)") < load.indexOf("loadPsd(keepState = false)"))
        assertTrue(body(vm, "fun parseTestPsd() {").contains("if (!psdReplaceAllowed())"))
        // вторая линия защиты: замена (перезапись source.psd, очистка истории) невозможна в непустом проекте
        val lp = body(vm, "private fun loadPsd(keepState: Boolean, source: suspend () -> Result<ParseSummary>) {")
        assertTrue(lp.contains("if (!keepState && !psdReplaceAllowed())"))
        assertTrue(lp.indexOf("psdReplaceAllowed") < lp.indexOf("source()").let { if (it < 0) lp.length else it })
        assertTrue(body(vm, "private fun psdReplaceAllowed(): Boolean").contains("PsdImportGuard.replaceAllowed("))
    }

    @Test fun isolatedInsertKeepsFreshIdsAndOneUndo() {
        val ins = body(vm, "private fun insertPsdFile(pid: String, rel: String, title: String, deleteOnFail: Boolean) {")
        assertTrue(ins.contains("val rootId = nextMediaId()"))
        assertTrue(ins.contains("nodes.associate { it.psdId to nextMediaId() }"))
        assertTrue(ins.contains("checkpoint(\"add\", force = true)"))
        assertFalse(ins.contains("clearHistory()"))
        assertFalse(body(vm, "fun insertPsdFromUri(uri: Uri) {").contains("clearHistory()"))
        assertFalse(body(vm, "fun loadUserPsd(uri: Uri) {").contains("clearHistory()"))
    }

    // ---------------------------------------------------------------- владельцы id

    @Test fun ownerAcrossAllRanges() {
        assertEquals(7, LayerIdSpace.owner(7))
        assertEquals(MEDIA_ID_BASE + 5, LayerIdSpace.owner(MEDIA_ID_BASE + 5))
        assertEquals(12, LayerIdSpace.owner(WarpMath.pointId(12, 3)))
        assertEquals(12, LayerIdSpace.owner(MeshMath.vertexId(12, 700)))
        assertEquals(MEDIA_ID_BASE + 9, LayerIdSpace.owner(MeshMath.vertexId(MEDIA_ID_BASE + 9, 0)))
        assertEquals(4, LayerIdSpace.owner(PuppetMath.pinId(4, 1)))
        assertEquals(33, LayerIdSpace.owner(EffectTracks.id(33, 2, 5)))   // отрицательные id эффектов
        assertEquals(21, LayerIdSpace.owner(PadXf.id(21)))
        assertEquals(17, LayerIdSpace.owner(PadDef.pendingId(17, 3)))
        assertEquals(setOf(12, 4), LayerIdSpace.owners(listOf(WarpMath.pointId(12, 0), MeshMath.vertexId(12, 1), PuppetMath.pinId(4, 0))))
    }

    @Test fun allocatorSkipsIdsOfOrphanData() {
        // данные удалённого слоя 100_003 (вершины сетки) ещё в проекте - новый слой не получает его id
        val occupied = listOf(MEDIA_ID_BASE, MEDIA_ID_BASE + 1) + LayerIdSpace.owners(listOf(MeshMath.vertexId(MEDIA_ID_BASE + 3, 0)))
        val a = MediaIdAllocator()
        val id = a.next(occupied)
        assertEquals(MEDIA_ID_BASE + 4, id)
        assertTrue(id < BONE_ID_BASE)
    }

    // ---------------------------------------------------------------- два PSD подряд (доменный сценарий)

    @Test fun secondPsdNeverTouchesFirstPsdData() {
        // первый PSD (кот): слои 1..10, ключи трансформаций, вершины сеток и пины
        val first = (1..10).toList()
        val tracks = HashMap<Int, AnimationTrack>()
        for (l in first) {
            tracks[l] = AnimationTrack(l, listOf(key(0), key(24, 5f)))
            tracks[MeshMath.vertexId(l, 0)] = AnimationTrack(MeshMath.vertexId(l, 0), listOf(key(12, 1f)))
            tracks[PuppetMath.pinId(l, 0)] = AnimationTrack(PuppetMath.pinId(l, 0), listOf(key(6, 2f)))
        }
        val before = tracks.mapValues { it.value.keys.toList() }
        // второй PSD (девочка, 51 слой, номера записей файла снова 1, 2, 3...): изолированная вставка выдаёт новые id
        val alloc = MediaIdAllocator()
        val occupied = HashSet<Int>(first).apply { addAll(LayerIdSpace.owners(tracks.keys)) }
        val second = (1..51).associateWith { alloc.next(occupied).also { occupied += it } }
        assertEquals(51, second.values.toSet().size)
        for (id in second.values) {
            assertTrue(id in MEDIA_ID_BASE until BONE_ID_BASE)
            assertFalse(id in first)
            // ни одна дорожка первого PSD не принадлежит новому слою
            assertTrue(tracks.keys.none { LayerIdSpace.owner(it) == id })
        }
        assertEquals(before, tracks.mapValues { it.value.keys.toList() })
        // проверка целостности: оба PSD на месте - записей без слоя нет
        val existing = first.toSet() + second.values
        val ok = ProjectIntegrity.check(existing, tracks.keys, mapOf("meshes" to first))
        assertTrue(ok.isEmpty)
        // «Undo» вставки: слои второго PSD убраны - записи первого всё так же целы
        assertTrue(ProjectIntegrity.check(first.toSet(), tracks.keys, mapOf("meshes" to first)).isEmpty)
    }

    // ---------------------------------------------------------------- проверка целостности

    @Test fun integrityFindsDanglingRecordsWithoutDeleting() {
        val tracks = listOf(3, MeshMath.vertexId(8, 0), EffectTracks.id(9, 0, 0), BONE_ID_BASE + 2)
        val r = ProjectIntegrity.check(setOf(3), tracks, mapOf("pins" to listOf(3, 8), "pads" to listOf(11, BONE_ID_BASE + 1)))
        assertEquals(listOf(MeshMath.vertexId(8, 0), EffectTracks.id(9, 0, 0)), r.byKind["tracks"])
        assertEquals(listOf(8), r.byKind["pins"])
        assertEquals(listOf(11), r.byKind["pads"])   // кости не считаются слоями
        assertEquals(4, r.total)
        assertEquals(listOf(8, 9, 11), r.missingLayers)   // слои дорожек, а не id дорожек
        assertTrue(r.summary().contains("tracks: 2"))
        val chk = body(vm, "private fun checkProjectIntegrity(reason: String) {")
        assertTrue(chk.contains("ProjectIntegrity.check("))
        assertTrue(chk.contains("VT/Integrity"))
        assertFalse(chk.contains(" -= "))
        assertFalse(chk.contains(".remove("))
        assertTrue(vm.contains("checkProjectIntegrity(\"backup\")"))
        // 4dad659: проверка на открытии - только если холст не сменился во время открытия (иначе данные чужие)
        assertTrue(vm.contains("} else if (RenderHost.view === view) checkProjectIntegrity(\"open\")"))
    }

    @Test fun nextMediaIdSeesLayerOwnedData() {
        val n = body(vm, "private fun nextMediaId(): Int = mediaIds.next(buildList {")
        assertTrue(n.contains("addAll(layerOwnedIds())"))
        val o = body(vm, "private fun layerOwnedIds(): Set<Int> {")
        assertTrue(o.contains("LayerIdSpace.owners(_animation.value.tracks.keys)"))
        assertTrue(o.contains("meshLayers.keys") && o.contains("pinLayers.keys") && o.contains("p.layers"))
    }

    // ---------------------------------------------------------------- 2. протяжка без бюджета Play

    @Test fun scrubUsesOwnFlagNotPlayback() {
        val on = vm.indexOf("RenderHost.view?.setScrubPreview(true)")
        assertTrue(on > 0)
        val near = vm.substring(on - 300, on + 200)
        assertFalse(near.contains("setPlayback(true)"))
        assertTrue(src("render/VtGLSurfaceView.kt").contains("RenderNative.setScrubPreview(handle, p.scrubPreview)"))
        val cpp = File("src/main/cpp/render/Renderer.cpp").readText()
        assertTrue(cpp.contains("|| playscale::active(scrub_, playScale_, exportMode_, screenFbo_, paintActive_);"))
        assertTrue(cpp.contains("uploadbudget::mayTakeMore(uploaded, playback_)"))   // бюджет загрузки - только Play
        assertTrue(File("src/main/cpp/jni/RenderBridge.cpp").readText().contains("RenderNative_setScrubPreview"))
    }

    @Test fun slowFramesWithoutBlurredWindowKeepGlass() {
        val a = com.vibetoon.domain.ui.GlassSurfacePolicy.Auto(com.vibetoon.domain.perf.DeviceTier.Tier.HIGH)
        var t = 0L
        // тяжёлый холст (Play, 40 мс), окна с размытием нет - стекло не выключается
        repeat(400) { a.onFrame(40f, t, false); t += 40 }
        assertFalse(a.degraded)
        // то же при открытом окне с размытием - выключается (порог 28 мс, 3 с)
        repeat(200) { a.onFrame(40f, t, true); t += 40 }
        assertTrue(a.degraded)
        assertEquals(com.vibetoon.domain.ui.GlassSurfacePolicy.Reason.SLOW_FRAMES, a.reason)
        // окно закрыто: медленные кадры уже не о стекле - возвращается после удержания 15 с
        repeat(500) { a.onFrame(40f, t, false); t += 40 }
        assertFalse(a.degraded)
        val rt = src("ui/shell/GlassRuntime.kt")
        assertTrue(rt.contains("GlassRuntime.blurredWindows.get() > 0"))
        assertTrue(src("ui/shell/AdaptiveDialog.kt").contains("GlassRuntime.blurredWindows.incrementAndGet()"))
    }

    @Test fun coachPortraitDirectionsInStepText() {
        val cp = com.vibetoon.domain.tutorial.CoachPortrait
        assertEquals(listOf(cp.LEFT), cp.directions("Кисть - на левой панели", true))
        assertEquals(listOf(cp.RIGHT), cp.directions("вкладка «Свойства» на правой панели", true))
        assertEquals(listOf(cp.LEFT, cp.RIGHT), cp.directions("Инструменты слева, свойства справа", true))
        assertTrue(cp.directions("Кисть - на левой панели", false).isEmpty())   // планшет и альбом - как было
        assertTrue(cp.directions("Таймлайн внизу", true).isEmpty())
        assertTrue(cp.LEFT.startsWith("↓") && cp.RIGHT.contains("↑"))
        val coach = src("ui/shell/Coach.kt")
        assertTrue(coach.contains("CoachPortrait.directions(stepAll, bottomBar)"))
        val res = File("src/main/res/values/strings.xml").readText()
        assertTrue(res.contains(cp.LEFT) && res.contains(cp.RIGHT))
    }

    @Test fun frameLruSurvivesLongJumpsAndMeshRecreation() {
        val lru = com.vibetoon.domain.perf.FrameLru<String>(256)
        for (f in 0 until 256) lru.put(3, f, "a$f")
        // резкий скачок плейхеда на 300+ кадров: новые записи вытесняют самые старые, размер не растёт
        for (f in 600 until 900) lru.put(3, f, "b$f")
        assertEquals(256, lru.size)
        assertNull(lru.get(3, 0))
        assertEquals("b899", lru.get(3, 899))
        // пересоздание сетки: записи слоя снимаются; решение к тому же проверяется по идентичности сетки (fits)
        lru.dropLayer(3)
        assertEquals(0, lru.size)
        assertTrue(vm.contains("mesh === m && (pins === p || pins == p)"))
        assertTrue(vm.contains("arapMemo.remove(id); echoArap.dropLayer(id)"))
    }

    // ---------------------------------------------------------------- 3. ключи при растяжении группы

    @Test fun groupStretchRetimesKeys() {
        val t = mapOf(5 to AnimationTrack(5, listOf(key(0), key(10, 1f), key(20, 2f))),
            MeshMath.vertexId(5, 0) to AnimationTrack(MeshMath.vertexId(5, 0), listOf(key(10, 3f))),
            6 to AnimationTrack(6, listOf(key(4))))
        val wide = KeyFollow.rescaleLayers(t, listOf(5), 0, 20, 0, 40)
        assertEquals(listOf(0, 20, 40), wide.getValue(5).keys.map { it.frame })
        assertEquals(listOf(20), wide.getValue(MeshMath.vertexId(5, 0)).keys.map { it.frame })
        assertEquals(listOf(4), wide.getValue(6).keys.map { it.frame })   // слой вне группы не трогается
        // сжатие: совпавшие кадры - остаётся последний ключ
        val narrow = KeyFollow.rescaleLayers(t, listOf(5), 0, 20, 0, 1)
        assertEquals(listOf(0, 1), narrow.getValue(5).keys.map { it.frame })
        assertEquals(2f, narrow.getValue(5).keys.last().dx, 0f)
        // без изменения - та же карта
        assertTrue(KeyFollow.rescaleLayers(t, listOf(5), 0, 20, 0, 20) === t)
        val drag = body(vm, "private fun dragGroupEdge(id: Int, start: Int, end: Int) {")
        assertTrue(drag.contains("KeyFollow.rescaleLayers(snap, keyLayers, origin.start, origin.end, t[0], t[1])"))
        assertTrue(drag.contains("cells.isNullOrEmpty()"))
    }

    @Test fun groupStretchBackRestoresKeysExactly() {
        val t = mapOf(5 to AnimationTrack(5, listOf(key(3), key(7, 1f), key(19, 2f))))
        val mid = KeyFollow.rescaleLayers(t, listOf(5), 0, 20, 0, 33)
        assertFalse(mid === t)
        // следующий шаг протяжки считается от снимка начала, а не от mid
        assertEquals(t.getValue(5).keys, KeyFollow.rescaleLayers(t, listOf(5), 0, 20, 0, 20).getValue(5).keys)
    }

    // ---------------------------------------------------------------- переводы и документы

    @Test fun newStringsTranslated() {
        val res = File("src/main/res")
        val ru = File(res, "values/strings.xml").readText()
        for (l in listOf("values-en", "values-zh-rCN", "values-ja")) assertTrue(l, File(res, "$l/strings.xml").readText().contains("PSD"))
        for (t in NEW_RU) assertTrue(t, ru.contains(t))
        for (l in listOf("values-en", "values-zh-rCN", "values-ja")) {
            val x = File(res, "$l/strings.xml").readText()
            for (t in NEW_RU) assertFalse("$l: $t", x.contains(t))
        }
        assertFalse(File(res, "values-en/strings.xml").readText().lowercase().contains("eyedropper"))
    }

    private companion object {
        val NEW_RU = listOf(
            "Тестовый PSD открывается только в пустом проекте. В этот проект PSD вставляется через «PSD в текущий проект»",
            "Проверка проекта: записей без слоя - {} (ключи, сетки, привязки). Данные не удалены и не изменены")
    }
}
