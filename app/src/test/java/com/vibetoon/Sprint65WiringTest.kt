package com.vibetoon

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Спринт 65: проводка исправлений связки Kotlin ↔ C++ / OpenGL ES 3.0 (текстом исходников). Поведение проверяют
 * Sprint65Test (Kotlin) и нативные тесты PackPolicyTest / UploadQueueTest (g++ в CI).
 */
class Sprint65WiringTest {
    private fun file(path: String): File = File(path).takeIf { it.exists() } ?: File("../$path").takeIf { it.exists() } ?: File("app/$path")
    private fun text(path: String) = file(path).readText()
    private val vm by lazy { text("src/main/java/com/vibetoon/ui/MainViewModel.kt") }
    private val view by lazy { text("src/main/java/com/vibetoon/render/VtGLSurfaceView.kt") }
    private val renderer by lazy { text("src/main/cpp/render/Renderer.cpp") }
    private val paint by lazy { text("src/main/cpp/render/Paint.cpp") }
    private val bridge by lazy { text("src/main/cpp/jni/RenderBridge.cpp") }

    private fun body(src: String, start: String, end: String = "\n    }\n"): String {
        val i = src.indexOf(start)
        assertTrue("нет: $start", i >= 0)
        val s = src.substring(i)
        return s.substring(0, s.indexOf(end).let { if (it < 0) s.length else it })
    }

    @Test fun nativeReadsFailInsteadOfReturningZeros() {
        val r = body(renderer, "bool Renderer::readLayerPixels(", "\n}\n")
        assertTrue(r.contains("ok = checkGl(\"readLayerPixels\")"))
        assertTrue(r.contains("catch (const std::bad_alloc&)"))
        assertTrue(body(renderer, "void Renderer::clearTextures()", "\n}\n").contains("dropPaintWork();"))
        assertTrue(body(renderer, "void Renderer::release()", "\n}\n").contains("dropPaintWork();"))
        assertTrue(body(renderer, "int Renderer::replaceTextureChecked(", "\n}\n").contains("if (paintActive_ && paintLayer_ == layerId) return -3;"))
        val async = body(paint, "bool Renderer::paintEndAsync(", "\n}\n")
        assertTrue("поставленное чтение = true", async.trimEnd().endsWith("return true;"))
        assertTrue(body(paint, "bool Renderer::paintRestore(", "\n}\n").contains("pack::rectInside(x, y, w, h, tex.w, tex.h)"))
        assertTrue(body(paint, "bool Renderer::paintEnd(", "\n}\n").contains("pack::rectInside(x, y, w, h, tex.w, tex.h)"))
    }

    @Test fun jniPacksApplyWholePrefixInsteadOfKeepingStaleState() {
        for (f in listOf("RenderNative_setWarps", "RenderNative_setPerspectives", "RenderNative_setTurbulence", "RenderNative_setScene"))
            assertTrue(f, body(bridge, f, "\n}\n").contains("vt::pack::fixedPrefix("))
        val fx = body(bridge, "RenderNative_setEffects", "\n}\n")
        assertTrue(fx.contains("vt::pack::effectPrefix(c, declared, env->GetArrayLength(data))"))
        assertFalse("старый подсчёт с отрицательными счётчиками", fx.contains("need += 10LL * c[k]"))
        assertTrue(body(bridge, "RenderNative_paintRestore", "\n}\n").contains("vt::pack::rgbaBytes(w, hh)"))
        assertTrue(bridge.contains("Java_com_vibetoon_nativebridge_RenderNative_uploadPendingFor"))
        assertTrue(text("src/main/java/com/vibetoon/nativebridge/RenderNative.kt").contains("external fun uploadPendingFor(layerId: Int): Boolean"))
        assertTrue(text("../.github/workflows/android-build.yml").contains("app/src/test/cpp/PackPolicyTest.cpp"))
    }

