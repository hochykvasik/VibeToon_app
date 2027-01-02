package com.vibetoon

import com.vibetoon.domain.input.PenSmoother
import com.vibetoon.domain.paint.BrushMath
import com.vibetoon.domain.project.FrameCell
import com.vibetoon.domain.project.FrameMath
import com.vibetoon.domain.project.FrameRipple
import com.vibetoon.domain.raster.RasterMath
import com.vibetoon.domain.render.PlaySceneCache
import com.vibetoon.domain.render.SceneBuilder
import com.vibetoon.nativebridge.LayerInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Спринт по жалобам автора/пользователей (регрессии после 0.8.40):
 * 1.1 фантом после Undo ключей (кэш сцен скрабба), 1.2 пропадание покрас (drop текстур под живой сценой),
 * 1.3 отставание пера, 1.4 хват таймлайна на колонке, 2.1 «надкусы» больших кистей, 2.2 живой показ
 * смазки/деформации, 3.1 лесенка кадров, 3.2 ручка удлинения, 4.1 группа (opacity/blend), 4.2 заливка-ластик.
 */
class SprintFixesTest {

    // ---------- 3.1: перенос рисунка на занятый кадр - обмен целиком, без перекрытий ----------

    @Test fun moveOntoOccupiedSwapsStartAndHold() {
        val cells = listOf(FrameCell(5, "a", 3), FrameCell(9, "b", 1), FrameCell(12, "c", 2))
        val e = FrameRipple.move(cells, 5, 9, 14, 10_000)!!
        val byFile = e.cells.associateBy { it.file }
        assertEquals(9, byFile["a"]!!.start)
        assertEquals(1, byFile["a"]!!.hold)   // длина ушла вместе с местом: a короткая, на 9 нет перекрытия с c
        assertEquals(5, byFile["b"]!!.start)
        assertEquals(3, byFile["b"]!!.hold)
        // ни одного перекрытия: каждый рисунок начинается не раньше конца предыдущего
        var prevEnd = 0
        for (c in e.cells.sortedBy { it.start }) {
            assertTrue("перекрытие у ${c.file}@${c.start}", c.start >= prevEnd)
            prevEnd = c.start + c.hold
        }
    }

    @Test fun moveToEmptyKeepsHold() {
        val cells = listOf(FrameCell(0, "a", 2), FrameCell(4, "b", 3))
        val e = FrameRipple.move(cells, 4, 8, 10, 10_000)!!
        val b = e.cells.first { it.file == "b" }
        assertEquals(8, b.start); assertEquals(3, b.hold)
    }

    // ---------- 2.1: шаг штампов большой кисти не больше половины диаметра ----------

    @Test fun bigBrushStepStaysWithinHalfDiameter() {
        val e750 = BrushMath.effectiveSpacing(0.22f, 750f)
        assertTrue("шаг $e750 диаметра на r=750", e750 <= 0.25f)
        assertEquals(0.22f, BrushMath.effectiveSpacing(0.22f, 0f), 1e-6f)
        assertEquals(0.5f, BrushMath.effectiveSpacing(0.5f, 750f), 1e-6f)   // свой большой шаг пользователя не режем
    }

    // ---------- 1.3: сглаживание пера догоняет наконечник ----------

    @Test fun penSmootherCapsTrailDistance() {
        val p = PenSmoother()
        p.begin(0f, 0f, 10)
        p.move(1000f, 0f)
        assertTrue("точка под пером, не в шлейфе: x=${p.x}", p.x >= 1000f - PenSmoother.MAX_TRAIL_PX - 0.01f)
    }

    @Test fun penSmootherSmallMovesUnchanged() {
        val p = PenSmoother()
        p.begin(4f, 5f, 10)
        p.move(14f, 15f)
        assertEquals(6.5f, p.x, 0.001f)   // прежняя экспонента на коротких ходах
        assertEquals(7.5f, p.y, 0.001f)
    }

    // ---------- 4.2: заливка-ластик (color 0) чистит альфу области ----------

