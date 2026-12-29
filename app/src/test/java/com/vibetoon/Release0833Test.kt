package com.vibetoon

import com.vibetoon.domain.anim.PadAxis
import com.vibetoon.domain.anim.PadDrive
import com.vibetoon.domain.anim.PadEase
import com.vibetoon.domain.anim.PadKey
import com.vibetoon.domain.anim.ParamPad
import com.vibetoon.domain.anim.PhysEval
import com.vibetoon.domain.anim.PhysGroup
import com.vibetoon.domain.anim.PhysMath
import com.vibetoon.domain.anim.PhysOut
import com.vibetoon.domain.anim.PhysSeg
import com.vibetoon.domain.element.ElementInsert
import com.vibetoon.domain.element.ElementInsertPerf
import com.vibetoon.domain.element.ElementThumbs
import com.vibetoon.domain.input.EditorInputPolicy
import com.vibetoon.domain.input.LongPressPicker
import com.vibetoon.domain.input.TransformTouch
import com.vibetoon.domain.paint.BrushCatalog
import com.vibetoon.domain.paint.BrushLibrary
import com.vibetoon.domain.paint.BrushPresets
import com.vibetoon.domain.project.MEDIA_ID_BASE
import com.vibetoon.domain.project.MediaItem
import com.vibetoon.domain.project.MediaKind
import com.vibetoon.domain.project.ProjectData
import com.vibetoon.domain.project.ProjectMeta
import com.vibetoon.domain.raster.SelectionFrameGuard
import com.vibetoon.domain.ui.ArmedAction
import com.vibetoon.domain.ui.BatterySlider
import com.vibetoon.domain.ui.FloatPanel
import com.vibetoon.domain.ui.Glass
import com.vibetoon.domain.ui.PortraitPanels
import com.vibetoon.domain.ui.QuickReset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 0.8.33: вставка .vtelem без «Пропущено слоёв», физика на LINEAR-ключах, пипетка и рамка выделения пером и пальцем,
 * покадровые слои (тап по лесенке, рамка после перелистывания, удаление кадра), быстрый сброс, портретная раскладка,
 * окно «Слои», стекло, каталог кистей, ползунки-батарейки, миниатюры элементов, подсказки уроков.
 */
class Release0833Test {
    private fun src(path: String) = File("src/main/java/com/vibetoon/$path").readText()
    private fun body(s: String, start: String): String {
        val i = s.indexOf(start); assertTrue(start, i >= 0)
        val t = s.substring(i)
        return t.substring(0, t.indexOf("\n}\n").let { if (it < 0) t.length else it })
    }
    private fun member(s: String, start: String): String {
        val i = s.indexOf(start); assertTrue(start, i >= 0)
        val t = s.substring(i)
        return t.substring(0, t.indexOf("\n    }\n").let { if (it < 0) t.length else it })
    }

    // ---------------------------------------------------------------- 1. элемент: «Пропущено» - только настоящие потери

    private fun element(): ProjectData {
        val media = listOf(
            MediaItem(100_000, MediaKind.GROUP, "Персонаж", ""),
            MediaItem(100_001, MediaKind.IMAGE, "Глаз", "assets/eye.png", 20, 10, 40f, 30f, 20f, 10f),
            MediaItem(100_002, MediaKind.IMAGE, "Рот", "assets/mouth.png", 20, 8, 40f, 50f, 20f, 8f),
            MediaItem(100_003, MediaKind.CAMERA, "Камера", "")
        )
        return ProjectData(
            ProjectMeta("e", "Персонаж", 400, 400), media = media,
            regroup = listOf(100_001 to 100_000, 100_002 to 100_000),
            stackOrder = mapOf(-1 to listOf(100_000, 100_003), 100_000 to listOf(100_002, 100_001))
        )
    }

    private fun target() = ProjectData(ProjectMeta("dst", "Сцена", 400, 400, durationFrames = 120),
        media = listOf(MediaItem(100_000, MediaKind.IMAGE, "Фон", "assets/bg.png", 10, 10, 0f, 0f, 10f, 10f)),
        stackOrder = mapOf(-1 to listOf(100_000)))

