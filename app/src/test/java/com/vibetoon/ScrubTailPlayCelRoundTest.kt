package com.vibetoon

import com.vibetoon.domain.render.PlayCellTextures
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Раунд по устройству (Xiaomi Pad 7, лог vibetoon_play_scrub.log): при быстром скраббе покрас cel пропадал
 * в самом конце переключения от предыдущего кадра; в Play cel-покрас был виден только на первом кадре,
 * ко второму приходил лишь через ~9 циклов, а строка Layer 1 в панели cel теряла миниатюру с покрасom.
 * Причины по логу: холст 2048x1620, декод файла ~180 мс при поколении кадра Play ~41 мс (результат декода
 * выбрасывался, файл декодировался 21-33 раза), cel-текстуры Play не существовало вовсе (копия кадра ждала
 * загрузку слота полным путём), устаревшая публикация загрузки слота сбрасывала текстуру прямо под ещё
 * показываемым предыдущим кадром, а строгая миниатюра панели в Play возвращала null до дисковой версии.
 */
class ScrubTailPlayCelRoundTest {
    private fun file(path: String): File = File(path).takeIf { it.exists() } ?: File("../$path").takeIf { it.exists() } ?: File("app/$path")
    private fun text(path: String) = file(path).readText()
    private val vm by lazy { text("src/main/java/com/vibetoon/ui/MainViewModel.kt") }

    private fun body(src: String, start: String, end: String = "\n    }\n"): String {
        val i = src.indexOf(start)
        assertTrue("нет: $start", i >= 0)
        val s = src.substring(i)
        return s.substring(0, s.indexOf(end).let { if (it < 0) s.length else it })
    }

    @Test fun staleCelPublishKeepsSlotTextureForPreviousFrame() {
        // Загрузка, чья публикация устарела (кадр ушёл дальше), снимает только публикацию: текстуру она не
        // сбрасывает - предыдущий кадр сцены ещё ссылается на слот до показа нового кадра, и сброс гасил
        // покрас ровно на хвосте переключения.
        val load = body(vm, "private fun loadCelLayer(")
        assertFalse(load.contains("dropTextures(intArrayOf(rid))"))
        assertTrue(load.contains("(celRenderFiles[rid] != file || !celRevisions.isCurrent(file, revAtLoad))"))
        assertTrue(load.contains("celRenderFiles.remove(rid)"))
        // Публикация успешного пути и пустая текстура нового слоя не пострадали.
        assertTrue(load.contains("celRenderFiles[rid] = file"))
        assertTrue(load.contains("ПУСТАЯ текстура именно этого файла"))
    }

    @Test fun celSlotEvictionDropsTexturesAfterTransition() {
        // Вытеснение по LRU и cleanup мёртвых строк снимают учёт сразу, а текстуру GL сбрасывают с опозданием
        // и только если слот не ожил снова: немедленный сброс мог погасить ещё показываемый предыдущий кадр.
        val sync = body(vm, "private fun syncCelLayers(")
        assertTrue(sync.contains("dropCelTexturesLater(evict)"))
        assertTrue(sync.contains("dropCelTexturesLater(dead)"))
        assertFalse(sync.contains("dropTextures(evict.toIntArray())"))
        assertFalse(sync.contains("dropTextures(dead.toIntArray())"))
        val drop = body(vm, "private fun dropCelTexturesLater(")
        assertTrue(drop.contains("celRenderFiles[it] == null && celWanted[it] == null && it !in celLoading"))
    }

    @Test fun generationDiscardedDecodeStillWarmsBitmapCache() {
        // Лог устройства: каждый cel-файл декодировался 21-33 раза за сессию - декод, отменённый сменой
        // поколения, выбрасывался с recycle. Теперь он валиден и ложится в кэш (вызывающему не отдаётся).
        val cache = text("src/main/java/com/vibetoon/data/CellFrameCache.kt")
        val loadCurrent = body(cache, "    fun loadCurrent(file: File, generation: Long): Frame? {")
        assertTrue(loadCurrent.indexOf("generation != loadGeneration.get()") < loadCurrent.indexOf("importer.decodeImage"))
        assertTrue(loadCurrent.indexOf("importer.decodeImage") < loadCurrent.indexOf("if (!remember(file, key, bmp)) bmp.recycle()"))
        assertTrue(loadCurrent.contains("bmp.recycle()"))
    }