    @Test fun fillWithTransparentColorErasesRegion() {
        val w = 4; val h = 4
        val px = ByteArray(w * h * 4)
        for (i in 0 until w * h) { px[i * 4] = 200.toByte(); px[i * 4 + 3] = 255.toByte() }   // непрозрачный «красный» (premul R)
        val region = ByteArray(w * h)
        region[1 * w + 1] = 1; region[1 * w + 2] = 1; region[2 * w + 1] = 1; region[2 * w + 2] = 1
        val r = RasterMath.fillResult(px, 0, w, h, region, 0, 0, 0)!!
        assertEquals(2, r.rect.w); assertEquals(2, r.rect.h)
        for (yy in 0..1) for (xx in 0..1) {
            val k = (yy * r.rect.w + xx) * 4   // координаты внутри rect начинаются с (0,0)
            assertEquals(0, r.after[k + 3].toInt() and 0xFF)   // альфа области = 0
            assertEquals(0, r.after[k].toInt() and 0xFF)
            assertEquals(255, r.before[k + 3].toInt() and 0xFF)
        }
        // уже прозрачная область стирать нечего -> null (сообщение «нечего стирать»)
        val clearPx = ByteArray(w * h * 4)
        assertNull(RasterMath.fillResult(clearPx, 0, w, h, region, 0, 0, 0))
    }

    // ---------- 4.1: группа несёт opacity и blend в сцену (композитор изолирует и смешивает) ----------

    @Test fun groupOpacityAndBlendReachSceneOps() {
        val layers = listOf(
            LayerInfo(0, "</G>", 0, 0, 0, 0, 1f, true, 3, 3, "pass", false),
            LayerInfo(1, "A", 0, 0, 100, 100, 1f, true, 0, 3, "norm", false),
            LayerInfo(3, "G", 0, 0, 0, 0, 0.5f, true, 1, -1, "mul ", false)
        )
        val s = SceneBuilder.build(layers, 1000, 1000)
        val ops = s.ops.toList().chunked(4)
        assertEquals(SceneBuilder.OP_BEGIN_GROUP, ops[0][0])
        assertEquals(3, ops[0][1])
        assertEquals(SceneBuilder.BLEND_MULTIPLY, ops[0][2])
        assertEquals(0.5f, s.params[6], 0.001f)   // opacity группы - в параметрах OP_BEGIN_GROUP
        val end = ops.last()
        assertEquals(SceneBuilder.OP_END_GROUP, end[0])
        assertEquals(0.5f, s.params[(ops.size - 1) * 8 + 6], 0.001f)
    }

    // ---------- 1.1: контракт кэша сцен (сброс при смене состояния) ----------

    @Test fun playSceneCacheClearDropsStaleFrames() {
        val cache = PlaySceneCache<String>(1_000_000L) { it.length.toLong() }
        cache.put(5, "before-undo")
        assertEquals("before-undo", cache.get(5))
        cache.clear()   // что должен делать restore() при Undo/Redo
        assertNull(cache.get(5))
    }