    @Test fun strokeRepliesArePairedAndCommittedInOrder() {
        assertFalse("свой цикл опроса на штрих", view.contains("private fun pollPaint("))
        assertTrue(view.contains("com.vibetoon.domain.paint.ReadbackFifo<ByteArray>()"))
        val soft = body(view, "fun paintEndSoft(")
        assertTrue(soft.contains("paintReads.enqueueAsync(callback)") && soft.contains("paintReady(callback, vtRenderer.paintEnd(true))"))
        assertTrue(body(view, "private fun pumpPaintReads()").contains("paintReads.deliver(r).forEach { it() }"))
        assertTrue("смена проекта отвечает прежним получателям", body(view, "    fun clearTextures() {\n        queueEvent").contains("paintReads.abandon()"))
        assertTrue(body(view, "suspend fun clearTexturesAndWait()").contains("paintReads.abandon()"))
        assertTrue("сторож билета", body(vm, "private fun reservePaintEntry()").contains("paintOrder.expire(ticket)"))
        val d = body(vm, "private fun deliverPaint(")
        assertTrue(d.contains("finishPaintEntry(ticket, null)") && d.contains("finishPaintEntry(ticket, op)"))
        assertFalse(d.contains("commitPaintOp(op)"))
        assertTrue(body(vm, "private fun commitRaster(").contains("finishPaintEntry(reservePaintEntry(), op)"))
        assertTrue(body(vm, "private fun clearHistory()").contains("repeat(paintOrder.reset()) { pendingEntryEnd() }"))
        val up = body(vm, "private fun paintUpCore()")
        assertTrue(up.indexOf("markStrokeDirty(layer)") in 0 until up.indexOf("endView.paintEndSoft(layer)"))
    }

    @Test fun frameDrawingCountsAsShownOnlyAfterUpload() {
        val u = body(vm, "private fun updateCells(")
        val wait = u.indexOf("awaitCellTexture(m.id, cellW, cellH)")
        assertTrue(wait in 0 until u.indexOf("if (plain) cellShown.remove(m.id) else cellShown[m.id] = actFile"))
        assertTrue(u.contains("CellUploadCheck.Verdict.REJECTED"))
        assertTrue(body(vm, "private suspend fun awaitCellTexture(").contains("view.textureAfterUploads(id)"))
        assertTrue(body(view, "fun textureAfterUploads(").contains("RenderNative.uploadPendingFor(layerId)"))
        assertTrue(view.contains("ScenePack.problems(s, deep = false)"))
        val t = text("src/main/java/com/vibetoon/data/TextRenderer.kt")
        assertTrue(t.contains("TextSizing.size(sizePx, MIN_SIZE, MAX_SIZE)") && t.contains("TextSizing.bitmap(totalW, totalH, MAX_SIDE)"))
    }

    @Test fun celSaveFillAndThumbsArePinnedToCurrentFrame() {
        // Fill не стартует и не читает барьер, пока Transform/перенос меняет текстуры, и сверяет снимок владельца кадра.
        val fill = body(vm, "private fun fillAt(")
        assertTrue(fill.contains("if (_selectionExtractBusy.value || movePending != null)"))
        assertTrue(fill.contains("ownerFilesAtTap"))
        assertTrue(fill.contains("rid !in celLoading"))
        // Transform симметрично не стартует посреди заливки.
        assertTrue(body(vm, "private fun moveSelectionExpanded(").contains("if (rasterBusy)"))
        // Cel-слот на сохранении пинится: ни syncCelLayers, ни загрузка не перезагружают его чужим файлом посреди чтения в файл.
        assertTrue(body(vm, "private fun syncCelLayers(").contains("rid in savingCels"))
        assertTrue(body(vm, "private fun loadCelLayer(").contains("rid in savingCels"))
        assertTrue(body(vm, "private suspend fun writePaintedLayer(").contains("cel-slot-not-current"))
        assertTrue(body(vm, "private suspend fun flushPaintSaves(").contains("if (pins.isNotEmpty()) syncCelLayers()"))
        // Cel-правка освежает живую миниатюру; снимок чужой текстуры слота не кладётся под ключ этого файла.
        assertTrue(body(vm, "private fun commitRaster(").contains("if (id in celFiles) invalidateThumb(id)"))
        assertTrue(body(vm, "fun requestThumb(").contains("celRenderFiles[id] != shownRel"))
        // Мутация стека кадра инвалидирует миниатюры затронутых файлов.
        assertTrue(body(vm, "private fun editCelStack(").contains("liveCellThumbs.remove(pth.absolutePath)"))
        // Нижний лист считается от доступной высоты (минус таймлайн): не уезжает под таймлайн при его подъёме.
        assertTrue(text("src/main/java/com/vibetoon/ui/shell/EditorShell.kt").contains("sheetTopDp(maxHdp, sheetFrac, timelineBudget.value)"))
    }

