package com.vibetoon

import com.vibetoon.domain.perf.DeviceTier
import com.vibetoon.domain.perf.FrameLru
import com.vibetoon.domain.perf.ScrubPreview
import com.vibetoon.domain.tutorial.CoachPortrait
import com.vibetoon.domain.ui.Glass
import com.vibetoon.domain.ui.GlassSurfacePolicy
import com.vibetoon.domain.ui.GlassSurfacePolicy.Auto
import com.vibetoon.domain.ui.GlassSurfacePolicy.Preset
import com.vibetoon.domain.ui.GlassSurfacePolicy.Reason
import com.vibetoon.domain.ui.PortraitPanels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 0.8.36: единый контракт стекла и его автоотключение (тепло, энергосбережение, слабый профиль, падение частоты кадров),
 * быстрый предпросмотр протяжки на 3K, общая LRU-таблица решений пинов (живой слой + «Отголоски»), нижнее окно в
 * портрете (хват высоты, тап по холсту не закрывает), пояснение уроков для телефона в портрете, валидность целей уроков.
 */
class Release0836Test {
    private fun src(path: String) = File("src/main/java/com/vibetoon/$path").readText()
    private val vm by lazy { src("ui/MainViewModel.kt") }

    // ---------------------------------------------------------------- профиль устройства

    @Test fun deviceTierFromMemoryAndCores() {
        assertEquals(DeviceTier.Tier.LOW, DeviceTier.of(3_000, 8, false))
        assertEquals(DeviceTier.Tier.LOW, DeviceTier.of(8_000, 8, true))
        assertEquals(DeviceTier.Tier.LOW, DeviceTier.of(8_000, 4, false))
        assertEquals(DeviceTier.Tier.MID, DeviceTier.of(6_000, 8, false))
        assertEquals(DeviceTier.Tier.HIGH, DeviceTier.of(12_000, 8, false))   // Xiaomi Pad 7: 8-12 ГБ, 8 ядер
        assertEquals(DeviceTier.Tier.MID, DeviceTier.of(0, 0, false))          // неизвестно - не «слабое»
        assertTrue(DeviceTier.largeScreen(3200, 2136))
        assertFalse(DeviceTier.largeScreen(2400, 1080))
        assertFalse(DeviceTier.largeScreen(-1, 5000))
    }

    // ---------------------------------------------------------------- стекло: контракт

    @Test fun panelAlphaFollowsPresetAndUserRadius() {
        assertEquals(Glass.GLASS_ALPHA, GlassSurfacePolicy.panelAlpha(Preset.DIALOG, 120, true), 0f)
        assertEquals(0.95f, GlassSurfacePolicy.panelAlpha(Preset.BOTTOM_INSPECTOR, Glass.MIN_RADIUS, true), 1e-4f)
        assertEquals(0.98f, GlassSurfacePolicy.panelAlpha(Preset.BOTTOM_INSPECTOR, Glass.MAX_RADIUS, true), 1e-4f)
        val mid = GlassSurfacePolicy.panelAlpha(Preset.FLOATING_PANEL, Glass.DEF_RADIUS, true)
        assertTrue(mid > 0.93f && mid < 0.98f)
        // сильнее размытие окон - плотнее (спокойнее) панели
        assertTrue(GlassSurfacePolicy.panelAlpha(Preset.FLOATING_PANEL, 100, true) > GlassSurfacePolicy.panelAlpha(Preset.FLOATING_PANEL, 20, true))
        for (p in Preset.values()) assertEquals(1f, GlassSurfacePolicy.panelAlpha(p, 48, false), 0f)   // выкл. - плотная тема
        // панели не прозрачнее окна-диалога: контраст onSurface не хуже проверенного в 0.8.35 (Release0835Test)
        for (p in Preset.values()) for (r in listOf(Glass.MIN_RADIUS, Glass.DEF_RADIUS, Glass.MAX_RADIUS))
            assertTrue(GlassSurfacePolicy.panelAlpha(p, r, true) >= Glass.GLASS_ALPHA)
        assertTrue(Glass.worstContrast(0xFF1B1B1F.toInt(), 0xFFFFFBFF.toInt(), 0.93f) >= 4.3f)
    }

