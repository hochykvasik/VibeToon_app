package com.vibetoon

import com.vibetoon.domain.project.Clip
import com.vibetoon.domain.project.PsdImportGuard
import com.vibetoon.domain.project.SymbolClip
import com.vibetoon.domain.project.SymbolMath
import com.vibetoon.domain.project.SymbolPlayback
import com.vibetoon.domain.project.TimeEase
import com.vibetoon.domain.project.TimeKey
import com.vibetoon.domain.render.ImageTextureSide
import com.vibetoon.domain.tutorial.CoachMenuTargets
import com.vibetoon.domain.tutorial.CoachWindows
import com.vibetoon.domain.ui.GlassSurfacePolicy
import com.vibetoon.domain.ui.GlassSurfacePolicy.Auto
import com.vibetoon.domain.ui.GlassSurfacePolicy.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 0.8.38: длина и разрезание экземпляров символов, уведомление и гистерезис стекла, одна кнопка PSD, подсветки уроков
 * 2D-контроллера и физики, текстуры картинок 2K без лишнего уменьшения.
 */
class Release0838Test {
    private fun src(path: String) = File("src/main/java/com/vibetoon/$path").readText()
    private val vm by lazy { src("ui/MainViewModel.kt") }
    private fun body(text: String, sig: String): String {
        val i = text.indexOf(sig)
        assertTrue("нет $sig", i >= 0)
        val e = text.indexOf("\n    }\n", i)
        return text.substring(i, if (e < 0) text.length else e)
    }

    // ---------------------------------------------------------------- 1. символы: длина при создании

    @Test fun symbolSpanIsSelectedClipsNotWholeProject() {
        // 5 форм рта: самая длинная 0..60 из проекта на 240 кадров - экземпляр 0..60, не 0..240
        val mouths = listOf(Clip(0, 48), Clip(0, 60), Clip(0, 24), Clip(10, 30), Clip(0, 36))
        assertEquals(Clip(0, 60), SymbolClip.span(mouths, 240))
        // разнесённые по времени - от раннего начала до позднего конца
        assertEquals(Clip(20, 130), SymbolClip.span(listOf(Clip(20, 50), Clip(100, 130)), 240))
        // весь проект - не записывается (значение по умолчанию), пустой выбор - тоже
        assertNull(SymbolClip.span(listOf(Clip(0, 240)), 240))
        assertNull(SymbolClip.span(emptyList(), 240))
        // цикл тянется до конца проекта
        assertEquals(Clip(30, 240), SymbolClip.span(listOf(Clip(30, 50, loop = true)), 240))
        // за краем проекта - в границах, не короче минимума
        val c = SymbolClip.span(listOf(Clip(239, 239)), 240)!!
        assertTrue(c.end - c.start >= Clip.MIN_LENGTH && c.end <= 240)
    }

    @Test fun createSymbolStoresInstanceClip() {
        val create = body(vm, "private fun createSymbolChecked(")
        assertTrue(create.contains("val selClips = sel.map { rowClip(it) }"))
        val gi = create.indexOf("groupSelected()"); val ci = create.indexOf("val selClips")
        assertTrue("плашки выбранных - до сборки группы", ci in 0 until gi)
        assertTrue(create.contains("SymbolClip.span(selClips, duration())?.let { storeClip(iid, it) }"))
        assertTrue(create.indexOf("media += MediaItem(iid, MediaKind.SYMBOL") < create.indexOf("storeClip(iid, it)"))
    }

    // ---------------------------------------------------------------- 1. символы: разрезание

    @Test fun splitKeysKeepTheFormOnEveryFrame() {
        val keys = listOf(TimeKey(0, 0, TimeEase.LINEAR), TimeKey(20, 10, TimeEase.HOLD), TimeKey(40, 3, TimeEase.LINEAR), TimeKey(60, 8, TimeEase.HOLD))
        for (cut in listOf(5, 20, 30, 40, 55, 70)) {
            val (left, right) = SymbolClip.splitKeys(keys, cut)
            for (f in 0 until cut) assertEquals("cut $cut f $f слева", SymbolMath.timeAt(keys, f), SymbolMath.timeAt(left, f))
            for (f in cut until 100) assertEquals("cut $cut f $f справа", SymbolMath.timeAt(keys, f), SymbolMath.timeAt(right, f))
        }
        val (l0, r0) = SymbolClip.splitKeys(emptyList(), 10)
        assertTrue(l0.isEmpty() && r0.isEmpty())
    }