    @Test fun nestedGroupsComposeOpacityAndBlendIndependently() {
        fun li(id: Int, name: String, kind: Int, parent: Int, op: Float, blend: String, x: Int = 0, w: Int = 100) =
            LayerInfo(id, name, x, 0, w, w, op, true, kind, parent, blend, false)
        val layers = listOf(
            li(0, "</G>", 3, 11, 1f, "pass", w = 0),
            li(12, "A", 0, 11, 1f, "norm"),
            li(11, "Inner", 1, 10, 0.5f, "mul ", w = 0),
            li(1, "</G>", 3, 10, 1f, "pass", w = 0),
            li(13, "B", 0, 10, 1f, "norm", x = 200),
            li(10, "Outer", 1, -1, 0.8f, "norm", w = 0)
        )
        val s = SceneBuilder.build(layers, 1000, 1000)
        val ops = s.ops.toList().chunked(4)
        assertEquals(
            listOf(
                SceneBuilder.OP_BEGIN_GROUP, SceneBuilder.OP_BEGIN_GROUP, SceneBuilder.OP_LAYER,
                SceneBuilder.OP_END_GROUP, SceneBuilder.OP_LAYER, SceneBuilder.OP_END_GROUP
            ), ops.map { it[0] })
        assertEquals(10, ops[0][1]); assertEquals(SceneBuilder.BLEND_NORMAL, ops[0][2])
        assertEquals(11, ops[1][1]); assertEquals(SceneBuilder.BLEND_MULTIPLY, ops[1][2])
        assertEquals(0.8f, s.params[6], 0.001f)          // внешняя группа: своя opacity в BEGIN…
        assertEquals(0.5f, s.params[8 + 6], 0.001f)      // …внутренняя: своя, не перемноженная с внешней (натив сложит стеком FBO)
        assertEquals(0.5f, s.params[3 * 8 + 6], 0.001f)  // END weekend внутренней несёт ту же пару
        assertEquals(0.8f, s.params[5 * 8 + 6], 0.001f)
    }

    // ---------- 2.x: сквозной скраббинг большого cel-проекта (240 кадров, 3 слоя, перестановки) ----------

    @Test fun celScrubAcrossManyFramesStaysDeterministic() {
        val dur = 240
        val rnd = kotlin.random.Random(7)
        // независимая оракула: видимый файл на кадре по спецификации экспозиций (start..start+hold, обрезан след. началом)
        fun oracle(cells: List<FrameCell>, f: Int): String? {
            val sorted = cells.sortedBy { it.start }
            if (sorted.isEmpty()) return null
            if (f < sorted.first().start) return sorted.first().file
            for (i in sorted.indices) {
                val c = sorted[i]
                val next = sorted.getOrNull(i + 1)?.start ?: dur
                val end = if (c.hold > 0) minOf(next, c.start + c.hold) else next
                if (f in c.start until end) return c.file
                if (f < c.start) return null
            }
            return null
        }
        fun assertNoOverlaps(cells: List<FrameCell>) {
            val spans = FrameMath.spans(cells, dur).sortedBy { it[0] }
            for (i in 1 until spans.size) assertTrue("перекрытие ${spans[i - 1].toList()} / ${spans[i].toList()}", spans[i][0] >= spans[i - 1][1])
            assertEquals("файлы не теряются и не дублятся", cells.map { it.file }.sorted(), cells.map { it.file }.sorted().distinct())
        }
        val layers = (0 until 3).map { li ->
            val cells = ArrayList<FrameCell>()
            var at = rnd.nextInt(0, 4)
            var n = 0
            while (at < dur - 8) {
                cells += FrameCell(at, "L${li}_$n.png", 1 + rnd.nextInt(0, 5))
                at += 1 + rnd.nextInt(0, 7)   // дыры между рисунками есть (hold < шага)
                n++
            }
            cells
        }
        // прямой проход, обратный и прыжками - результат на каждом кадре один и тот же
        val order = (0 until dur).toList() + (dur - 1 downTo 0).toList() +
            List(300) { rnd.nextInt(0, dur) }
        for (cells in layers) for (f in order) {
            assertEquals("кадр $f", oracle(cells, f), FrameMath.visible(cells, f, dur)?.file)
        }
        // перестановки рисунков (обмен с занятым кадром и перенос в пустой) не ломают лесенку
        var cur: List<FrameCell> = layers[0]
        val sorted0 = cur.sortedBy { it.start }
        val mid = sorted0[sorted0.size / 2].start
        val last = sorted0.last().start
        cur = FrameRipple.move(cur, mid, last, dur, 100_000)!!.cells
        assertNoOverlaps(cur)
        val free = (0 until dur).first { f -> cur.none { it.start == f } }
        cur = FrameRipple.move(cur, last, free, dur, 100_000)!!.cells
        assertNoOverlaps(cur)
        for (f in order) assertEquals("после переносa кадр $f", oracle(cur, f), FrameMath.visible(cur, f, dur)?.file)
    }