    @Test fun fillAfterTransformAndThumbGripLayoutRound4() {
        // Fill сначала дописывает pending-патчи (Transform), барьер - по актуальным текстурам кадра;
        // клип заливки - только выделение целевого слоя/его владельца, не чужое выделение кольца на лайне.
        val fill = body(vm, "private fun fillAt(")
        assertTrue(fill.contains("if (!flushPaintWithRetry())"))
        assertTrue(fill.contains("sel?.id == celFiles[id]?.first"))
        // Живая миниатюра cel-файла не сбрасывается записью на диск, пока файл в текстуре слота;
        // загрузка слота переиспользует готовую живую миниатюру без нового GL-снимка (нет мигания при скраббинге).
        assertTrue(body(vm, "private fun liveThumbDiskChanged(").contains("celRenderFiles.values.any"))
        assertTrue(body(vm, "private fun loadCelLayer(").contains("val liveThumb = liveCellThumbs.get(projects.fileOf(pid, file).absolutePath)"))
        assertTrue(body(vm, "private fun loadCelLayer(").contains("if (liveThumb != null) thumbs[rid] = liveThumb"))
        // Лист клипится по своим границам с явной высотой над таймлайном; хват таймлайна объявлен ПОСЛЕ листа
        // в том же Box (иначе лист перекрывал его полосу и перехватывал перетаскивание).
        val shell = text("src/main/java/com/vibetoon/ui/shell/EditorShell.kt")
        assertTrue(shell.contains(".padding(top = sheetTop.dp, bottom = timelineBudget + gripReserve).clipToBounds()"))
        assertTrue(shell.contains("Modifier.height((maxHdp - sheetTop - timelineBudget.value - gripReserve.value).coerceAtLeast(0f).dp)"))
        val sheetAt = shell.indexOf("visible = rightOpen && !full && !layersCompact")
        val gripAt = shell.indexOf("Хват таймлайна - ПОСЛЕДНИМ в родительском Box")
        assertTrue(sheetAt >= 0 && gripAt > sheetAt)
        assertTrue(shell.substring(gripAt).contains("detectVerticalDragGestures"))
    }

    @Test fun chaoticMiniStripScrubAndTransformFrameRound5() {
        // Миниатюры: снимок публикуется только в поколении кадров, на котором запрошен (хаотичное тыканье
        // мини-полосы кадров не кладёт чужие снимки в thumbs/liveCellThumbs).
        val thumb = body(vm, "fun requestThumb(")
        assertTrue(thumb.contains("val fgen = frameSwitchGen.get()"))
        assertTrue(thumb.contains("fgen != frameSwitchGen.get()"))
        // Скраббинг: cel-загрузка кадра держит барьер показа сцены - покрас не отстаёт от лайна при смене кадра.
        assertTrue(body(vm, "private fun syncCelLayers(").contains("RenderHost.presentFence.hold()"))
        assertTrue(body(vm, "private fun loadCelLayer(").contains("hold?.release()"))
        // Рамка слоя: contentBox кэшируется только для того файла рисунка, чья альфа прочитана.
        assertTrue(body(vm, "private suspend fun ensureBox(").contains("fileAtRead"))
        assertTrue(body(vm, "private fun updateCells(").contains("if (!plain) dropBox(m.id)"))
        // Fill запрещён при открытой рамке Transform (live-предпросмотр, пиксели старые) и (для базового слоя)
        // при занятой подмене его рисунка. Cel-цели подмена владельца не мешает: commitRaster сверит копию слота.
        val fill = body(vm, "private fun fillAt(")
        assertTrue(fill.contains("if (selBox != null)"))
        assertTrue(fill.contains("celFiles[id] == null && fillOwnerId in cellBusy"))
    }

    @Test fun deadCelSlotsCannotResurrectDeletedPaintRound6() {
        // Слоты строк, которых больше нет ни в одном кадре владельца, сбрасываются целиком (текстура, учёт, миниатюры):
        // переиспользованный nextId не воскрешает заливку удалённого слоя в новом пустом.
        val sync = body(vm, "private fun syncCelLayers(")
        assertTrue(sync.contains("val alive = HashSet<Int>()"))
        assertTrue(sync.contains("val dead = celFiles.keys.filter"))
        assertTrue(sync.contains("dropCelTexturesLater(dead)"))
        // Файла нового пустого слоя ещё нет: в слот ложится пустая текстура именно этого файла (не зомби, не drop).
        val load = body(vm, "private fun loadCelLayer(")
        assertTrue(load.contains("ПУСТАЯ текстура именно этого файла"))
        // Рамка Transform и её применение читают актуальный quad только что пересобранной сцены.
        assertTrue(body(vm, "private fun beginSelectionTransform(").contains("pushScene()"))
        assertTrue(body(vm, "private fun transformSelectionInPlace(").contains("pushScene()"))
    }