    @Test fun activeRespectsUserAndAutoSettings() {
        assertTrue(GlassSurfacePolicy.active(true, true, false))
        assertFalse(GlassSurfacePolicy.active(true, true, true))
        assertTrue(GlassSurfacePolicy.active(true, false, true))     // автоотключение выключено пользователем
        assertFalse(GlassSurfacePolicy.active(false, false, false))
    }

    // ---------------------------------------------------------------- стекло: автоотключение

    @Test fun thermalTurnsGlassOffWithHysteresisAndHold() {
        val a = Auto(DeviceTier.Tier.HIGH)
        assertFalse(a.onSystem(2, false, 0))
        assertTrue(a.onSystem(3, false, 1_000))
        assertTrue(a.degraded); assertEquals(Reason.THERMAL, a.reason)
        // остывает до «умеренного» - всё ещё выключено (гистерезис)
        assertFalse(a.onSystem(2, false, 30_000)); assertTrue(a.degraded)
        // остыло, но ещё не прошло HOLD_MS с переключения? прошло - включается
        assertTrue(a.onSystem(1, false, 31_000)); assertFalse(a.degraded)
        // снова горячо сразу после включения - выключается сразу (выключение без задержки)
        assertTrue(a.onSystem(4, false, 32_000))
        // остыло через 5 с - ждёт HOLD_MS
        assertFalse(a.onSystem(0, false, 37_000)); assertTrue(a.degraded)
        assertTrue(a.onSystem(0, false, 32_000 + Auto.HOLD_MS))
    }

    @Test fun powerSaveAndLowTier() {
        val a = Auto(DeviceTier.Tier.MID)
        assertTrue(a.onSystem(0, true, 0)); assertEquals(Reason.POWER_SAVE, a.reason)
        val low = Auto(DeviceTier.Tier.LOW)
        assertTrue(low.onSystem(0, false, 0)); assertEquals(Reason.LOW_TIER, low.reason)
        assertFalse(low.onSystem(0, false, 100_000)); assertTrue(low.degraded)   // слабый профиль - постоянно
    }

    @Test fun slowFramesNeedSustainedAverageAndIgnorePauses() {
        val a = Auto(DeviceTier.Tier.HIGH)
        var t = 0L
        // короткий всплеск тяжёлых кадров (1 с) - не выключает
        repeat(60) { a.onFrame(40f, t); t += 16 }
        assertFalse(a.degraded)
        repeat(60) { a.onFrame(12f, t); t += 16 }
        assertFalse(a.degraded)
        // длинная пауза (кадр 2 с) в среднее не идёт
        assertFalse(a.onFrame(2_000f, t))
        // устойчиво медленно > 3 с - выключает
        var switched = false
        repeat(150) { if (a.onFrame(40f, t)) switched = true; t += 40 }
        assertTrue(switched); assertEquals(Reason.SLOW_FRAMES, a.reason)
        // плавно снова: включение только после среднего < FAST_MS и HOLD_MS
        repeat(200) { a.onFrame(10f, t); t += 16 }
        assertTrue(a.degraded)   // ещё не прошло 15 с
        repeat(1200) { a.onFrame(10f, t); t += 16 }
        assertFalse(a.degraded)
        assertFalse(a.onFrame(Float.NaN, t))
    }

    @Test fun noticeOncePerReasonPerSession() {
        val shown = HashSet<Reason>()
        assertTrue(GlassSurfacePolicy.noticeDue(true, true, Reason.THERMAL, true, true, shown))
        shown += Reason.THERMAL
        assertFalse(GlassSurfacePolicy.noticeDue(true, true, Reason.THERMAL, true, true, shown))
        assertTrue(GlassSurfacePolicy.noticeDue(true, true, Reason.POWER_SAVE, true, true, shown))
        assertFalse(GlassSurfacePolicy.noticeDue(false, true, Reason.POWER_SAVE, true, true, shown))   // не переход
        assertFalse(GlassSurfacePolicy.noticeDue(true, false, Reason.NONE, true, true, shown))          // включилось обратно
        assertFalse(GlassSurfacePolicy.noticeDue(true, true, Reason.SLOW_FRAMES, false, true, shown))   // автоотключение выкл.
        assertFalse(GlassSurfacePolicy.noticeDue(true, true, Reason.SLOW_FRAMES, true, false, shown))   // стекло и так выкл.
        for (r in Reason.values()) assertTrue(GlassSurfacePolicy.noticeText(r).contains("Настройках"))
    }