    @Test
    fun insertWithCameraReportsNoSkippedLayersAndKeepsTree() {
        val plan = ElementInsert.plan(element(), null, ElementInsert.Target(target(), 100_001, emptySet()), "Персонаж")
        assertEquals("камера и служебное - не «Пропущено»", 0, plan.skipped)
        assertTrue(plan.skippedNames.isEmpty())
        val f = plan.fragment
        val g = plan.idMap[100_000]; assertNotNull(g)
        val parent = f.regroup.toMap()
        assertEquals(g, parent[plan.idMap.getValue(100_001)])
        assertEquals(g, parent[plan.idMap.getValue(100_002)])
        assertEquals(listOf(plan.idMap.getValue(100_002), plan.idMap.getValue(100_001)), f.stackOrder[g])
        assertTrue(f.media.all { it.id >= MEDIA_ID_BASE })
    }

    @Test
    fun emptyProjectInsertAlsoHasNoSkipped() {
        val empty = ProjectData(ProjectMeta("dst", "Пусто", 400, 400))
        val plan = ElementInsert.plan(element(), null, ElementInsert.Target(empty, MEDIA_ID_BASE, emptySet()), "Персонаж")
        assertEquals(0, plan.skipped)
        assertTrue(plan.notDrawn >= 0)
    }

    @Test
    fun insertWorkersAndParallelUploadRules() {
        assertEquals(1, ElementInsertPerf.workers(1))
        assertEquals(1, ElementInsertPerf.workers(2))
        assertEquals(3, ElementInsertPerf.workers(8))
        assertTrue(ElementInsertPerf.parallelUpload(MediaItem(100_001, MediaKind.IMAGE, "a", "assets/a.png")))
        assertFalse(ElementInsertPerf.parallelUpload(MediaItem(100_002, MediaKind.GROUP, "g", "")))
        assertFalse(ElementInsertPerf.parallelUpload(MediaItem(100_003, MediaKind.CAMERA, "c", "")))
        assertFalse("без файла - не параллельно", ElementInsertPerf.parallelUpload(MediaItem(100_004, MediaKind.IMAGE, "e", "")))
        val vm = src("ui/MainViewModel.kt")
        val ins = member(vm, "    fun insertElement(")
        assertTrue(ins.contains("ElementInsertPerf.workers("))
        assertTrue(ins.contains("ElementInsertPerf.parallelUpload(it)"))
        // 0.8.31: одна точка Undo, откат при сбое
        assertTrue(ins.contains("checkpoint(\"add\", force = true)"))
        assertTrue(ins.indexOf("checkpoint(\"add\", force = true)") < ins.indexOf("restore(Snapshot("))
        assertTrue(ins.contains("if (!inserted)"))
    }

    // ---------------------------------------------------------------- 2. физика: ровно через LINEAR-ключи

    private fun secondDiff(ease: Int): Float {
        val keys = listOf(0 to 0f, 12 to 0.5f, 24 to 1f, 36 to 0.5f, 48 to 0f).map { PadKey(it.first, it.second, ease) }
        val a = ParamPad(1, "head", emptyList(), PadAxis("X", 2, emptyList(), 0.5f, keys), PadAxis("Y", 2, emptyList(), 0.5f))
        val b = ParamPad(2, "hair", emptyList(), PadAxis("X", 2, emptyList(), 0.5f), PadAxis("Y", 0))
        val g = PhysGroup(1, "g", 1, listOf(PhysSeg()), listOf(PhysOut(2, 0, 0)))
        val ev = PhysEval(); ev.loopFrames = 60
        val d = PadDrive(); val out = FloatArray(60)
        for (f in 0 until 60) { ev.drive(listOf(a, b), listOf(g), 24, f, d); out[f] = d.u(b, f.toFloat()) }
        return (2 until 60).maxOf { kotlin.math.abs(out[it] - 2 * out[it - 1] + out[it - 2]) }
    }

    @Test
    fun linearKeysDoNotJerkTheChain() {
        assertEquals(0.125f, PhysMath.KEY_SMOOTH_SEC, 1e-6f)
        val lin = secondDiff(PadEase.LINEAR)
        // до 0.8.33 на изломе ключа было 0.029 (рывок «пружины»); плавные ключи - около 0.008
        assertTrue("рывок на ключе: $lin", lin < 0.015f)
        assertTrue(secondDiff(PadEase.SMOOTH) < 0.015f)
    }