    @Test fun fillUnlockedAndThumbsCalmRound7() {
        // Fill ждёт загрузки текстуры целевого cel-слоя вместо вечного «слой не загружен» на новых пустых слоях.
        val fill = body(vm, "private fun fillAt(")
        assertTrue(fill.contains("while (celRenderFiles[id] != targetFile && waitedMs < 2000)"))
        // Снимок миниатюры до применения загрузки текстуры не публикуется под ключом нового файла.
        assertTrue(body(vm, "fun requestThumb(").contains("if (RenderNative.uploadPendingFor(id))"))
        // Во время скраббинга декод миниатюр не стартует (нет каскада stat/onReady на каждый шаг плейхеда).
        assertTrue(body(vm, "fun celFileThumb(").contains("!_playing.value && !scrubbing"))
        assertTrue(body(vm, "fun frameThumb(").contains("ScrubSettle.active(scrubMoveAt"))
        // Полоса хвата таймлайна не залезает на открытое правое окно в ландшафте.
        // Спринт-фикс 1.4: хват - в ширине таймлайна (колонка инструментов + панель отступы из spec, не жёсткие dp).
        val shell = text("src/main/java/com/vibetoon/ui/shell/EditorShell.kt")
        assertTrue(shell.contains("val gripRailStart = if (!spec.toolbarBottom && !spec.toolsAtEnd) spec.railDp else 0f"))
        assertTrue(shell.contains("val gripSideEnd = if (sideOpen && !spec.sidePanelOverlay && sideAtRight) spec.sidePanelDp else 0f"))
        assertTrue(shell.contains("end = (gripRailEnd + gripSideEnd).dp"))
    }

    @Test fun stage1IsolationAndMutationOnlyThumbs() {
        // Публикация загрузки слота - только тот же файл и та же ревизия файла, что на старте загрузки.
        val load = body(vm, "private fun loadCelLayer(")
        assertTrue(load.contains("val revAtLoad = celRevisions.revisionOf(file)"))
        assertTrue(load.contains("target == file && celRevisions.isCurrent(file, revAtLoad)"))
        assertTrue(load.contains("!celRevisions.isCurrent(file, revAtLoad)"))
        // Снимок миниатюры при загрузке - только если миниатюры файла нет вообще (не по смене кадра).
        assertTrue(load.contains("val diskThumb = frameThumbs.get(projects.fileOf(pid, file), false)"))
        // Запись cel-файла двигает его ревизию.
        assertTrue(body(vm, "private suspend fun writePaintedLayer(").contains("celRevisions.bump(it.second)"))
        // Смена рисунка кадра не переснимает миниатюру (snap=false); мутации - с обычным снимком.
        assertTrue(body(vm, "private fun updateCells(").contains("invalidateThumb(m.id, snap = false)"))
        assertTrue(body(vm, "private fun invalidateThumb(").contains("if (!snap) return"))
        // Живая миниатюра показанного файла отдаётся без GL-снимка, а мутация заранее сбрасывает её.
        val req = body(vm, "fun requestThumb(")
        assertTrue(req.contains("Живая миниатюра показанного файла уже есть"))
        assertTrue(req.contains("val liveRel = celFiles[id]?.second ?: cellShown[id]"))
        assertTrue(body(vm, "private fun invalidateThumb(").contains("liveCellThumbs.remove(projects.fileOf(pidNow, rel).absolutePath)"))
    }