    @Test fun splitPartsContinuePlayOnce() {
        val whole = Clip(10, 100)
        val (a, b) = SymbolClip.splitParts(whole, 40)
        assertEquals(Clip(10, 40), a)
        assertEquals(40, b.start); assertEquals(100, b.end); assertEquals(30, b.offset)
        assertEquals(whole.end - whole.start, (a.end - a.start) + (b.end - b.start))   // длина сохраняется
        val dur = 50
        for (g in 10 until 100) {
            val part = if (g < 40) a else b
            assertEquals("кадр $g", SymbolPlayback.localFrame(SymbolPlayback.ONCE, g, dur, 10, true),
                SymbolPlayback.localFrame(SymbolPlayback.ONCE, g, dur, SymbolClip.playStart(part), true))
        }
        // второй разрез правой части - тоже без перезапуска
        val (b1, b2) = SymbolClip.splitParts(b, 70)
        for (g in 40 until 100) {
            val part = if (g < 70) b1 else b2
            assertEquals(SymbolPlayback.localFrame(SymbolPlayback.ONCE, g, dur, 10, true),
                SymbolPlayback.localFrame(SymbolPlayback.ONCE, g, dur, SymbolClip.playStart(part), true))
        }
        assertEquals(0, SymbolClip.playStart(null))
        assertEquals(10, SymbolClip.playStart(whole))
    }

    @Test fun splitWiringForSymbols() {
        val split = body(vm, "fun splitSelected() {")
        assertTrue(split.contains("MediaKind.AUDIO, MediaKind.SYMBOL)"))
        assertTrue(split.contains("Разрезать можно картинки, видео, текст, аудио, символы и слои PSD"))
        val apply = body(vm, "private fun applySplit(")
        assertTrue(apply.contains("halves = com.vibetoon.domain.project.SymbolClip.splitParts(clipOf(id), cut)"))
        assertTrue(apply.contains("SymbolClip.splitKeys(item.timeKeys, cut)"))
        assertTrue(apply.contains("_clips.value = _clips.value + (id to halves.first) + (newId to halves.second)"))
        // ключи и плашки меняются после checkpoint("split") - один шаг Undo/Redo
        assertTrue(apply.indexOf("checkpoint(\"split\", force = true)") < apply.indexOf("SymbolClip.splitParts("))
        assertTrue(vm.contains("private fun symbolStart(instId: Int): Int = com.vibetoon.domain.project.SymbolClip.playStart(_clips.value[instId])"))
        assertTrue(vm.contains("mode, com.vibetoon.domain.project.SymbolClip.playStart(clipsCopy[si.id]), symMarks"))   // экспорт - то же правило
    }

    // ---------------------------------------------------------------- 2. стекло

    @Test fun glassNoticeOnTopWindowOnly() {
        assertTrue(GlassSurfacePolicy.noticeHere(0, -1))          // окон нет - редактор
        assertFalse(GlassSurfacePolicy.noticeHere(1, -1))         // окно открыто - не под ним
        assertTrue(GlassSurfacePolicy.noticeHere(2, 1))           // верхнее окно
        assertFalse(GlassSurfacePolicy.noticeHere(2, 0))
        assertTrue(src("ui/shell/AdaptiveDialog.kt").contains("GlassNoticeHost()"))
        assertTrue(src("ui/inspector/EffectLibrary.kt").contains("GlassNoticeHost()"))
        assertTrue(src("ui/PadPhysicsDialog.kt").contains("AdaptiveDialog("))
        assertTrue(src("ui/timeline/CurveEditor.kt").contains("AdaptiveDialog("))
        assertTrue(src("ui/shell/SettingsDialog.kt").contains("AdaptiveDialog("))
    }

    private fun slowUntilOff(a: Auto, t0: Long): Long {
        var t = t0
        var n = 0
        while (!a.degraded && n < 2_000) { a.onFrame(40f, t, true); t += 40; n++ }
        assertTrue(a.degraded)
        return t
    }

    private fun calmFor(a: Auto, t0: Long, ms: Long): Long {
        var t = t0
        while (t - t0 < ms) { a.onFrame(10f, t, true); t += 16 }
        return t
    }

