package com.vibetoon

import com.vibetoon.domain.perf.ScrubCoalescer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Раунд по устройству (Xiaomi Pad 7, 0.9.3): ручной скраб отставал от пальца и после отпускания ещё
 * «додумывал» кадры (живой цикл ждал барьер показа на каждом шаге - холодный декод 2048x1620 ~180 мс -
 * и settle доигрывал весь путь по vsync); при прокрутке иногда пропадал сам лайн (отброшенная поколением
 * подмена кадра не перезагружалась при возврате на тот же кадр); миниатюры строк правой панели пустели
 * при скраббе (замороженный снимок плитки сбрасывался сменой файла кадра); дальний призрак кальки
 * показывал только лайн (у призрака одна текстура базового файла - cel-покрас в неё не попадал).
 * Поведение очереди - здесь же чистыми тестами; остальное - проводка исходников.
 */
class ScrubLiveFollowRoundTest {
    private fun file(path: String): File = File(path).takeIf { it.exists() } ?: File("../$path").takeIf { it.exists() } ?: File("app/$path")
    private fun text(path: String) = file(path).readText()
    private val vm by lazy { text("src/main/java/com/vibetoon/ui/MainViewModel.kt") }

    private fun body(src: String, start: String, end: String = "\n    }\n"): String {
        val i = src.indexOf(start)
        assertTrue("нет: $start", i >= 0)
        val s = src.substring(i)
        return s.substring(0, s.indexOf(end).let { if (it < 0) s.length else it })
    }

    @Test fun pollLatestSkipsIntermediatesToNewestTarget() {
        val c = ScrubCoalescer()
        c.offer(5, currentFrame = 0)   // короткий путь 1..4 существует - pollLatest его не доигрывает
        assertEquals(5, c.pollLatest(currentFrame = 0))
        assertTrue(c.hasPending())     // цель снимается только применённым кадром
        c.markApplied(5, nowMs = 100)
        assertNull(c.pollLatest(currentFrame = 5))
        assertFalse(c.hasPending())
    }

    @Test fun pollLatestAtAppliedTargetClearsQueue() {
        val c = ScrubCoalescer()
        c.offer(3, currentFrame = 0)
        c.markApplied(3, nowMs = 50)
        assertNull(c.pollLatest(currentFrame = 3))
        assertFalse(c.hasPending())
    }

    @Test fun pollLatestFollowsNewestOfferWhileFingerMoves() {
        val c = ScrubCoalescer()
        c.offer(2, currentFrame = 0)
        assertEquals(2, c.pollLatest(currentFrame = 0))
        c.markApplied(2, nowMs = 10)
        c.offer(9, currentFrame = 2)
        assertEquals(9, c.pollLatest(currentFrame = 2))
        // Палец вернулся назад до применения 9: побеждает новейшее предложение, а не очередь шагов.
        c.offer(4, currentFrame = 2)
        assertEquals(4, c.pollLatest(currentFrame = 2))
        c.markApplied(4, nowMs = 20)
        assertFalse(c.hasPending())
    }

    @Test fun discardedBaseSwapReloadsSameFrameBack() {
        // Подмена, отброшенная поколением (в текстуре остался прежний файл), обязана перезагрузить актуальный
        // кадр и при возврате на ТОТ ЖЕ кадр: сверка хвоста сравнивает с landedFile (что реально в текстуре),
        // а не с недоставленным файлом попытки.
        val upd = body(vm, "private fun updateCells(")
        assertTrue(upd.contains("landedFile = actFile"))
        assertTrue(upd.contains("landedFile ?: cellShown[m.id]"))
        // При скраббе устаревшие заказы пропускаются ДО декода (loadScrub): очередь пула не забивается
        // промежуточными кадрами, а начавшийся декод доводится и ложится в текстуру в полёте.
        assertTrue(upd.contains("if (_scrubbing.value) cellCache.loadScrub(projects.fileOf(pid, actFile), loadGen) else cellCache.loadCurrent(projects.fileOf(pid, actFile), loadGen)"))
    }

    @Test fun onionGhostTextureCompositesCelRows() {
        // Текстура призрака - композит кадра: база + видимые cel-строки его кадра. Без этого дальние
        // призраки показывали только лайн базового рисунка (покрас жил только в cel-файлах).
        val comp = body(vm, "private fun ghostComposite(")
        assertTrue(comp.contains("CelTrackStack.effective(m.celLayers, cell)"))
        assertTrue(comp.contains("cellCache.loadScrub(projects.fileOf(pid, l.file), gen)"))
        assertTrue(comp.contains("base.copy(android.graphics.Bitmap.Config.ARGB_8888, true)"))
        val refresh = body(vm, "private fun refreshOnion()")
        assertTrue(refresh.split("ghostComposite(pid, g, d.bitmap)").size >= 3)   // обе полные ветви загрузки
    }

    @Test fun celPanelFrozenThumbKeyedByRowNotFrameFile() {
        // Замороженный на время скрабба снимок плитки строки жил под ключом файла кадра: протяжка по
        // таймлайну меняла файл каждый кадр - снимок сбрасывался в null, и покрас на миниатюрах строк
        // правой панели пропадал. Ключ - строка; обновление после settle прежним путём.
        val tab = text("src/main/java/com/vibetoon/ui/shell/CelLayersTab.kt")
        assertTrue(tab.contains("var frozen by remember(owner, row.id)"))
        assertFalse(tab.contains("remember(owner, start, row.file"))
        assertTrue(tab.contains("vm.celFileThumbExact(row.file)"))
    }
}