    // ---------- проводка ViewModel/UI (исходники, как принято в спринт-тестах) ----------

    private fun root(): File = listOf(File("src/main/java/com/vibetoon"), File("app/src/main/java/com/vibetoon")).first { it.isDirectory }
    private fun kt(path: String) = File(root(), path).readText()

    @Test fun undoRestoreClearsScrubSceneCache() {
        val vm = kt("ui/MainViewModel.kt")
        val from = vm.indexOf("private fun restore(snap: Snapshot)")
        assertTrue("restore не найден", from >= 0)
        val body = vm.substring(from, vm.indexOf("\n    private fun ", from + 10))
        assertTrue("restore обязан сбрасывать кэш сцен скрабба (фантом ключей после Undo)", body.contains("playScenes.clear()"))
    }

    @Test fun textureDropSkipsLiveSceneTextures() {
        val vm = kt("ui/MainViewModel.kt")
        val from = vm.indexOf("private fun dropCelTexturesLater")
        val body = vm.substring(from, vm.indexOf("\n    private fun ", from + 10))
        assertTrue("cel-drop обязан пропускать текстуры текущей сцены", body.contains("textureIds"))
        val fromPlay = vm.indexOf("private fun dropPlayCellTexturesLater")
        val playBody = vm.substring(fromPlay, vm.indexOf("\n    private fun ", fromPlay + 10))
        assertTrue("play-drop обязан пропускать текстуры текущей сцены", playBody.contains("textureIds"))
    }

    @Test fun previewStrokeEnsuresResidentTexture() {
        val vm = kt("ui/MainViewModel.kt")
        assertTrue("смазка/деформация зовут возврат текстуры", vm.contains("ensureTextureResident(id)"))
        assertNotNull(vm.indexOf("fun fillAt").takeIf { it >= 0 })
        assertTrue("заливка-ластик прокинута в fillAt", vm.contains("val color = if (eraseFill) 0 else"))
    }

    @Test fun timelineGripAvoidsRailAndPanel() {
        val shell = kt("ui/shell/EditorShell.kt")
        assertTrue("хват таймлайна ужат колонкой инструментов", shell.contains("gripRailStart"))
        assertTrue("отступы хвата - из раскладки, без жёстких 320.dp", shell.contains("spec.sidePanelDp"))
    }

    @Test fun cellHandleReachWidened() {
        val panel = kt("ui/timeline/TimelinePanel.kt")
        assertTrue("ручка удлинения рисунка: потолок 26dp", panel.contains("26.dp.toPx()"))
    }

    @Test fun celSlotEvictionReturnsTexture() {
        val vm = kt("ui/MainViewModel.kt")
        fun bodyOf(sig: String): String {
            val from = vm.indexOf(sig)
            assertTrue("не найден $sig", from >= 0)
            return vm.substring(from, vm.indexOf("\n    private fun ", from + 10))
        }
        // вытеснение cel-слота: реестр чистится по событию, иначе syncCelLayers не грузит файл заново
        val events = bodyOf("private fun handleTextureEvents(")
        assertTrue("evicted cel-слот снимается с публикации", events.contains("celRenderFiles.remove(e.id)"))
        // reloadNonResident: у слота нет MediaItem - ветка cel-слота зовёт syncCelLayers
        val reload = bodyOf("private fun reloadNonResident(")
        assertTrue("cel-ветка в reloadNonResident", reload.contains("celFiles[id] != null && celRenderFiles[id] != celWanted[id]"))
        assertTrue("cel-ветка перезапускает загрузку слота", reload.contains("syncCelLayers()"))
        // любая правка состояния вне кадра чистит кэш сцен (не только Play, как раньше)
        val push = bodyOf("private fun pushScene()")
        assertTrue("центральная инвалидация кэша сцен", push.contains("if (!pushForFrame && !scrubFast) playScenes.clear()"))
        // коммит правки при отсутствующей текстуре возвращает её в GL
        val commit = bodyOf("private fun commitRaster(")
        assertTrue("commitRaster возвращает вытесненную текстуру", commit.contains("ensureTextureResident(id)"))
    }

