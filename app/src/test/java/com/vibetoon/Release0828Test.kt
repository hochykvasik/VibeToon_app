package com.vibetoon

import com.vibetoon.domain.anim.PadAxis
import com.vibetoon.domain.anim.PadDrive
import com.vibetoon.domain.anim.PadEase
import com.vibetoon.domain.anim.PadKey
import com.vibetoon.domain.anim.PadWin
import com.vibetoon.domain.anim.ParamPad
import com.vibetoon.domain.anim.PhysDemo
import com.vibetoon.domain.anim.PhysEdit
import com.vibetoon.domain.anim.PhysEval
import com.vibetoon.domain.anim.PhysGroup
import com.vibetoon.domain.anim.PhysIo
import com.vibetoon.domain.anim.PhysLive
import com.vibetoon.domain.anim.PhysMath
import com.vibetoon.domain.anim.PhysOut
import com.vibetoon.domain.anim.PhysPreviewLayer
import com.vibetoon.domain.anim.PhysSeg
import com.vibetoon.domain.project.MiniJson
import com.vibetoon.domain.project.PadPhysicsJson
import com.vibetoon.domain.render.SceneBuilder
import com.vibetoon.domain.render.SceneVisible
import com.vibetoon.domain.ui.EffectPlayGuard
import com.vibetoon.domain.ui.PadPlayGuard
import com.vibetoon.nativebridge.LayerInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * 0.8.28 (Бета): чистка окна 2D-контроллера (меню без «Переименовать…», «Цвет и папка…» и «Размер окна» - размер белыми
 * ручками), окно «Физика» («Маятник» первым, «Вход» и «Выход» рядом, без «Выход 1»), мини-холст без скрытых слоёв,
 * пробное качание после правки звена, запрет правок контроллеров и физики во время Play с сообщением, урок физики,
 * тексты без отсылок к сторонним программам.
 */
class Release0828Test {
    private fun file(path: String): File = File(path).takeIf { it.exists() } ?: File("../$path").takeIf { it.exists() } ?: File("app/$path")
    private fun kt(path: String) = file("src/main/java/com/vibetoon/$path").readText()
    private val vm by lazy { kt("ui/MainViewModel.kt") }
    private val overlay by lazy { kt("ui/ParamPadOverlay.kt") }
    private val dialog by lazy { kt("ui/PadPhysicsDialog.kt") }
    private val tutorials by lazy { kt("ui/projects/TutorialsScreen.kt") }

    private fun body(src: String, head: String): String {
        val i = src.indexOf(head)
        assertTrue("нет: $head", i >= 0)
        val f = src.substring(i)
        return f.substring(0, f.indexOf("\n    }\n").let { if (it < 0) f.length else it })
    }

    private val HEAD = 1
    private val HAIR = 2
    private fun axis(at: Int, to: Float) = PadAxis("A", 2, value = 0.5f, keys = listOf(PadKey(0, 0.5f, PadEase.LINEAR), PadKey(at, to, PadEase.LINEAR)))
    private fun pads() = listOf(
        ParamPad(HEAD, "Голова", emptyList(), axis(6, 1f), PadAxis("B", 2, value = 0.5f)),
        ParamPad(HAIR, "Волосы", emptyList(), PadAxis("X", 2, value = 0.5f), PadAxis("Y", 2, value = 0.5f))
    )
    private fun group(segs: List<PhysSeg> = listOf(PhysSeg())) =
        PhysGroup(7, "Физика", HEAD, segs, listOf(PhysOut(HAIR, 0, 0)))

    // ---------------------------------------------------------------- 1. меню и размер окна 2D