    @Test fun stage2ScrubCoalescingPrefetchAndOnionPlan() {
        // По устройству: скраб не выбрасывает кадры. Кадр применяется только догонялкой после vsync и только
        // когда предыдущий показан (settled барьера): синхронное применение в событии касания обгоняло отрисовку,
        // и промежуточные кадры заменялись в GL-очереди до показа; settle доводит очередь тем же drainScrubPath.
        val scrub = body(vm, "fun scrubTo(")
        assertTrue(scrub.contains("scrubVisual.offer(target, _frame.value)"))
        assertFalse("кадр не применяется синхронно в событии касания", scrub.contains("applyScrubFrame(next)"))
        assertTrue(scrub.contains("scheduleScrubVisual()"))
        assertFalse(scrub.contains("shouldDefer"))
        assertTrue(body(vm, "private fun scheduleScrubVisual(").contains("awaitNextFrame()"))
        assertTrue(body(vm, "private fun scheduleScrubVisual(").contains("scrubVisual.pollLatest(_frame.value)"))
        assertFalse(body(vm, "private fun scheduleScrubVisual(").contains("awaitFenceSettled()"))
        val settle = body(vm, "private fun scheduleScrubSettle()")
        assertTrue(settle.contains("drainScrubPath()"))
        assertFalse(settle.contains("takePending"))
        assertTrue(settle.contains("finishScrubSettle("))
        val finish = body(vm, "private fun finishScrubSettle(")
        assertTrue(finish.contains("updateSymbols(_frame.value)"))
        assertTrue(finish.contains("pushScene()"))
        // План кальки за кадр считается один раз (в setFrame), refreshOnion переиспользует его по штампу входов.
        assertTrue(body(vm, "private fun refreshOnion(").contains("ghostPlanFresh"))
        assertTrue(body(vm, "fun setFrame(frame: Int)").contains("ghostPlanFresh = true"))
        // Предзагрузка - кольцевое окно по направлению от числа слоёв кадра; очередь декода не обрывается на 8 файлах.
        val prefetch = body(vm, "private fun prefetchCells(")
        assertTrue(prefetch.contains("CellCachePolicy.windowIndices(sorted.size, at, dir, depth, behind, _loop.value)"))
        assertTrue(prefetch.contains("layerCount"))
        assertTrue(text("src/main/java/com/vibetoon/data/CellFrameCache.kt").contains("const val MAX_QUEUED = 24"))
        // Прогрев форм во время жеста отложен до settle.
        assertTrue(body(vm, "private fun updateSymbols(").contains("ScrubSettle.active(scrubMoveAt"))
    }

    @Test fun fillUnblocksAfterCelSlotWedgeRound8() {
        // Загрузка cel-слота: watchdog перезапускает зависшую загрузку, неуспешная публикация ограниченно повторяется,
        // размер слота берётся из файла, а не из paintSizes владельца.
        val sync = body(vm, "private fun syncCelLayers(")
        assertTrue(sync.contains("celLoadStartedAt[rid]"))
        assertTrue(sync.contains("2500L"))
        val load = body(vm, "private fun loadCelLayer(")
        assertTrue(load.contains("var published"))
        assertTrue(load.contains("n <= 3"))
        assertTrue(load.contains("loadedW = d.bitmap.width"))
        assertTrue(load.contains("if (celLoadStartedAt[rid] == startedAt)"))
        // Fill ждёт готовность с nudge-синком вместо мгновенного отказа при загрузке/wedged-слоте.
        val fill = body(vm, "private fun fillAt(")
        assertTrue(fill.contains("while (celRenderFiles[id] != targetFile && waitedMs < 2000) { syncCelLayers(); delay(25); waitedMs += 25 }"))
        assertTrue(fill.contains("id in celLoading || fillOwnerId in cellBusy"))
        // Миниатюры ленты cel-слоёв: по файлу+ревизии, без слотовых снимков из композиции; на протяжке плитка заморожена.
        val tab = text("src/main/java/com/vibetoon/ui/shell/CelLayersTab.kt")
        assertTrue(tab.contains("val scrubbing by vm.scrubbing.collectAsState()"))
        assertTrue(tab.contains("if (scrubbing) frozen else candidate"))
        assertTrue(tab.contains("vm.celFileThumbExact(row.file)"))
        assertTrue(tab.contains("vm.celFileRevision(row.file)"))
        assertFalse(tab.contains("vm.requestThumb"))
        assertFalse(tab.contains("vm.celThumbId"))
        assertTrue(body(vm, "private fun beginScrubPreview()").contains("_scrubbing.value = true"))
        assertTrue(body(vm, "private fun finishScrubSettle(").contains("_scrubbing.value = false"))
        // Onion: no-op refresh не отменяет идущую загрузку (токен после раннего выхода), при скраббе призрак грузится из кэша.
        val refresh = body(vm, "private fun refreshOnion(")
        assertTrue(refresh.indexOf("if (same && need.isEmpty() && twSame) return") < refresh.indexOf("onionTaskGate.next()"))
        assertTrue(refresh.contains("cellCache.has(file)"))
        assertTrue(refresh.contains("if (!same && !scrubLight)"))
    }
}
