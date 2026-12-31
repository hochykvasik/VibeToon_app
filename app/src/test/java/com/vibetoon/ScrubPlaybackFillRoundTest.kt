package com.vibetoon

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Раунд по устройству (Xiaomi Pad 7): быстрый скраб 1↔6 показывал только концы жеста, калька отставала,
 * Fill на новом cel-слое навсегда отвечал «слой ещё не загружен», подсказка уходила под хват таймлайна.
 * Второй заход по устройству: середина пути стала видна, но 2/4/5 мелькали, покрас пропадал на холсте
 * при ведении пальца, Fill по новому Layer 1 по-прежнему отказывал. Проводка - текстом исходников;
 * поведение очереди - ScrubCoalescerTest.
 */
class ScrubPlaybackFillRoundTest {
    private fun file(path: String): File = File(path).takeIf { it.exists() } ?: File("../$path").takeIf { it.exists() } ?: File("app/$path")
    private fun text(path: String) = file(path).readText()
    private val vm by lazy { text("src/main/java/com/vibetoon/ui/MainViewModel.kt") }

    private fun body(src: String, start: String, end: String = "\n    }\n"): String {
        val i = src.indexOf(start)
        assertTrue("нет: $start", i >= 0)
        val s = src.substring(i)
        return s.substring(0, s.indexOf(end).let { if (it < 0) s.length else it })
    }

    @Test fun settleJumpsToLatestTargetWithoutReplay() {
        // Отпускание/остановка пальца: промежуточные кадры НЕ доигрываются по одному на vsync - один прыжок
        // к новейшей цели жеста с однократным ожиданием показа (барьер + следующий vsync). До этого settle
        // «додумывал» уже отпущенные кадры секундами после отпускания пальца (устройство, 0.9.3).
        val drain = body(vm, "private suspend fun drainScrubPath()")
        assertTrue(drain.contains("scrubVisual.pollLatest(_frame.value)"))
        assertTrue(drain.contains("applyScrubFrame(target)"))
        assertTrue(drain.contains("awaitFenceSettled()"))
        assertTrue(drain.contains("awaitNextFrame()"))
        assertFalse(drain.contains("pollNext"))
        val settle = body(vm, "private fun scheduleScrubSettle()")
        assertTrue(settle.contains("drainScrubPath()"))
        assertTrue(settle.contains("finishScrubSettle("))
        assertFalse(settle.contains("takePending"))
        val stop = body(vm, "fun stopScrubPreview()")
        assertTrue(stop.contains("drainScrubPath()"))
        assertFalse(stop.contains("takePending"))
        val finish = body(vm, "private fun finishScrubSettle(")
        assertTrue(finish.contains("_scrubbing.value = false"))
        assertTrue(finish.contains("pushScene()"))
    }

    @Test fun scrubLiveLoopFollowsFingerNewestFirst() {
        // Кадр из события касания синхронно не применяется: только догонялка. Живой цикл берёт новейшую цель
        // и НЕ ждёт барьер показа на шаге (холодный декод держал скраб позади пальца); темп - один шаг на vsync.
        val scrub = body(vm, "fun scrubTo(")
        assertTrue(scrub.contains("scrubVisual.offer(target, _frame.value)"))
        assertFalse(scrub.contains("applyScrubFrame(next)"))
        assertTrue(scrub.contains("scheduleScrubVisual()"))
        val drag = body(vm, "private fun scheduleScrubVisual()")
        assertTrue(drag.contains("awaitNextFrame()"))
        assertTrue(drag.contains("scrubVisual.pollLatest(_frame.value)"))
        assertFalse(drag.contains("awaitFenceSettled()"))
        assertFalse(drag.contains("pollNext"))
        // Барьер показа на шагах протяжки не урезается: GL придерживает сцену до готовности текстур кадра.
        val timeout = body(vm, "private fun presentTimeoutNanos()")
        assertTrue(timeout.contains("160_000_000L"))
        assertFalse(timeout.contains("32_000_000L"))
    }

    @Test fun scrubSceneCacheOnlyStoresCelReadyScenes() {
        // Сцена, собранная до загрузки cel-слотов кадра, в кэш Play/скрабба не кладётся: иначе покрас
        // «пропадал» на повторном заходе на кадр до тапа по миниатюре.
        val push = body(vm, "private fun pushScene()")
        assertTrue(push.contains("celReadyForFrame(_frame.value)) playScenes.put"))
    }

    @Test fun fillWaitsForSlotBeforeFlushAndToleratesForeignDirtySlot() {
        val fill = body(vm, "private fun fillAt(")
        // Ожидание загрузки целевого слота - ДО flush: иначе грязный неактуальный cel-слот хоронит заливку
        // TRANSIENT-отказом раньше любого ожидания, и слот так и не загружается (вечный «не загружен»).
        assertTrue("сброс бюджета загрузки до flush",
            fill.indexOf("celLoadAttempts.keys.removeAll") in 0 until fill.indexOf("if (!flushPaintWithRetry())"))
        assertTrue("ожидание слота до flush",
            fill.indexOf("celRenderFiles[id] != targetFile") in 0 until fill.indexOf("if (!flushPaintWithRetry())"))
        // Flush по-прежнему обязателен для целевого слоя, но грязный слот другого кадра заливку не хоронит,
        // а разовый отказ flush по целевому слою повторяется с доводкой вместо немедленного отказа.
        assertTrue(fill.contains("if (!flushPaintWithRetry())"))
        assertTrue(fill.contains("id in pendingPaint"))
        assertTrue(fill.contains("(ref != null && ref in pendingPaint)"))
        assertTrue(fill.contains("flushWaitedMs"))
        // Подмена рисунка владельца cel-цели заливку не блокирует жёстким отказом.
        assertTrue(fill.contains("celFiles[id] == null && fillOwnerId in cellBusy"))
        // Слот только в реестре VM без GL-текстуры: принудительная перегрузка и повторное чтение.
        assertTrue(fill.contains("celRenderFiles.remove(id)"))
    }

    @Test fun generationDiscardedCelDecodesDoNotBurnRetryBudget() {
        // Декод, отброшенный сменой поколения во время скрабба, - не отказ файла: бюджет автоперезапуска цел.
        val load = body(vm, "private fun loadCelLayer(")
        assertTrue(load.contains("var superseded = false"))
        assertTrue(load.contains("superseded = true"))
        assertTrue(load.contains("else if (!superseded)"))
    }

    @Test fun statusLineStaysAboveTimelineGrip() {
        // Плашка состояния - выше полосы хвата таймлайна (18dp, рисуется последним поверх низа холста).
        val shell = text("src/main/java/com/vibetoon/ui/shell/EditorShell.kt")
        assertTrue(shell.contains("val statusBottom = maxOf("))
        assertTrue(shell.contains("EditorLayout.TIMELINE_GRIP_DP + 6f"))
    }

    @Test fun exportStillComposesCelLayersPerFrame() {
        // Экспорт кадров по-прежнему собирает cel-слои (включая общие) по файлам активного кадра:
        // доводка скрабба/Fill путь экспорта не затрагивает.
        assertTrue(vm.contains("CelTrackStack.effective(cm.celLayers, act)"))
        assertTrue(vm.contains("CelRender.Copy(rid, cm.id, l, CelStack.belowBase(act, l.id))"))
        assertTrue(vm.contains("FrameMath.active(cm.cells, pf)"))
    }
}