    @Test fun glassAutoIsWiredIntoWindowsPanelsAndSettings() {
        val dlg = src("ui/shell/AdaptiveDialog.kt")
        assertTrue(dlg.contains("GlassSurfacePolicy.active(st?.glassOn ?: true, st?.glassAuto ?: true, GlassRuntime.degraded)"))
        val theme = src("ui/theme/AppTheme.kt")
        assertTrue(theme.contains("var glassAuto by mutableStateOf(p.getBoolean(com.vibetoon.domain.ui.GlassSurfacePolicy.PREF_AUTO, true))"))
        assertTrue(theme.contains(".putBoolean(com.vibetoon.domain.ui.GlassSurfacePolicy.PREF_AUTO, glassAuto)"))
        val set = src("ui/shell/SettingsDialog.kt")
        assertTrue(set.contains("\"Glass Auto Off Under Load\" to \"Отключать стекло при нагрузке\""))
        assertTrue(set.contains("Switch(checked = st.glassAuto, enabled = st.glassOn"))
        val act = src("MainActivity.kt")
        assertTrue(act.contains("com.vibetoon.ui.shell.GlassAutoMonitor(this@MainActivity)"))
        assertTrue(act.contains("com.vibetoon.ui.shell.GlassNoticeBanner()"))
        val rt = src("ui/shell/GlassRuntime.kt")
        assertTrue(rt.contains("addOnFrameMetricsAvailableListener"))
        assertTrue(rt.contains("currentThermalStatus"))
        assertTrue(rt.contains("isPowerSaveMode"))
        // плавающая панель 2D-контроллера, «Рисование без панелей» и нижнее окно портрета - панели-стекло
        assertTrue(src("ui/ParamPadOverlay.kt").contains("glassPanelColor(com.vibetoon.domain.ui.GlassSurfacePolicy.Preset.FLOATING_PANEL)"))
        val clean = src("ui/shell/CleanDrawOverlay.kt")
        assertEquals(3, Regex("glassPanelColor\\(com\\.vibetoon\\.domain\\.ui\\.GlassSurfacePolicy\\.Preset\\.FLOATING_PANEL\\)").findAll(clean).count())
        assertTrue(src("ui/shell/EditorShell.kt").contains("glassPanelColor(com.vibetoon.domain.ui.GlassSurfacePolicy.Preset.BOTTOM_INSPECTOR)"))
    }

    // ---------------------------------------------------------------- протяжка на 3K

    @Test fun scrubPreviewScaleAndExportUntouched() {
        assertEquals(0.6f, ScrubPreview.scale(true, DeviceTier.Tier.HIGH, false), 0f)     // 3K-планшет
        assertEquals(1f, ScrubPreview.scale(false, DeviceTier.Tier.HIGH, false), 0f)      // телефон - как раньше
        assertEquals(0.6f, ScrubPreview.scale(false, DeviceTier.Tier.LOW, false), 0f)
        assertEquals(0.5f, ScrubPreview.scale(false, DeviceTier.Tier.HIGH, true), 0f)     // перегрев
        assertTrue(ScrubPreview.active(true, false, false, 0.6f))
        assertFalse(ScrubPreview.active(true, true, false, 0.6f))    // Play - свой масштаб
        assertFalse(ScrubPreview.active(true, false, true, 0.6f))    // рисование - всегда 100%
        assertFalse(ScrubPreview.active(true, false, false, 1f))
        assertEquals(0.5f, ScrubPreview.playStart(0.75f, true), 0f)
        assertEquals(0.75f, ScrubPreview.playStart(0.75f, false), 0f)
        // экспорт - никогда не уменьшается (нативное правило)
        val pol = File("src/main/cpp/render/PlaybackScalePolicy.h").readText()
        assertTrue(pol.contains("return playback && scale < kFullThreshold && scale >= kMinScale && !exportMode && screenFbo == 0u && !paintActive;"))
    }