    // ---------- спринт 68 (аудит модулей 1-4): проводка фиксов ----------

    @Test fun projectsListModeWired() {
        val screen = kt("ui/projects/ProjectsScreen.kt")
        val app = kt("ui/AppViewModel.kt")
        // вид списка сохраняется в prefs рядом с сортировкой
        assertTrue("projectsList читается из prefs", app.contains("prefs.getBoolean(\"projects_list\", false)"))
        assertTrue("setProjectsList пишет prefs", app.contains("putBoolean(\"projects_list\", list)"))
        // экран: состояние, кнопка, одна колонка и компактная карточка
        assertTrue("экран собирает listMode", screen.contains("val listMode by app.projectsList.collectAsStateWithLifecycle()"))
        assertTrue("кнопка вида в панели", screen.contains("app.setProjectsList(!listMode)"))
        assertTrue("список - одна колонка", screen.contains("GridCells.Fixed(1)"))
        assertTrue("карточка получает compact", screen.contains("compact = listMode"))
        assertTrue("компактная строка существует", screen.contains("if (compact) {"))
    }

    @Test fun fontImportCappedAndPolicyNotesRussian() {
        val fonts = kt("data/FontRegistry.kt")
        assertTrue("импорт шрифта ограничен по размеру", fonts.contains("total > MAX_FONT_BYTES"))
        assertTrue("недокопия шрифта удаляется", fonts.contains("dest.delete()"))
        val policy = kt("domain/export/VideoExportPolicy.kt")
        assertTrue("ноты кодека не на китайском", !policy.contains("视频") && !policy.contains("编码器"))
        assertTrue("нота HEVC по-русски", policy.contains("На устройстве нет кодировщика HEVC: видео будет в H.264"))
    }

    // ---------- спринт 68 (аудит 2): ошибки видеодекода и draw-фаза таймлайна ----------

    @Test fun videoDecodeErrorsSurfaceOncePerLayer() {
        val vf = kt("data/VideoFrames.kt")
        assertTrue("callback ошибки с id слоя", vf.contains("private val onError: (Int) -> Unit = { _ -> }"))
        assertTrue("успех сообщает id слоя", vf.contains("onUploaded(id)"))
        assertTrue("null-кадр - ошибка, а не тишина", vf.contains("if (decoded == null) { onError(id); return }"))
        assertTrue("исключение декода - ошибка", vf.contains("onError(id)\n        }"))
        val vm = kt("ui/MainViewModel.kt")
        assertTrue("VM показывает ошибку один раз на слой", vm.contains("videoErrorShown.add(id)"))
        assertTrue("сообщение пользователю", vm.contains("Не удалось декодировать видео"))
        assertTrue("сброс при смене проекта", vm.contains("videoErrorShown.clear()"))
    }

    @Test fun symbolMarkersSortedOutsideDraw() {
        val tp = kt("ui/timeline/TimelinePanel.kt")
        assertTrue("сортировка мемоизирована", tp.contains("remember(symMarkers) { symMarkers.sortedBy { it.frame } }"))
        assertTrue("подписи мемоизированы", tp.contains("remember(sortedSym)"))
        assertTrue("в draw сортировки нет", !tp.contains("val sorted = symMarkers.sortedBy"))
    }

    // ---------- спринт 68 (аудит 3): raster-инструменты на заблокированном слое ----------

    @Test fun lockedRasterTargetExplainsLock() {
        val vm = kt("ui/MainViewModel.kt")
        assertTrue("rasterDown различает заблокированную цель", vm.contains("if (t != null && isLockedId(t)) lockedNotice()"))
        assertTrue("lockedNotice объясняет замок", vm.contains("Слой заблокирован: снимите замок в списке слоёв"))
    }
}