    // ---------------------------------------------------------------- 3. перо и палец

    @Test
    fun longPressEyedropperIsFingerOnlyByDefault() {
        assertTrue(LongPressPicker.pointerAllows(isPen = false, stylusAllowed = false))
        assertFalse("перо при рисовании не берёт цвет", LongPressPicker.pointerAllows(isPen = true, stylusAllowed = false))
        assertTrue(LongPressPicker.pointerAllows(isPen = true, stylusAllowed = true))
        val theme = src("ui/theme/AppTheme.kt")
        assertTrue(theme.contains("p.getBoolean(\"long_press_picker_stylus\", false)"))
        assertTrue(theme.contains(".putBoolean(\"long_press_picker_stylus\", longPressPickerStylus)"))
        assertTrue(src("ui/MainScreen.kt").contains("LongPressPicker.pointerAllows(down.isPen(), gs?.longPressPickerStylus == true)"))
        assertTrue(src("ui/shell/SettingsDialog.kt").contains("enabled = st.longPressPicker"))
    }

    @Test
    fun fingerCanAdjustSelectionFrameAfterPen() {
        assertFalse("палец на рамке после пера проходит", TransformTouch.fingerBlocked(false, true, false, true))
        assertTrue("палец мимо рамки после пера гасится", TransformTouch.fingerBlocked(false, true, false, false))
        assertTrue("ладонь - всегда", TransformTouch.fingerBlocked(true, false, false, true))
        assertTrue(TransformTouch.fingerBlocked(false, false, true, true))
        assertFalse(TransformTouch.fingerBlocked(false, false, false, false))
        val vm = src("ui/MainViewModel.kt")
        val grab = member(vm, "    fun selectionGrabAt(")
        assertTrue(grab.contains("RasterTool.SELECT"))
        assertTrue(grab.contains("rotateKnobHit("))
        assertTrue(grab.contains("SelectionAutoFrame.outsideDistance("))
    }

    // ---------------------------------------------------------------- 4. покадровые слои

    @Test
    fun selectionFrameFollowsTheVisibleDrawing() {
        assertTrue(SelectionFrameGuard.dropOnFrameChange(true, "assets/f1.png", "assets/f9.png"))
        assertFalse(SelectionFrameGuard.dropOnFrameChange(true, "assets/f1.png", "assets/f1.png"))
        assertFalse(SelectionFrameGuard.dropOnFrameChange(false, "a", "b"))
        assertEquals(SelectionFrameGuard.Grab.OK, SelectionFrameGuard.grab(false, null, null, true))
        assertEquals(SelectionFrameGuard.Grab.EMPTY_FRAME, SelectionFrameGuard.grab(true, null, "assets/f9.png", false))
        // после перелистывания последний → первый текстура ещё показывает последний рисунок - выделение ждёт
        assertEquals(SelectionFrameGuard.Grab.LOADING, SelectionFrameGuard.grab(true, "assets/f1.png", "assets/f9.png", false))
        assertEquals(SelectionFrameGuard.Grab.LOADING, SelectionFrameGuard.grab(true, "assets/f1.png", "assets/f1.png", true))
        assertEquals(SelectionFrameGuard.Grab.OK, SelectionFrameGuard.grab(true, "assets/f1.png", "assets/f1.png", false))
        val vm = src("ui/MainViewModel.kt")
        assertTrue(member(vm, "    fun setFrame(frame: Int)").contains("SelectionFrameGuard.dropOnFrameChange("))
        assertTrue(vm.contains("SelectionFrameGuard.grab(m.cells.isNotEmpty(), FrameMath.visible(m.cells, _frame.value, duration())?.file, cellShown[id], id in cellBusy)"))
    }