    @Test fun scrubPreviewIsWiredAndEndsOnSettle() {
        assertTrue(vm.contains("if (frame != _frame.value) { scrubMoveAt = SystemClock.uptimeMillis(); beginScrubPreview() }"))
        assertTrue(vm.contains("endScrubPreview()   // 0.8.36: палец остановился - точный кадр в полном размере"))
        val end = vm.substring(vm.indexOf("private fun endScrubPreview()"))
        assertTrue(end.substring(0, 400).contains("RenderHost.view?.setPlaybackScale(1f)"))
        assertTrue(vm.contains("com.vibetoon.domain.perf.ScrubPreview.playStart(playAuto.scale, true)"))
    }

    // ---------------------------------------------------------------- решения пинов (ARAP): LRU

    @Test fun frameLruScrubBackAndForthHitsAfterFirstPass() {
        // 9 сеток с пинами, протяжка туда-обратно по 28 кадрам: со второго прохода - только попадания
        val lru = FrameLru<IntArray>(256)
        fun pass(frames: IntProgression) { for (f in frames) for (layer in 1..9) { if (lru.get(layer, f) == null) lru.put(layer, f, IntArray(1)) } }
        pass(0 until 28)
        val missFirst = lru.misses
        assertEquals(9L * 28, missFirst)
        pass(27 downTo 0); pass(0 until 28)
        assertEquals(missFirst, lru.misses)
        assertEquals(9L * 28 * 2, lru.hits)
    }

    @Test fun frameLruEvictsOldestNotEverything() {
        val lru = FrameLru<String>(3)
        lru.put(1, 0, "a"); lru.put(1, 1, "b"); lru.put(1, 2, "c")
        assertEquals("a", lru.get(1, 0))          // «a» теперь свежая
        lru.put(1, 3, "d")                        // вытесняется «b», а не вся таблица
        assertEquals(3, lru.size)
        assertNull(lru.get(1, 1))
        assertEquals("a", lru.get(1, 0))
        lru.put(2, 0, "x"); lru.dropLayer(1)
        assertEquals(1, lru.size); assertEquals("x", lru.get(2, 0))
        assertEquals(FrameLru.key(-1, -1), FrameLru.key(-1, -1))
        assertTrue(FrameLru.key(1, 2) != FrameLru.key(2, 1))
    }

    @Test fun arapSolutionsSharedBetweenLiveLayerAndEchoes() {
        assertTrue(vm.contains("private val echoArap = com.vibetoon.domain.perf.FrameLru<ArapMemo>(256)"))
        assertTrue(vm.contains("val again = echoArap.get(id, frame)?.takeIf { it.fits(m, pins, w, h, sx, sy, v0, poff) }"))
        assertTrue(vm.contains("echoArap.put(id, frame, arapMemo[id]!!)"))
        assertTrue(vm.contains("arapMemo.remove(id); echoArap.dropLayer(id)"))
        assertTrue(vm.contains("arapMemo.remove(t); echoArap.dropLayer(t)"))
        assertFalse(vm.contains("ECHO_ARAP_LIMIT"))   // больше нет очистки всей таблицы при переполнении
        // выбор слоя и курсор не входят в ключ кэша групп с эффектами (Отголоски/Размытие не пересчитываются от выбора)
        val r = File("src/main/cpp/render/Renderer.cpp").readText()
        val h = r.substring(r.indexOf("uint64_t Renderer::subtreeHash("), r.indexOf("uint64_t Renderer::groupKey("))
        for (w in listOf("selected", "cursor", "selection")) assertFalse(w, h.contains(w, ignoreCase = true))
    }

    // ---------------------------------------------------------------- нижнее окно в портрете