    @Test fun glassHoldGrowsThenSticks() {
        assertEquals(Auto.HOLD_MS, Auto.holdFor(Reason.SLOW_FRAMES, 1))
        assertEquals(Auto.HOLD_MS * 2, Auto.holdFor(Reason.SLOW_FRAMES, 2))
        assertEquals(Auto.HOLD_MS, Auto.holdFor(Reason.THERMAL, 5))
        val a = Auto(com.vibetoon.domain.perf.DeviceTier.Tier.HIGH)
        var t = slowUntilOff(a, 0L)
        assertEquals(1, a.slowOffs)
        t = calmFor(a, t, Auto.HOLD_MS + 2_000)
        assertFalse(a.degraded)
        t = slowUntilOff(a, t)
        assertEquals(2, a.slowOffs)
        t = calmFor(a, t, Auto.HOLD_MS + 2_000)
        assertTrue("второй раз удержание вдвое дольше", a.degraded)
        t = calmFor(a, t, Auto.HOLD_MS)
        assertFalse(a.degraded)
        t = slowUntilOff(a, t)
        assertEquals(Auto.SLOW_STICKY, a.slowOffs)
        calmFor(a, t, Auto.HOLD_MS * 8)
        assertTrue("с третьего раза - до конца сессии", a.degraded)
    }

    @Test fun glassIgnoresSpikesAndOpeningAnimation() {
        val a = Auto(com.vibetoon.domain.perf.DeviceTier.Tier.HIGH)
        var t = 0L
        // 120 Гц, каждый 10-й кадр - 200 мс (сборка мусора): среднее с обрезкой всплесков ниже порога
        repeat(1_200) { i -> a.onFrame(if (i % 10 == 0) 200f else 8f, t, true); t += 12 }
        assertFalse(a.degraded)
        assertTrue(a.averageFrameMs < Auto.SLOW_MS)
        // окно с размытием только что открылось: секунда тяжёлой анимации открытия не идёт в среднее
        val b = Auto(com.vibetoon.domain.perf.DeviceTier.Tier.HIGH)
        t = 0L
        repeat(100) { b.onFrame(10f, t, false); t += 16 }
        repeat(60) { b.onFrame(90f, t, true); t += 16 }   // < WARMUP_MS
        assertEquals(0f, b.averageFrameMs, 0.001f)
        assertTrue(Auto.SLOW_FOR_MS >= 4_000L && Auto.EMA_K <= 1f / 60f && Auto.WARMUP_MS >= 1_000L)
    }

    // ---------------------------------------------------------------- 3. PSD

    @Test fun onePsdButtonAndTestPsdBetaOnly() {
        val shell = src("ui/shell/EditorShell.kt")
        assertFalse("«PSD-файл» (замена) убран из меню", shell.contains("Text(\"PSD-файл\")"))
        assertTrue(shell.contains("CoachMenuTargets.testPsdVisible("))
        assertTrue(shell.contains("badge = \"β\""))
        assertTrue(CoachMenuTargets.testPsdVisible(true, null))
        assertTrue(CoachMenuTargets.testPsdVisible(false, "Тестовый PSD"))   // урок
        assertFalse(CoachMenuTargets.testPsdVisible(false, null))
        assertTrue(src("ui/MainScreen.kt").contains("openPsdInsert"))
    }

    @Test fun psdGuardBlocksDirectReplace() {
        assertEquals(PsdImportGuard.Action.REPLACE, PsdImportGuard.action(false, 0, 0, 0))
        assertEquals(PsdImportGuard.Action.INSERT, PsdImportGuard.action(true, 0, 0, 0))
        assertEquals(PsdImportGuard.Action.INSERT, PsdImportGuard.action(false, 1, 0, 0))
        assertEquals(PsdImportGuard.Action.INSERT, PsdImportGuard.action(false, 0, 3, 0))
        assertEquals(PsdImportGuard.Action.INSERT, PsdImportGuard.action(false, 0, 0, 1))
        // прямой вызов loadPsd(keepState = false) в непустом проекте - отказ до перезаписи файла и очистки истории
        val load = body(vm, "private fun loadPsd(")
        val guard = load.indexOf("if (!keepState && !psdReplaceAllowed())")
        assertTrue(guard > 0 && guard < load.indexOf("viewModelScope.launch"))
    }