    @Test fun padMenuWithoutRenameColorAndSizeRow() {
        val menu = overlay.substring(overlay.indexOf("DropdownMenu(menu, { menu = false })"), overlay.indexOf("if (!winCollapsed) {"))
        for (s in listOf("\"Переименовать…\"", "\"Цвет и папка…\"", "\"Размер окна\"", "padSetWinScale(winScale"))
            assertFalse("в меню нет $s", menu.contains(s))
        for (s in listOf("\"Новый контроллер…\"", "\"Новая папка…\"", "\"Физика…\"", "\"Спрятать у края\"", "\"Оси и деления…\"",
                "\"Подпись узла…\"", "\"Слои с сеткой…\"", "\"Удалить ключ\"", "\"Удалить контроллер\""))
            assertTrue("в меню осталось $s", menu.contains(s))
        assertTrue(menu.contains("coachTarget(\"pad:physics\")"))
        // имя, цвет и папка - двойной тап или долгое нажатие на имя (шапка и строка списка) -> окно 7
        assertTrue(overlay.contains("onDoubleClick = { if (p != null) onDialog(7, p.id, 0) }, onLongClick = { if (p != null) onDialog(7, p.id, 0) }"))
        assertTrue(overlay.contains("PadRow(vm, q, active, open, frame, indent) { onDialog(7, q.id, 0) }"))
        assertTrue(overlay.contains("7 -> PadEditDialog(p0, folders, { dialog = 0 })"))
    }

    @Test fun whiteGripsResizeDownToCompactAndCollapse() {
        // ширина идёт за пальцем (содержимое масштабируется), шаги 5 %, в пределах MIN..MAX
        assertEquals(1f, PadWin.dragScale(1f, 252f, 0f), 0f)
        assertEquals(1.2f, PadWin.dragScale(1f, 252f, 50.4f), 1e-4f)
        assertEquals(PadWin.MIN, PadWin.dragScale(1f, 252f, -500f), 0f)
        assertEquals(PadWin.MAX, PadWin.dragScale(1f, 252f, 900f), 0f)
        assertEquals(1f, PadWin.dragScale(1f, Float.NaN, 30f), 0f)
        // высота: компактно до одного контроллера, ниже - сворачивается в шапку без диалогов, до низа - снова по содержимому
        assertEquals(300f, PadWin.dragHeight(400f, -100f, 600f), 0f)
        assertEquals(PadWin.COLLAPSE_H, PadWin.dragHeight(400f, -1000f, 600f), 0f)
        assertEquals(PadWin.AUTO_H, PadWin.dragHeight(400f, 300f, 600f), 0f)
        assertTrue(PadWin.collapses(PadWin.COLLAPSE_H))
        assertFalse(PadWin.collapses(PadWin.MIN_H)); assertFalse(PadWin.collapses(PadWin.AUTO_H))
        assertEquals(250f, PadWin.settle(PadWin.COLLAPSE_H, 250f), 0f)
        assertEquals(PadWin.MIN_H, PadWin.settle(PadWin.MIN_H, 250f), 0f)
        assertEquals(PadWin.AUTO_H, PadWin.settle(PadWin.AUTO_H, 250f), 0f)
        assertNull(PadWin.shown(PadWin.AUTO_H, 800f, 100f))
        assertEquals(200f, PadWin.shown(200f, 800f, 100f)!!, 0f)
        assertEquals(150f, PadWin.shown(500f, 400f, 250f)!!, 0f)
        assertTrue("компактное окно - шапка и один ползунок", PadWin.MIN_H in 90f..140f)
        // окно: три ручки (край, низ, угол), только вид: без Undo и «.tsproj»; 0.8.29 - цвет темы вместо белого (Release0829Test)
        for (s in listOf("GripKind.RIGHT", "GripKind.BOTTOM", "GripKind.CORNER", "detectDragGestures(onDragStart = { acc = Offset.Zero; held = true; start() }"))
            assertTrue(s, overlay.contains(s))
        assertTrue(overlay.contains("vm.padSetWinScale(com.vibetoon.domain.anim.PadWin.dragScale(s0, w0, dx))"))
        assertTrue(overlay.contains("dragH = com.vibetoon.domain.anim.PadWin.dragHeight(h0, dy, maxH)"))
        val setH = body(vm, "fun padSetWinH(h: Float) {")
        assertTrue(setH.contains("PadWin.settle(h, _padWinH.value)") && setH.contains("_padWinCollapsed.value = true"))
        assertFalse(setH.contains("checkpoint(") || setH.contains("markDirty()"))
        // содержимое по-прежнему масштабируется плотностью (0.8.16/0.8.23)
        assertTrue(overlay.contains("val w = com.vibetoon.domain.anim.PadWin.BASE_W * fitScale"))
        assertTrue(overlay.contains("CompositionLocalProvider(LocalDensity provides scaled)"))
    }

