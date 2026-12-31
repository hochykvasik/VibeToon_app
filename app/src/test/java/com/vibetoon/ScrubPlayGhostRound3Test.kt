package com.vibetoon

import com.vibetoon.domain.render.PlaybackProxy
import com.vibetoon.domain.ui.EditorLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Раунд по устройству (Xiaomi Pad 7, сборка 59d5c9f): при Play плитки покадрового слоя пустые,
 * при скраббе покрас не успевал и лайн пропадал даже на медленной протяжке, призрак кальки показывал
 * только лайн без покраса, а на последнем кадре лайн отставал от кадра 1 при верном покрасе.
 * Причины: декод базового рисунка в скраббе шёл общим load() - FIFO пула декодировал все промежуточные
 * кадры и отставал от пальца секундами; cel-слот грузился поколенчески и выбрасывался сменой поколения;
 * черновая ветвь призрака грузила голый файл базы без композита, а билет слота переиздавался на каждый
 * refreshOnion и убивал идущую загрузку; план Play прогревал только cel-текстуры (базовые догружались
 * уже в цикле и проигрывали барьеру кадра), а при режиме «Выкл» cellScale возвращал null и текстуры
 * Play базы отключались; точная миниатюра в Play не стартовала декод, а её stat-ключ жил 2 с.
 */
class ScrubPlayGhostRound3Test {
    private fun file(path: String): File = File(path).takeIf { it.exists() } ?: File("../$path").takeIf { it.exists() } ?: File("app/$path")
    private fun text(path: String) = file(path).readText()
    private val vm by lazy { text("src/main/java/com/vibetoon/ui/MainViewModel.kt") }

    private fun body(src: String, start: String, end: String = "\n    }\n"): String {
        val i = src.indexOf(start)
        assertTrue("нет: $start", i >= 0)
        val s = src.substring(i)
        return s.substring(0, s.indexOf(end).let { if (it < 0) s.length else it })
    }

    @Test fun scrubDecodeSkipsStaleBeforeStartButLandsStartedDecode() {
        // loadScrub: поколение проверяется ДО декода (устаревший заказ очереди пропускается за O(1)),
        // начавшийся декод не выбрасывается - битмап уходит вызывающему, публикацию отсекают билет/сверка.
        val cache = text("src/main/java/com/vibetoon/data/CellFrameCache.kt")
        val scrub = body(cache, "    fun loadScrub(file: File, generation: Long): Frame? {")
        assertTrue(scrub.indexOf("generation != loadGeneration.get()") < scrub.indexOf("importer.decodeImage"))
        assertFalse(scrub.contains("bmp.recycle()"))
        // База при скраббе - loadScrub; вне скрабба прежний поколенческий loadCurrent.
        val upd = body(vm, "private fun updateCells(")
        assertTrue(upd.contains("if (_scrubbing.value) cellCache.loadScrub(projects.fileOf(pid, actFile), loadGen) else cellCache.loadCurrent(projects.fileOf(pid, actFile), loadGen)"))
        // Cel-слот при скраббе - тот же путь: поколение Play/смены кадра больше не выбрасывает его декод.
        val load = body(vm, "private fun loadCelLayer(")
        assertTrue(load.contains("if (_scrubbing.value) cellCache.loadScrub(src, loadGen) else cellCache.loadCurrent(src, loadGen)"))
    }

    @Test fun ghostCompositesInEveryBranchWithStableTicket() {
        val refresh = body(vm, "private fun refreshOnion()")
        // Композит кадра - во всех ветвях загрузки призрака, включая черновую половинную времени скрабба.
        assertTrue(refresh.split("ghostComposite(pid, g, d.bitmap)").size >= 4)
        assertTrue(refresh.contains("cellCache.loadScrub(file, loadGen)"))
        // Билет слота - на пару (слот, файл), а не новый на каждый refresh: идущая загрузка не умирает.
        assertTrue(refresh.contains("ghostTicket(it)"))
        assertFalse(refresh.contains("textureUploadTicket(it.id)"))
        val ticket = body(vm, "private fun ghostTicket(")
        assertTrue(ticket.contains("cur.first == g.file"))
        // При отказе по билету - один повтор со свежим билетом, но только пока слот принадлежит этому
        // файлу: иначе повтор записывал устаревший рисунок поверх свежего призрака (лог устройства).
        val upload = body(vm, "private fun uploadGhost(")
        assertTrue(upload.contains("RenderNative.uploadBitmapIfCurrent(g.id, bmp, fresh)"))
        assertTrue(upload.contains("if (cur.first != g.file) return false"))
        assertTrue(refresh.contains("uploadGhost(g, bmp, tickets.getValue(g.id), relevantNow(g))"))
    }