    @Test fun imageTexturesUpToCanvasSide() {
        // GPU с 4096+: картинка 2K не уменьшается на холсте 2560
        assertEquals(2560, ImageTextureSide.forImage(16384, false, 2560, 1440))
        assertEquals(2048, ImageTextureSide.forImage(16384, false, 1920, 1080))   // меньше холста не нужно
        assertEquals(4096, ImageTextureSide.forImage(16384, false, 7680, 4320))
        // слабое устройство или предел ещё неизвестен - как раньше
        assertEquals(2048, ImageTextureSide.forImage(16384, true, 2560, 1440))
        assertEquals(2048, ImageTextureSide.forImage(0, false, 2560, 1440))
        assertEquals(2048, ImageTextureSide.forImage(2048, false, 2560, 1440))
        assertTrue(vm.contains("importer.decodeImage(dest, imageTextureSide())"))
        assertTrue(src("data/MediaImporter.kt").contains("fun decodeImage(file: File, maxSide: Int = MAX_SIDE): DecodedMedia"))
    }

    // ---------------------------------------------------------------- 6. уроки

    @Test fun physicsLessonTargetsDrawInTheirWindow() {
        assertTrue(CoachWindows.inDialogWindow("phys:add"))
        assertTrue(CoachWindows.inDialogWindow("studio:save"))
        assertFalse(CoachWindows.inDialogWindow("pad:menu"))
        assertFalse(CoachWindows.inDialogWindow("curve:graph"))   // у окна графика своя проверка
        assertTrue(CoachWindows.inPhysWindow("phys:seg") && !CoachWindows.inPhysWindow("studio:save"))
        assertTrue(src("ui/shell/Coach.kt").contains("if (com.vibetoon.domain.tutorial.CoachWindows.inPhysWindow(id)) return dialog &&"))
        assertTrue(CoachWindows.needsPhysWindow(listOf("pad:physics", "phys:add")))
        assertTrue(CoachWindows.needsPadWindow(listOf("pad:menu")))
        assertFalse(CoachWindows.needsPadWindow(listOf("pad:open")))
        assertTrue(CoachWindows.needsPadBody(listOf("pad:area", "pad:addkey")))
        assertFalse(CoachWindows.needsPadBody(listOf("pad:menu")))
        assertEquals(com.vibetoon.domain.anim.PhysIo.TAB_BREATH, CoachWindows.physTabFor(listOf("phys:breath")))
        assertEquals(com.vibetoon.domain.anim.PhysIo.TAB_IN, CoachWindows.physTabFor(listOf("phys:in")))
        assertNull(CoachWindows.physTabFor(listOf("phys:play")))
        assertTrue(CoachMenuTargets.inPopup("pad:physics"))
        assertTrue(src("ui/PadPhysicsDialog.kt").contains("CoachWindows.physTabFor(coachTargets)"))
        val main = src("ui/MainScreen.kt")
        assertTrue(main.contains("CoachWindows.needsPadWindow(padCoach)"))
        assertTrue(main.contains("vm.setPadPhysOpen(true); physByCoach = vm.padPhysOpen.value"))
    }

    @Test fun cameraStepMenuItemsAllHighlighted() {
        assertTrue(CoachMenuTargets.inActionsMenu("Границы кадра"))
        assertTrue(CoachMenuTargets.inActionsMenu("Затемнение за камерой"))
        assertTrue(src("ui/shell/EditorShell.kt").contains("val lit = highlight || Coach.session?.steps?.getOrNull(Coach.index)?.targets?.contains(label) == true"))
    }

    @Test fun lessonTargetsAreRegistered() {
        val tut = src("ui/projects/TutorialsScreen.kt")
        val ids = Regex("coach = \"([^\"]+)\"").findAll(tut).map { it.groupValues[1] }.toSet()
        val all = File("src/main/java/com/vibetoon").walkTopDown().filter { it.isFile && it.name.endsWith(".kt") && it.name != "TutorialsScreen.kt" }
            .joinToString("\n") { it.readText() }
        for (id in ids) assertTrue("цель урока $id не зарегистрирована", all.contains("\"$id\""))
    }

    // ---------------------------------------------------------------- 5. переводы

    @Test fun newStringsTranslated() {
        for (lang in listOf("en", "zh-rCN", "ja")) {
            val xml = File("src/main/res/values-$lang/strings.xml").readText()
            assertTrue(lang, xml.contains("PSD") && xml.length > 1000)
        }
        val en = File("src/main/res/values-en/strings.xml").readText()
        assertTrue(en.contains("You can split images, video, text, audio, symbols and PSD layers"))
        assertFalse(en.contains("eyedropper", ignoreCase = true))
    }
}