    @Test
    fun canvasTapKeepsTheLadderLevel() {
        // группа 1 > лесенка 2 > кадры-слои 3, 4
        assertEquals("соседний слой той же лесенки - сразу", 4, EditorInputPolicy.tapTargetLevel(listOf(1, 2, 4), listOf(1, 2, 3), false))
        assertEquals(1, EditorInputPolicy.tapTargetLevel(listOf(1, 2, 4), emptyList(), false))
        assertEquals("другая верхняя группа - с её верха", 7, EditorInputPolicy.tapTargetLevel(listOf(7, 8), listOf(1, 2, 3), false))
        assertEquals(2, EditorInputPolicy.tapTargetLevel(listOf(1, 2, 4), listOf(1), false))
        assertEquals(4, EditorInputPolicy.tapTargetLevel(listOf(1, 2, 4), listOf(9), true))
        assertNull(EditorInputPolicy.tapTargetLevel(emptyList(), listOf(1), false))
        assertTrue(src("ui/MainViewModel.kt").contains("EditorInputPolicy.tapTargetLevel(chainTo(hitLeaf)"))
    }

    @Test
    fun frameDeleteNeedsSecondTapOnTheSameFrame() {
        var s = ArmedAction.State()
        val (s1, go1) = ArmedAction.tap(s, "5:10", 1000L); s = s1
        assertFalse(go1); assertTrue(ArmedAction.armed(s, "5:10", 1500L))
        assertFalse("другой кадр - не подтверждение", ArmedAction.tap(s, "5:11", 1500L).second)
        assertFalse("через 3 с - заново", ArmedAction.tap(s, "5:10", 1000L + ArmedAction.WINDOW_MS + 1).second)
        assertTrue(ArmedAction.tap(s, "5:10", 2000L).second)
        val tl = src("ui/timeline/TimelinePanel.kt")
        assertTrue(tl.contains("ArmedAction.tap(delArm, delKey"))
        assertTrue(tl.contains("coachTarget(\"Удалить кадр\")"))
        assertFalse("корзина вплотную к «Дублю кадра» убрана", tl.contains("TlIcon(com.vibetoon.ui.VtIcons.Trash, \"Удалить кадр\""))
    }

    @Test
    fun quickResetButtonTargets() {
        assertEquals(QuickReset.Target.SELECTION_BOX, QuickReset.target(true, false, true, false, false))
        assertEquals(QuickReset.Target.NONE, QuickReset.target(true, true, true, false, false))
        assertEquals(QuickReset.Target.LAYER, QuickReset.target(false, true, true, false, false))
        assertEquals(QuickReset.Target.NONE, QuickReset.target(false, true, true, true, false))
        assertEquals(QuickReset.Target.NONE, QuickReset.target(false, true, true, false, true))
        assertEquals(QuickReset.Target.NONE, QuickReset.target(false, true, false, false, false))
        val shell = src("ui/shell/EditorShell.kt")
        assertTrue(shell.contains("QuickResetButton(vm, full, Modifier.align(Alignment.BottomCenter)"))
        assertTrue(shell.contains("vm.resetSelectionBox() else vm.resetLayerTransform()"))
        assertFalse("сброс в конце строки таймлайна больше не дублируется", src("ui/timeline/TimelinePanel.kt").contains("Icons.Default.RestartAlt, \"Сбросить трансформацию\""))
    }

    // ---------------------------------------------------------------- 5. портрет: панель снизу, строка инструментов отдельно

    @Test
    fun portraitPanelSitsLowAndLandscapeUnderTopBar() {
        assertEquals(PortraitPanels.TOP_BAR_DP, PortraitPanels.sidePanelTopDp(800f, false), 0f)
        val top = PortraitPanels.sidePanelTopDp(800f, true)
        assertTrue("верх холста виден: $top", top > 200f)
        assertEquals(800f - 800f * PortraitPanels.PANEL_FRACTION, top, 0.01f)
        assertEquals(PortraitPanels.TOP_BAR_DP, PortraitPanels.sidePanelTopDp(320f, true), 0.01f)   // низкое окно - панель на всю высоту
        assertEquals(PortraitPanels.TOP_BAR_DP, PortraitPanels.sidePanelTopDp(Float.NaN, true), 0.01f)
        assertTrue(PortraitPanels.iconsOnly(360f, true))
        assertFalse(PortraitPanels.iconsOnly(360f, false))
        assertFalse(PortraitPanels.iconsOnly(600f, true))
    }