    @Test fun playBuildsCelCopiesFromPlayTextures() {
        // В Play cel-копия кадра строится по своей текстуре Play (файл+масштаб), а не ждёт слот полным путём,
        // который поколение Play выбрасывает каждый кадр. Пока текстуры нет - копия скрыта (HIDE), не чужой слот.
        assertTrue(body(vm, "private fun celCopiesNow()").contains("celPlayCovers(rid, l.file)"))
        val aliases = body(vm, "private fun playCelAliases(")
        assertTrue(aliases.contains("playCells.key(rid, l.file, scale)"))
        assertTrue(aliases.contains("holdFrame = true"))
        val build = body(vm, "private fun buildAliases(")
        assertTrue(build.contains("val celAl = playCelAliases(f, sceneIds)"))
        assertTrue(build.contains("OnionPlayback.HIDE"))
        // Кэш сцен Play принимает кадр, чей cel закрыт готовой текстурой Play.
        assertTrue(body(vm, "private fun celReadyForFrame(").contains("celPlayReady(rid, l.file)"))
    }

    @Test fun playWarmupAndAheadPreloadCelTextures() {
        // Разогрев Play ставит cel-текстуры диапазона в загрузку сразу, а упреждение Play берёт cel окном шире
        // базового (2 кадра короче декода 2048x1620): первый цикл больше не играет без покрас cel.
        val plan = body(vm, "private suspend fun planPlayCells(")
        assertTrue(plan.contains("PlaybackProxy.cellScale(playProxyMode, sizes, playCells.budgetBytes)"))
        assertTrue(plan.contains("ensurePlayCell(pid, m, file, playCells.key(rid, file, scale), holdFrame = false)"))
        assertTrue(body(vm, "private fun prefetchPlayCells(").contains("ensureCelPlayAhead(pid, f)"))
        assertTrue(body(vm, "private fun ensureCelPlayAhead(").contains("PLAY_CELL_AHEAD + 4"))
    }

    @Test fun celPanelExactThumbSurvivesPlay() {
        // Строгая миниатюра панели cel в Play/скраббе отдаёт уже декодированную точную версию; если её нет
        // (stat-ключ старше TTL 2 с), фоном заказывается именно она - плитка наполняется по frameThumbVersion.
        val exact = body(vm, "    fun celFileThumbExact(file: String): androidx.compose.ui.graphics.ImageBitmap? {")
        assertTrue(exact.contains("liveCellThumbs.get(path.absolutePath, revision)"))
        assertTrue(exact.contains("frameThumbs.getExact(path, false)"))
        assertTrue(exact.contains("frameThumbs.getExact(path, true)"))
    }

    @Test fun celSlotPlayKeysCoexistWithBaseCellKeys() {
        // Ключ текстуры Play cel-слоя - rid его слота (1.7e9+), ключ базового рисунка - id слоя: один и тот же
        // файл в базе и в cel не сталкивается, а бюджет у них общий (вытеснение - по LRU одной таблицы).
        val pc = PlayCellTextures(64L * 1024 * 1024)
        val base = pc.key(5, "cel_a.png", 1.0f)
        val cel = pc.key(1_700_001_285, "cel_a.png", 1.0f)   // CelRender.id(owner=5, layer=5)
        val eBase = pc.begin(base)
        val eCel = pc.begin(cel)
        assertTrue(eBase != null && eCel != null)
        assertTrue(eBase!!.texId != eCel!!.texId)
        pc.ready(base, 13_000_000L, "/proj/cel_a.png", 1L, 10L)
        pc.ready(cel, 13_000_000L, "/proj/cel_a.png", 1L, 10L)
        assertTrue(pc.isReady(base) && pc.isReady(cel))
        assertTrue(pc.usable(base) != null && pc.usable(cel) != null)
        // Общий бюджет: переполнение вытесняет самый давний, cel-запись не исключение.
        val small = PlayCellTextures(20L * 1024 * 1024)
        val b2 = small.key(5, "a.png", 1.0f)
        val c2 = small.key(1_700_001_285, "b.png", 1.0f)
        val eb = small.begin(b2)!!
        small.begin(c2)
        small.ready(b2, 13_000_000L, "/proj/a.png", 1L, 10L)
        val evicted = small.ready(c2, 13_000_000L, "/proj/b.png", 1L, 10L)
        assertTrue(eb.texId in evicted)
        assertTrue(small.isReady(c2) && !small.isReady(b2))
    }
}