    // ---------------------------------------------------------------- 2. окно «Физика»

    @Test fun physicsWindowOrderAndElements() {
        assertEquals(PhysIo.TAB_SEG, PhysIo.TAB_ORDER[0])
        assertEquals(PhysIo.TAB_SEG, PhysIo.TAB_FIRST)
        val iIn = PhysIo.TAB_ORDER.indexOf(PhysIo.TAB_IN); val iOut = PhysIo.TAB_ORDER.indexOf(PhysIo.TAB_OUT)
        assertEquals("«Вход» и «Выход» рядом", 1, abs(iIn - iOut))
        assertEquals(PhysIo.TAB_BREATH, PhysIo.TAB_ORDER.last())
        assertTrue(dialog.contains("var tab by remember { mutableIntStateOf(PhysIo.TAB_FIRST) }"))
        val tabs = listOf("PhysTab(L(\"Маятник\")", "PhysTab(L(\"Вход\")", "PhysTab(L(\"Выход\")", "PhysTab(L(\"Дыхание\")").map { dialog.indexOf(it) }
        assertTrue("порядок вкладок: $tabs", tabs.all { it > 0 } && tabs == tabs.sorted())
        assertFalse("у вкладки «Выход» нет счётчика («Выход 1»)", dialog.contains("PhysTab(L(\"Выход\") + "))
        // заголовок выхода: номер только при нескольких выходах
        assertEquals("Выход · Волосы", PhysIo.outTitle("Выход", 0, 1, "Волосы"))
        assertEquals("Выход 2 · Серьга", PhysIo.outTitle("Выход", 1, 3, "Серьга"))
        assertEquals("Выход", PhysIo.outTitle("Выход", 0, 1, null))
        assertTrue(dialog.contains("PhysTable(PhysIo.outTitle(L(\"Выход\"), i, g.outs.size, tp?.name)"))
        for (id in listOf("phys:seg", "phys:in", "phys:out", "phys:breath", "phys:add", "phys:play")) assertTrue(id, dialog.contains("coachTarget(\"$id\")"))
        assertTrue("подсказки урока поверх окна", dialog.contains("overlay = { if (com.vibetoon.ui.shell.Coach.session != null) com.vibetoon.ui.shell.CoachOverlay(dialog = true) }"))
    }

    // ---------------------------------------------------------------- 3. мини-холст: скрытые слои

    private fun rec(id: Int, name: String, kind: Int, parent: Int, visible: Boolean = true, opacity: Float = 1f, clipped: Boolean = false, x: Int = 0) =
        LayerInfo(id, name, x, 0, if (kind == 0) 100 else 0, if (kind == 0) 100 else 0, opacity, visible, kind, parent, if (kind == 0) "norm" else "pass", clipped)