    @Test
    fun toolStripHeightIsIndependentOfTimeline() {
        assertEquals(0, PortraitPanels.stripRows(false, 200f))
        assertEquals(1, PortraitPanels.stripRows(true, 0f))
        assertEquals(2, PortraitPanels.stripRows(true, PortraitPanels.ROW_DP * 2))
        assertEquals(PortraitPanels.ROW_DP * 2, PortraitPanels.dragStrip(PortraitPanels.ROW_DP, -500f), 0.01f)
        assertEquals(PortraitPanels.ROW_DP, PortraitPanels.dragStrip(PortraitPanels.ROW_DP * 2, 500f), 0.01f)
        assertEquals(PortraitPanels.ROW_DP * 2, PortraitPanels.settleStrip(PortraitPanels.ROW_DP * 1.7f), 0.01f)
        assertEquals(PortraitPanels.ROW_DP, PortraitPanels.settleStrip(PortraitPanels.ROW_DP * 1.2f), 0.01f)
        assertEquals(listOf(0 until 8, 8 until 15), PortraitPanels.splitRows(15, 2))
        assertEquals(listOf(0 until 3), PortraitPanels.splitRows(3, 1))
        assertTrue(PortraitPanels.splitRows(0, 2).isEmpty())
        val shell = src("ui/shell/EditorShell.kt")
        // у строки и таймлайна - разные состояния
        assertTrue(shell.contains("var stripOpen by rememberSaveable"))
        assertTrue(shell.contains("var stripDp by rememberSaveable"))
        assertTrue(shell.contains("open = stripOpen, heightDp = stripDp, onToggle = { stripOpen = !stripOpen }, onHeight = { stripDp = it }"))
        assertTrue(shell.contains("onToggleCollapse = { timelineOpen = !timelineOpen }"))
        assertTrue(shell.contains("PortraitPanels.sidePanelTopDp(maxHdp, portraitSheet)"))
    }

    @Test
    fun layersPanelHasThreeStages() {
        var s = PortraitPanels.LayersStage.HIDDEN
        s = PortraitPanels.next(s); assertEquals(PortraitPanels.LayersStage.COMPACT, s)
        s = PortraitPanels.next(s); assertEquals(PortraitPanels.LayersStage.FULL, s)
        s = PortraitPanels.next(s); assertEquals(PortraitPanels.LayersStage.HIDDEN, s)
        assertEquals(PortraitPanels.LayersStage.HIDDEN, PortraitPanels.decodeStage("junk"))
        val shell = src("ui/shell/EditorShell.kt")
        val compact = body(shell, "private fun CompactLayersColumn(")
        assertTrue(compact.contains("vm.toggleSelect(id)"))
        assertTrue(compact.contains("vm.moveSelectionStep(true)"))   // 0.8.34: шаг блока выделенных одной записью Undo
        assertFalse("смена вида не сбрасывает выделение", compact.contains("selectLayer(null)"))
    }

    // ---------------------------------------------------------------- 6. окно «Слои»

    @Test
    fun floatingLayersWindowSnapsToCornerAndRestores() {
        val w = 400f; val h = 800f
        val f0 = FloatPanel.initial(w, h)
        assertEquals(f0, FloatPanel.clamp(f0, w, h))
        assertNull(FloatPanel.release(f0.copy(x = 100f, y = 300f), w, h).docked)
        val nearTl = FloatPanel.release(f0.copy(x = 10f, y = 12f), w, h)
        assertEquals(FloatPanel.Corner.TOP_LEFT, nearTl.docked)
        val back = FloatPanel.restore(nearTl, w, h)
        assertNull(back.docked)
        assertNull("возвращённое окно не сворачивается снова", FloatPanel.cornerNear(back, w, h))
        val br = FloatPanel.release(f0.copy(x = w - f0.w - 2f, y = h - f0.h - 2f), w, h)
        assertEquals(FloatPanel.Corner.BOTTOM_RIGHT, br.docked)
        val (cx, cy) = FloatPanel.chipAt(FloatPanel.Corner.BOTTOM_RIGHT, w, h)
        assertEquals(w - FloatPanel.CHIP - FloatPanel.MARGIN, cx, 0.01f); assertEquals(h - FloatPanel.CHIP - FloatPanel.MARGIN, cy, 0.01f)
        // размер в пределах, окно не уходит за экран
        val big = FloatPanel.resizeBy(f0, 10_000f, 10_000f, w, h)
        assertTrue(big.x + big.w <= w + 0.01f && big.y + big.h <= h + 0.01f)
        val small = FloatPanel.resizeBy(f0, -10_000f, -10_000f, w, h)
        assertEquals(FloatPanel.MIN_W, small.w, 0.01f); assertEquals(FloatPanel.MIN_H, small.h, 0.01f)
        // запись и чтение
        assertEquals(br, FloatPanel.decode(FloatPanel.encode(br)))
        assertNull(FloatPanel.decode("v1;NaN;0;0;0;-"))
        assertNull(FloatPanel.decode(null))
        val shell = src("ui/shell/EditorShell.kt")
        assertTrue(shell.contains("FloatingLayersWindow("))
        assertTrue(body(shell, "private fun FloatingLayersWindow(").contains("LayersTab(vm, add)"))
        assertTrue("урок разворачивает свёрнутое окно", body(shell, "private fun FloatingLayersWindow(").contains("needsSidePanel(coachTargets)"))
    }