    @Test fun playPlanWarmsBaseTexturesAndScaleNeverNullForNonEmptyRange() {
        val plan = body(vm, "private suspend fun planPlayCells(")
        assertTrue(plan.contains("PlaybackProxy.cellScale(playProxyMode, sizes, playCells.budgetBytes)"))
        assertTrue(plan.contains("PlaybackProxy.fallbackScale(sizes.size, playCells.budgetBytes)"))
        // База диапазона прогревается в разогреве Play так же, как cel: кадр цикла не встречает её пустой.
        assertTrue(plan.contains("ensurePlayCell(pid, bm, bf, playCells.key(bm.id, bf, scale), holdFrame = false)"))
        // Точные миниатюры плиток прогреваются фоном на старте Play.
        assertTrue(plan.contains("frameThumbs.getExact(projects.fileOf(pid, bf), true)"))
        assertTrue(plan.contains("frameThumbs.getExact(projects.fileOf(pid, cf), true)"))
        // Чистые правила запасного масштаба; прежняя семантика cellScale (null при переполнении) - без изменений.
        assertNull(PlaybackProxy.fallbackScale(0, 1_000_000L))
        assertNull(PlaybackProxy.fallbackScale(3, 0L))
        assertEquals(0.375f, PlaybackProxy.fallbackScale(3, 1_000_000L))
        assertNull(PlaybackProxy.cellScale(PlaybackProxy.Mode.OFF, listOf(2048 to 1620), 1L))
        assertEquals(1f, PlaybackProxy.cellScale(PlaybackProxy.Mode.OFF, listOf(16 to 16), 1_000_000L))
    }

    @Test fun exactThumbSchedulesDecodeOnMissDuringPlay() {
        // Промах точного кэша в Play (stat старше TTL) заказывает точную версию фоном: плитка наполняется
        // по frameThumbVersion, а не остаётся пустой до конца Play. Чужие версии по-прежнему не показываются.
        val exact = body(vm, "    fun celFileThumbExact(file: String): androidx.compose.ui.graphics.ImageBitmap? {")
        assertTrue(exact.contains("frameThumbs.getExact(path, false)?.let { return it }"))
        assertTrue(exact.contains("frameThumbs.getExact(path, true)"))
    }

    @Test fun phonePortraitTimelineMinimumFitsPanelContent() {
        // На телефоне в портрете сохранённая хватом высота таймлайна могла быть 104 dp - ниже контента
        // панели (транспорт+кнопки+линейка+строки): низ обрезался, иконки строк пропадали. Минимум поднят
        // так, чтобы панель целиком помещалась при любом сохранённом значении хвата.
        val spec = EditorLayout.of(411f, 891f, leftHanded = false)
        assertTrue(spec.phone && spec.portrait)
        assertTrue("min=${spec.timelineMinDp}", spec.timelineMinDp >= 170f)
        assertTrue(EditorLayout.timelineHeight(spec, 891f, 104f) >= 170f)
    }

    @Test fun scrubSettleFinishesCurrentFrameLoads() {
        // На остановке пальца декод cel-слота мог отмениться superseded (палец ушёл и вернулся на кадр):
        // (finishScrubSettle доводит только cel-слоты - syncCelLayers, без полного updateCells.)
        // без повторного запуска слот оставался недогруженным до случайного внешнего sync. finishScrubSettle
        // доводит текущий кадр updateCells - занятые/показанные ветки пропускаются самим updateCells.
        val finish = body(vm, "private fun finishScrubSettle(")
        assertTrue(finish.contains("syncCelLayers()"))
        assertTrue(finish.contains("_scrubbing.value = false"))
        assertTrue(finish.indexOf("_scrubbing.value = false") < finish.indexOf("syncCelLayers()"))
        // Полный updateCells на settle не зовём: его updateSymbols/prefetch тормозили показ покраса
        // при медленном скраббе (регрессия после 0d6fbea); база доводтся хвостовой сверкой самой загрузки.
        assertFalse(finish.contains("updateCells(_frame.value)"))
    }

    @Test fun phonePortraitGripReserveAndToolLabels() {
        // Телефонный портрет: хват таймлайна - оверлей над панелью; без резерва он накрывал низ строки
        // инструментов и нижнего листа (кнопки действий). Подписи инструментов в строке под холстом
        // показываются всегда (строка листается по горизонтали), ширина слота - без обрезки подписей.
        val shell = text("src/main/java/com/vibetoon/ui/shell/EditorShell.kt")
        assertTrue(shell.contains("val gripReserve = if (timelineOpen && !full)"))
        assertTrue(shell.contains("bottom = timelineBudget + gripReserve"))
        assertTrue(shell.contains("padding(bottom = gripReserve)"))
        assertTrue(shell.contains("iconsOnly = false"))
        assertTrue(shell.contains("Modifier.width(if (iconsOnly) 44.dp else 68.dp)"))
    }

    @Test fun pointLogsCoverScrubPlayOnionPaths() {
        // Точечные логи только на путях скрабба/Play/кальки (без per-vsync спама): VT/Frames - посадка
        // рисунка кадра, VT/Tex - cel-декод и призраки, VT/Anim - план текстур Play на старте.
        assertTrue(body(vm, "private fun updateCells(").contains("Log.i(\"VT/Frames\""))
        assertTrue(body(vm, "private fun loadCelLayer(").contains("Log.i(\"VT/Tex\""))
        assertTrue(body(vm, "private fun refreshOnion()").contains("Log.i(\"VT/Tex\""))
        assertTrue(body(vm, "private suspend fun planPlayCells(").contains("play plan: mode"))
    }
}
