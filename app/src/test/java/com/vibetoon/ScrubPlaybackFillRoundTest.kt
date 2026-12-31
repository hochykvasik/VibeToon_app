package com.vibetoon

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Раунд по устройству (Xiaomi Pad 7): быстрый скраб 1↔6 показывал только концы жеста, калька отставала,
 * Fill на новом cel-слое навсегда отвечал «слой ещё не загружен», подсказка уходила под хват таймлайна.
 * Проводка - текстом исходников; поведение очереди - ScrubCoalescerTest.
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

    @Test fun settleAndReleaseDrainEveryIntermediateFrame() {
        // Отпускание/остановка пальца: короткий путь проходится каждым кадром, а не прыжком к цели.
        val drain = body(vm, "private fun drainScrubPath()")
        assertTrue(drain.contains("scrubVisual.pollNext(_frame.value)"))
        assertTrue(drain.contains("applyScrubFrame(next)"))
        val settle = body(vm, "private fun scheduleScrubSettle()")
        assertTrue(settle.contains("drainScrubPath()"))
        assertFalse(settle.contains("takePending"))
        val stop = body(vm, "fun stopScrubPreview()")
        assertTrue(stop.contains("drainScrubPath()"))
        assertFalse(stop.contains("takePending"))
    }

    @Test fun scrubStepsDoNotBlockOnColdDecodes() {
        // Промежуточные кадры протяжки не ждут холодных декодов по полному таймауту барьера показа.
        val timeout = body(vm, "private fun presentTimeoutNanos()")
        assertTrue(timeout.contains("_scrubbing.value -> 32_000_000L"))
        assertTrue(timeout.contains("160_000_000L"))
    }

    @Test fun fillWaitsForSlotBeforeFlushAndToleratesForeignDirtySlot() {
        val fill = body(vm, "private fun fillAt(")
        // Ожидание загрузки целевого слота - ДО flush: иначе грязный неактуальный cel-слот хоронит заливку
        // TRANSIENT-отказом раньше любого ожидания, и слот так и не загружается (вечный «не загружен»).
        assertTrue("сброс бюджета загрузки до flush",
            fill.indexOf("celLoadAttempts.keys.removeAll") in 0 until fill.indexOf("if (!flushPaintWithRetry())"))
        assertTrue("ожидание слота до flush",
            fill.indexOf("celRenderFiles[id] != targetFile") in 0 until fill.indexOf("if (!flushPaintWithRetry())"))
        // Flush по-прежнему обязателен для целевого слоя, но грязный слот другого кадра заливку не хоронит.
        assertTrue(fill.contains("if (!flushPaintWithRetry())"))
        assertTrue(fill.contains("id in pendingPaint"))
        assertTrue(fill.contains("(ref != null && ref in pendingPaint)"))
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