    // ---------------------------------------------------------------- 7. стекло

    @Test
    fun glassFallsBackBelowAndroid12AndWhenBlurIsOff() {
        val on = Glass.spec(true, 33, true)
        assertTrue(on.blurred); assertEquals(Glass.DEF_RADIUS, on.blurRadius); assertTrue(on.fillAlpha < 1f)
        for (s in listOf(Glass.spec(true, 30, true), Glass.spec(true, 33, false), Glass.spec(false, 33, true))) {
            assertFalse(s.blurred); assertEquals(1f, s.fillAlpha, 0f); assertEquals(Glass.SOLID_DIM, s.dim, 0f)
        }
        assertEquals(Glass.MAX_RADIUS, Glass.spec(true, 31, true, 10_000).blurRadius)
        assertEquals(Glass.MIN_RADIUS, Glass.spec(true, 31, true, 1).blurRadius)
        assertFalse(Glass.needsApply(on.blurRadius, on.dim, on))
        assertTrue(Glass.needsApply(0, Glass.SOLID_DIM, on))
        val dlg = src("ui/shell/AdaptiveDialog.kt")
        assertTrue(dlg.contains("isCrossWindowBlurEnabled"))
        assertTrue(dlg.contains("FLAG_BLUR_BEHIND"))
        assertTrue(dlg.contains("containerColor = MaterialTheme.colorScheme.surface.copy(alpha = maxOf(0.97f, glass.fillAlpha))"))
        // рамки у краёв холста, Warp и Liquify стекло не трогает
        for (f in listOf("ui/MainScreen.kt", "ui/shell/CanvasTopBands.kt")) assertFalse(f, src(f).contains("Glass."))
    }

    // ---------------------------------------------------------------- 8. каталог кистей, батарейки, миниатюры

    @Test
    fun brushCatalogHasFivePerCategoryAndKnownIds() {
        val all = BrushPresets.allBrushes().map { it.id }.toSet()
        for (c in BrushCatalog.BUILTIN) {
            assertTrue(c.id, c.ids.size >= 5)
            for (id in c.ids) assertTrue("$id в ${c.id}", id in all)
        }
        assertEquals("кисть - в одном разделе", BrushCatalog.BUILTIN.sumOf { it.ids.size }, BrushCatalog.BUILTIN.flatMap { it.ids }.toSet().size)
        val presets = BrushPresets.allBrushes()
        val groups = BrushLibrary.Groups(listOf(BrushLibrary.Group("g1", "Мои")), mapOf("pen" to "g1"))
        val secs = BrushCatalog.sections(presets, listOf("pen", "marker"), emptySet(), groups)
        assertEquals(BrushCatalog.RECENT, secs.first().id)
        assertTrue(secs.any { it.id == BrushCatalog.ALL && it.count == presets.size })
        assertTrue(secs.any { it.id == "g:g1" && it.count == 1 })
        assertEquals(listOf("pen", "marker"), BrushCatalog.entries(BrushCatalog.RECENT, presets, listOf("pen", "marker"), emptySet(), groups).map { it.id })
        assertEquals(listOf("pen"), BrushCatalog.entries("g:g1", presets, emptyList(), emptySet(), groups).map { it.id })
        assertEquals(presets.size, BrushCatalog.entries("nope", presets, emptyList(), emptySet(), groups).size)
        // ластики: встроенных разделов нет - только «Все»
        val er = BrushCatalog.sections(BrushPresets.all().filter { it.id.startsWith("e_") }, emptyList(), emptySet(), BrushLibrary.Groups())
        assertEquals(listOf(BrushCatalog.ALL), er.map { it.id })
        val shell = src("ui/shell/EditorShell.kt")
        val menu = body(shell, "private fun BrushMenu(")
        assertTrue(menu.contains("BrushCatalog.sections("))
        assertTrue("группы, .vtbrush и конструктор остаются", menu.contains("BrushGroupChips(") && menu.contains("onImport()") && menu.contains("vm.openBrushStudio()"))
    }