    @Test fun hiddenLayersDoNotReachPhysicsMiniCanvas() {
        val layers = listOf(
            rec(0, "</Волосы>", 3, 6),
            rec(1, "Волосы", 0, 6),
            rec(2, "Блик", 0, 6, clipped = true),
            rec(3, "Скрытый блик", 0, 6, visible = false),
            rec(4, "Прозрачный", 0, 6, opacity = 0f),
            rec(5, "Полупрозрачный", 0, 6, opacity = 0.5f),
            rec(6, "Волосы", 1, 10),
            rec(7, "</Скрытая>", 3, 9),
            rec(8, "Внутри скрытой", 0, 9),
            rec(9, "Скрытая", 1, 10, visible = false),
            rec(10, "Голова", 1, -1)
        )
        val sc = SceneBuilder.build(layers, 500, 500)
        val a = SceneVisible.opacities(sc)
        assertTrue(1 in a && 2 in a && 5 in a)
        assertFalse("скрытый глазом слой", 3 in a)
        assertFalse("прозрачность 0", 4 in a)
        assertFalse("слой в скрытой группе", 8 in a)
        assertEquals(0.5f, a[5]!!, 1e-4f)
        assertEquals(setOf(2), SceneVisible.clipped(sc.ops))
        // группа над слоем скрыта - слоя нет, даже если он сам видим
        val vis = mapOf(1 to true, 6 to false)
        assertFalse(SceneVisible.shown(1, { vis[it] != false }, listOf(6)))
        assertTrue(SceneVisible.shown(1, { vis[it] != false }, emptyList()))
        // слои-маски и группы с прозрачностью
        val ops = intArrayOf(
            SceneBuilder.OP_BEGIN_GROUP, 20, 0, 0,
            SceneBuilder.OP_LAYER, 21, 0, 0,
            SceneBuilder.OP_END_GROUP, 20, 0, 0,
            SceneBuilder.OP_BEGIN_GROUP, 30, 0, SceneBuilder.FLAG_MASK_SRC,
            SceneBuilder.OP_LAYER, 31, 0, SceneBuilder.FLAG_MASK_SRC,
            SceneBuilder.OP_END_GROUP, 30, 0, SceneBuilder.FLAG_MASK_SRC,
            SceneBuilder.OP_LAYER, 40, 0, 0
        )
        val params = FloatArray(7 * 8)
        for (i in 0 until 7) params[i * 8 + 6] = 1f
        params[0 * 8 + 6] = 0.4f; params[1 * 8 + 6] = 0.5f
        val b = SceneVisible.opacities(ops, params)
        assertEquals(0.2f, b[21]!!, 1e-5f)
        assertFalse("слой-маска не рисуется", 31 in b)
        assertEquals(1f, b[40]!!, 0f)
        // VM: мини-холст берёт только видимые слои, прозрачность и обтравку - как на холсте
        val pv = body(vm, "fun padPhysPreview(groupId: Int): com.vibetoon.domain.anim.PhysPreview? {")
        assertTrue(pv.contains("val alphas = com.vibetoon.domain.render.SceneVisible.opacities(sc)"))
        assertTrue(pv.contains("if (id !in alphas || !com.vibetoon.domain.render.SceneVisible.shown(id, { vis[it] != false }, ancestors[id].orEmpty())) continue"))
        assertTrue(pv.contains("alpha = alphas[id] ?: 1f, clipped = id in clips"))
        assertTrue(dialog.contains("PorterDuff.Mode.SRC_ATOP") && dialog.contains("alpha = (l.alpha.coerceIn(0f, 1f) * 255f).toInt()"))
        val layer = PhysPreviewLayer(1, null, floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f), null)
        assertEquals(1f, layer.alpha, 0f); assertFalse(layer.clipped)
    }

    // ---------------------------------------------------------------- 4. маятник: правка видна

    @Test fun pendulumEditsAreVisible() {
        // пробный толчок: в сторону и обратно, к концу - покой
        assertEquals(0f, PhysDemo.offset(0f), 0f)
        assertEquals(PhysDemo.AMP, PhysDemo.offset(0.4f), 1e-6f)
        assertEquals(0f, PhysDemo.offset(1f), 0f)
        assertEquals(0f, PhysDemo.offset(Float.NaN), 0f)
        assertTrue(PhysDemo.offset(0.1f) in 0f..PhysDemo.AMP)
        assertEquals(-1f, PhysDemo.dir(0.9f), 0f); assertEquals(1f, PhysDemo.dir(0.5f), 0f)
        // длина звена на схеме - от «Жёсткости», толщина - от «Влияния»
        assertTrue(PhysDemo.segGap(0f) > PhysDemo.segGap(1f))
        assertTrue(PhysDemo.segWidth(PhysMath.MAX_INFLUENCE) > PhysDemo.segWidth(0f))
        assertTrue(PhysDemo.segWidth(Float.NaN).isFinite())
        // тот же толчок с разным «Влиянием» - размах качания разный (расчёт PhysLive, как в «Пробе пальцем»)
        fun peak(seg: PhysSeg): Float {
            val live = PhysLive(); val g = group(listOf(seg))
            live.reset(g, 0.5f, 0.5f)
            var t = 0f; var m = 0f
            while (t < PhysDemo.SECONDS) { live.tick(0.5f + PhysDemo.offset(t), 0.5f, 1f / 60f); t += 1f / 60f; m = maxOf(m, abs(live.lag(0, 0))) }
            return m
        }
        val weak = peak(PhysSeg(influence = 0.3f)); val strong = peak(PhysSeg(influence = 1.8f))
        assertTrue("влияние меняет размах: $weak < $strong", strong > weak * 2f)
        val stiff = peak(PhysSeg(stiffness = 1f)); val soft = peak(PhysSeg(stiffness = 0.1f))
        assertTrue("жёсткость меняет качание: $stiff vs $soft", abs(stiff - soft) > 1e-3f)
        // окно: толчок после правки звеньев (с паузой), мини-холст и схема - от PhysLive
        assertTrue(dialog.contains("LaunchedEffect(segsKey) {") && dialog.contains("kotlinx.coroutines.delay(PhysDemo.DEBOUNCE_MS)"))
        assertTrue(dialog.contains("if ((live || demo) && g != null) {"))
        assertTrue(dialog.contains("hang += h * PhysDemo.segGap(sg.stiffness)"))
        assertTrue(dialog.contains("2f * PhysDemo.segWidth(sg.influence)"))
        assertTrue(dialog.contains("\"Пробное качание с новыми настройками\""))
    }

    fun interface Step { fun run(i: Int): Float }

    @Test fun demoSwingHasNoAllocations() {
        val live = PhysLive(); val g = group(listOf(PhysSeg(), PhysSeg(), PhysSeg()))
        live.reset(g, 0.5f, 0.5f)
        val drive = PadDrive(); val pads = pads()
        val step = Step { i ->
            val t = (i % 160) / 60f
            live.tick(0.5f + PhysDemo.offset(t), 0.5f, 1f / 60f)
            drive.clear(); drive.put(HEAD, 0.5f + PhysDemo.offset(t), 0.5f); live.drive(pads, 0f, drive)
            PhysDemo.segGap(0.3f) + PhysDemo.segWidth(1f)
        }
        val bean = runCatching { Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null) }.getOrNull()
        val m = runCatching { Class.forName("com.sun.management.ThreadMXBean").getMethod("getCurrentThreadAllocatedBytes") }.getOrNull()
        fun allocated(): Long = runCatching { m!!.invoke(bean) as Long }.getOrDefault(-1L)
        for (i in 0 until 400) step.run(i)
        repeat(32) { allocated() }
        val a = allocated()
        if (a < 0) return
        var sink = 0f
        for (i in 0 until 400) sink += step.run(i)
        val used = allocated() - a
        assertTrue("выделено $used Б", used < 4096)
        assertTrue(sink.isFinite())
    }

    // ---------------------------------------------------------------- 5. Play: физика видна, правки запрещены

    @Test fun playBlocksControllerAndPhysicsEditsWithNotice() {
        assertTrue(PadPlayGuard.MESSAGE.contains("2D-контроллеры") && PadPlayGuard.MESSAGE.contains("пауз"))
        assertTrue(PadPlayGuard.shouldNotify(1000L, -1L))
        assertFalse("не чаще раза в ${EffectPlayGuard.REPEAT_MS} мс", PadPlayGuard.shouldNotify(1500L, 1000L))
        assertTrue(PadPlayGuard.shouldNotify(1000L + EffectPlayGuard.REPEAT_MS, 1000L))
        val guard = body(vm, "private fun padPlayBlocked(): Boolean {")
        assertTrue(guard.contains("PadPlayGuard.shouldNotify(now, padPlayNoticeAt)") && guard.contains("padMsg(com.vibetoon.domain.ui.PadPlayGuard.MESSAGE)"))
        for (h in listOf("fun padDrag(u: Float?, v: Float?, end: Boolean) {", "fun padKeyNow(id: Int, axis: Int = -1) {", "fun padUnkeyFrame(axis: Int) {",
                "fun padAddKey(only: Int? = null) {", "fun padDeleteShape() {", "fun padDeleteSelectedKeys() {", "fun padMoveSelectedKeys(dx: Int) {",
                "fun padSetSelectedEase(ease: Int) {", "fun padPhysEdit(id: Int, key: String, merge: Boolean,", "fun padPhysAdd(input: Int, target: Int): Int {",
                "fun padPhysDelete(id: Int) {")) {
            val b = body(vm, h)
            assertTrue("проверка Play: $h", b.contains("padPlayBlocked()"))
            assertFalse("без тихого выхода: $h", b.contains("if (_playing.value) return"))
        }
        // во время Play точка и ползунок контроллера - со значениями физики
        assertTrue(body(vm, "fun padPlayDrive(frame: Int, out: com.vibetoon.domain.anim.PadDrive): Boolean =").contains("_playing.value && padPhysDriveAt(frame, out)"))
        assertTrue(overlay.contains("val withPhys = playing && vm.padPlayDrive(frame, drv)"))
        assertTrue(overlay.contains("val u = if (withPhys) drv.u(p, ff) else p.x.valueAt(ff)"))
        // физика на Play не выключается (0.8.27)
        assertTrue(vm.contains("padPhysFrames.at(") && vm.contains("padPhysSkip()"))
    }

    @Test fun physicsDrivesOutputSliderOnPlayFrames() {
        val pads = pads(); val list = listOf(group())
        val eval = PhysEval(); val d = PadDrive()
        var moved = false
        for (f in 0..12) {
            assertTrue(eval.drive(pads, list, 24, f, d))
            if (abs(d.u(pads[1], f.toFloat()) - 0.5f) > 1e-3f) moved = true
        }
        assertTrue("ползунок выхода качается на кадрах Play", moved)
    }

    // ---------------------------------------------------------------- 6. урок физики и указатель

    @Test fun physicsLessonRightAfterControllerLessonWithPointer() {
        val iEye = tutorials.indexOf("\"2D-контроллер: живой глаз\"")
        val iPhys = tutorials.indexOf("\"Физика 2D-контроллера\", \"Волосы и серьги")
        assertTrue(iEye > 0 && iPhys > iEye)
        val eye = tutorials.substring(iEye, tutorials.indexOf("    Tutorial(", iEye))
        assertTrue("урок 2D заканчивается указателем на физику", eye.contains("TutorialStep(\"Дальше: физика\"") && eye.contains("следующий урок «Физика 2D-контроллера»"))
        assertTrue("между уроками ничего нет", tutorials.indexOf("    Tutorial(", iEye) < iPhys && tutorials.indexOf("Tutorial(", tutorials.indexOf("    Tutorial(", iEye) + 6) > iPhys)
        val end = tutorials.indexOf("    Tutorial(", iPhys)
        val lesson = tutorials.substring(iPhys, end)
        for (s in listOf("«Физика…»", "«Группа»", "«Вкл.»", "Маятник", "«Жёсткость»", "«Затухание»", "«Влияние»", "«Отклик»", "«+ звено»", "«Набор»",
                "Раздел «Вход»", "Раздел «Выход»", "«Дыхание»", "«Проба пальцем»", "менять нельзя - поставьте на паузу", "пробное качание"))
            assertTrue("урок: $s", lesson.contains(s))
        for (id in listOf("pad:physics", "phys:add", "phys:seg", "phys:in", "phys:out", "phys:breath", "phys:play")) assertTrue(id, lesson.contains("coach = \"$id\""))
        // порядок шагов: включение -> маятник -> вход -> выход -> дыхание
        val order = listOf("\"Включите физику\"", "\"Маятник: звенья\"", "\"Жёсткость и затухание\"", "\"Влияние и отклик\"", "\"Вход: что раскачивает\"", "\"Выход: что качается\"", "\"Дыхание\", \"«Дыхание»").map { lesson.indexOf(it) }
        assertTrue("шаги: $order", order.all { it > 0 } && order == order.sorted())
    }

    // ---------------------------------------------------------------- 7. тексты без сторонних программ

    @Test fun interfaceTextsWithoutThirdPartyComparisons() {
        val ru = file("src/main/res/values/strings.xml").readText()
        for (lang in listOf("values", "values-en", "values-zh-rCN", "values-ja")) {
            val x = file("src/main/res/$lang/strings.xml").readText()
            for (w in listOf("Live2D", "Alight Motion", "Keyflow")) assertFalse("$lang: $w", x.contains(w))
        }
        assertTrue(ru.contains("Экспериментально: панель с 2D-площадкой двигает сетку Mesh"))
        // в коде интерфейса - только в комментариях
        val str = Regex("\"[^\"\\n]*(Live2D|Alight Motion)[^\"\\n]*\"")
        for (f in listOf("ui/ParamPadOverlay.kt", "ui/PadPhysicsDialog.kt", "ui/shell/SettingsDialog.kt", "ui/projects/TutorialsScreen.kt")) {
            val lines = kt(f).lines().filter { val t = it.trim(); !t.startsWith("//") && !t.startsWith("*") && !t.startsWith("/*") }
            val code = lines.map { l -> val c = l.indexOf("// "); if (c >= 0 && l.lastIndexOf('"') < c) l.substring(0, c) else l }
            val hits = code.filter { str.containsMatchIn(it) }
            assertTrue("$f: $hits", hits.isEmpty())
        }
    }

    // ---------------------------------------------------------------- 8. Undo/Redo, «.tsproj», прежние оптимизации

    @Test fun undoAndTsprojUnchanged() {
        assertTrue(vm.contains("checkpoint(\"pad-phys-\$id-\$key\", force = !merge)"))
        assertTrue(vm.contains("physics = _padPhys.value") && vm.contains("snap.physics?.let { _padPhys.value = it }"))
        // размер окна - только вид: не в проекте
        val json = kt("domain/project/PadPhysicsJson.kt") + kt("domain/project/ParamPadJson.kt")
        assertFalse(json.contains("winH") || json.contains("padWinH"))
        val g = group(listOf(PhysSeg(0.2f, 0.6f, 1.5f, 0.8f), PhysSeg()))
        val back = PadPhysicsJson.fromJson(MiniJson.parse(MiniJson.stringify(PadPhysicsJson.toJson(listOf(g)))), setOf(HEAD, HAIR))
        assertEquals(g.segs, back[0].segs)
        assertEquals(g.outs, back[0].outs)
        assertEquals(2, PhysEdit.removeSeg(PhysEdit.addSeg(g), 0).segs.size)
    }

    @Test fun earlierOptimizationsKept() {
        assertTrue(dialog.contains("pads.size, previewTargets) { g?.let { vm.padPhysPreview(it.id) } }"))
        assertTrue(dialog.contains("drawVertices(android.graphics.Canvas.VertexMode.TRIANGLES"))
        assertTrue(vm.contains("padPhysFrames.at(") && vm.contains("checkpoint(\"pad-phys-\$id-\$key\", force = !merge)"))
        assertTrue(overlay.contains("remember(p, rev, meshOv, selLayer) { vm.padReady(p) }"))
        assertTrue(file("src/main/java/com/vibetoon/ui/i18n").listFiles()!!.count { it.name.startsWith("I18nTable") } >= 1)
    }

    // ---------------------------------------------------------------- 9. выпуск

    @Test fun versionTranslationsAndDocs() {
        val gradle = file("build.gradle.kts").readText()
        assertTrue(Regex("versionCode = (\\d+)").find(gradle)!!.groupValues[1].toInt() >= 108)
        assertTrue(Regex("versionName = \"0\\.8\\.(\\d+)\"").find(gradle)!!.groupValues[1].toInt() >= 28)
        val zh = file("../tools/i18n/pairs_zh.py").readText(); val ja = file("../tools/i18n/pairs_ja.py").readText()
        for (s in listOf("2D controller physics", "Test swing with the new settings", "Window width: drag the edge", "2D controllers and physics can't be changed during playback: pause first")) {
            assertTrue(s, zh.contains("\n$s|")); assertTrue(s, ja.contains("\n$s|"))
        }
        for (lang in listOf("values-en", "values-zh-rCN", "values-ja")) assertFalse(lang, file("src/main/res/$lang/strings.xml").readText().contains(">Пробное качание"))
        for (d in listOf("docs/CHANGELOG_RU.md", "docs/RELEASE_NOTES_RU.md", "docs/SPRINT_SETTINGS_RU.md", "docs/testing/TESTING_GUIDE_RU.md"))
            assertTrue(d, file("../$d").readText().contains("0.8.28"))
    }
}