    @Test fun portraitSheetSnapsAndFlingCloses() {
        assertEquals(PortraitPanels.SHEET_HALF, PortraitPanels.sheetSettle(0.6f, 0f).fraction, 0f)
        assertEquals(PortraitPanels.SHEET_EXPANDED, PortraitPanels.sheetSettle(0.8f, 0f).fraction, 0f)
        assertEquals(PortraitPanels.SHEET_COLLAPSED, PortraitPanels.sheetSettle(0.35f, 0f).fraction, 0f)
        assertTrue(PortraitPanels.sheetSettle(0.6f, 2_000f).close)     // быстрый свайп вниз закрывает
        assertFalse(PortraitPanels.sheetSettle(0.6f, 500f).close)
        assertTrue(PortraitPanels.sheetSettle(0.2f, 0f).close)         // утянули ниже свёрнутой ступени
        assertEquals(PortraitPanels.SHEET_EXPANDED, PortraitPanels.sheetSettle(0.62f, -2_000f).fraction, 0f)
        // протяжка: палец вверх - выше окно; NaN не ломает
        assertTrue(PortraitPanels.sheetDrag(0.5f, -100f, 800f) > 0.5f)
        assertEquals(0.5f, PortraitPanels.sheetDrag(0.5f, Float.NaN, 800f), 0f)
        // отступ сверху: половина = 50 % высоты (0.8.40: было 62 %, таймлайн под окном остаётся видимым)
        assertEquals(800f - 800f * PortraitPanels.SHEET_HALF, PortraitPanels.sheetTopDp(800f, PortraitPanels.SHEET_HALF), 0.01f)
        assertTrue(PortraitPanels.sheetTopDp(800f, PortraitPanels.SHEET_EXPANDED) >= PortraitPanels.TOP_BAR_DP)
        assertTrue(PortraitPanels.sheetTopDp(800f, PortraitPanels.SHEET_COLLAPSED) > PortraitPanels.sheetTopDp(800f, PortraitPanels.SHEET_HALF))
        // Поднятый таймлайн (нижний inset 200dp): доля листа считается от доступной высоты 600dp -
        // свёрнутый лист остаётся НАД таймлайном, а не уезжает под него целиком. MIN_PANEL_DP=300 > 600*0.30,
        // поэтому панель = 300 и top = 600-300 = 300 (без inset было бы 800-300=500: низ листа ушёл бы под таймлайн).
        val topWithTimeline = PortraitPanels.sheetTopDp(800f, PortraitPanels.SHEET_COLLAPSED, 200f)
        assertEquals(300f, topWithTimeline, 0.01f)
        assertTrue("низ листа - ровно над таймлайном", topWithTimeline + 300f <= 800f - 200f + 0.01f)
        // Большой экран: доля работает без упора в минимум (avail=1800, panel=1800*0.5=900, top=900).
        assertEquals(900f, PortraitPanels.sheetTopDp(2000f, PortraitPanels.SHEET_HALF, 200f), 0.01f)
    }

    @Test fun canvasTapNoLongerClosesPortraitSheet() {
        val shell = src("ui/shell/EditorShell.kt")
        assertTrue(shell.contains("if (phone && rightOpen && !full && !layersCompact && !portraitSheet) Box("))
        assertTrue(shell.contains("SheetGrip(maxHdp, { sheetFrac }, { sheetFrac = it }"))
        assertTrue(shell.contains("PortraitPanels.sidePanelTopDp(maxHdp, portraitSheet)"))   // ландшафт - как раньше
    }

    // ---------------------------------------------------------------- уроки

    @Test fun portraitNoteOnlyForSideWordsOnPhonePortrait() {
        assertEquals(CoachPortrait.NOTE, CoachPortrait.noteFor("Кнопка на левой панели", true))
        assertEquals(CoachPortrait.NOTE, CoachPortrait.noteFor("вкладка «Свойства», правая панель", true))
        assertEquals(CoachPortrait.NOTE, CoachPortrait.noteFor("Инструменты слева", true))
        assertNull(CoachPortrait.noteFor("Кнопка на левой панели", false))
        assertNull(CoachPortrait.noteFor("Таймлайн внизу", true))
        val tut = src("ui/projects/TutorialsScreen.kt")
        // в уроках есть шаги про боковые панели - пояснение реально нужно
        assertTrue(Regex("(левая|правая) панель").findAll(tut).count() > 20)
        assertTrue(src("ui/shell/Coach.kt").contains("com.vibetoon.domain.tutorial.CoachPortrait.noteFor("))
    }

    @Test fun everyExplicitTutorialTargetIsRegisteredInTheUi() {
        val tut = src("ui/projects/TutorialsScreen.kt")
        val ids = Regex("coach\\s*=\\s*\"([^\"]+)\"").findAll(tut).map { it.groupValues[1] }.toSet()
        assertTrue(ids.size > 100)
        val ui = File("src/main/java/com/vibetoon").walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != "TutorialsScreen.kt" }
            .joinToString("\n") { it.readText() }
        val missing = ids.filter { "\"$it\"" !in ui }
        assertTrue("цели уроков без кнопки в интерфейсе: $missing", missing.isEmpty())
    }
}