    @Test
    fun batterySliderFillAndContrast() {
        assertEquals(0f, BatterySlider.fraction(1f, 1f, 100f), 1e-6f)
        assertEquals(1f, BatterySlider.fraction(500f, 1f, 100f), 1e-6f)
        assertEquals(0f, BatterySlider.fraction(Float.NaN, 0f, 1f), 0f)
        assertTrue(BatterySlider.hue(BatterySlider.Kind.SIZE, 0f) != BatterySlider.hue(BatterySlider.Kind.SIZE, 1f))
        assertEquals(0xFFFFFFFF.toInt(), BatterySlider.textOn(0xFF000000.toInt()))
        assertEquals(0xFF111111.toInt(), BatterySlider.textOn(0xFFFFFFFF.toInt()))
        assertEquals(0xFFFF0000.toInt(), BatterySlider.hsv(0f, 1f, 1f))
        for (t in listOf(0f, 0.5f, 1f)) for (k in BatterySlider.Kind.values()) assertEquals(0xFF, (BatterySlider.fillArgb(k, t) ushr 24))
        assertTrue(src("ui/shell/CleanDrawOverlay.kt").contains("BatteryBar("))
        assertTrue(src("ui/shell/EditorShell.kt").contains("battery = com.vibetoon.domain.ui.BatterySlider.Kind.OPACITY"))
    }

    @Test
    fun elementThumbnailsAreDownsampledAndCached() {
        assertEquals(1, ElementThumbs.sampleFor(160, 160))
        assertEquals(4, ElementThumbs.sampleFor(1024, 512))
        assertEquals(1, ElementThumbs.sampleFor(0, 0))
        assertTrue(ElementThumbs.key("a", 1L) != ElementThumbs.key("a", 2L))
        assertEquals(ElementThumbs.Show.IMAGE, ElementThumbs.show(true, true, false))
        assertEquals(ElementThumbs.Show.LOADING, ElementThumbs.show(false, true, false))
        assertEquals("заглушка - только без файла", ElementThumbs.Show.PLACEHOLDER, ElementThumbs.show(false, false, false))
        val vm = src("ui/MainViewModel.kt")
        assertTrue(vm.contains("android.util.LruCache<String, androidx.compose.ui.graphics.ImageBitmap>(com.vibetoon.domain.element.ElementThumbs.CACHE)"))
        assertTrue(vm.contains("inSampleSize = com.vibetoon.domain.element.ElementThumbs.sampleFor("))
        assertTrue(src("ui/shell/EditorShell.kt").contains("vm.cachedElementThumb(e)"))
    }

    // ---------------------------------------------------------------- 9. уроки и подсказки

    @Test
    fun tutorialButtonsPointAtRealTargets() {
        val shell = src("ui/shell/EditorShell.kt")
        for (t in listOf("Открепить слои", "Компактные слои", "Все настройки слоёв", "Строка инструментов", "Сбросить трансформацию"))
            assertTrue(t, shell.contains("coachTarget(\"$t\")"))
        val tut = src("ui/projects/TutorialsScreen.kt")
        for (t in listOf("\"Окно слоёв\"", "\"Компактные слои на телефоне\"", "\"Телефон в портрете\"", "строка рисунков, после «Вставить рисунки»"))
            assertTrue(t, tut.contains(t))
        assertFalse("сброс трансформации больше не в строке таймлайна", com.vibetoon.domain.tutorial.CoachMenuTargets.TIMELINE_TOOLS.contains("Сбросить трансформацию"))
    }
}
