package com.vibetoon

import com.vibetoon.domain.anim.PadAxis
import com.vibetoon.domain.anim.PadDrive
import com.vibetoon.domain.anim.PadEase
import com.vibetoon.domain.anim.PadKey
import com.vibetoon.domain.anim.ParamPad
import com.vibetoon.domain.anim.PhysCore
import com.vibetoon.domain.anim.PhysEdit
import com.vibetoon.domain.anim.PhysEval
import com.vibetoon.domain.anim.PhysGroup
import com.vibetoon.domain.anim.PhysLive
import com.vibetoon.domain.anim.PhysMath
import com.vibetoon.domain.anim.PhysOut
import com.vibetoon.domain.anim.PhysSeg
import com.vibetoon.domain.project.MiniJson
import com.vibetoon.domain.project.PadPhysicsJson
import com.vibetoon.domain.ui.CurveEditorLayout
import com.vibetoon.domain.ui.PhysDialogLayout
import com.vibetoon.domain.ui.PhysView
import com.vibetoon.domain.ui.ResizeLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * 0.8.29 (Бета): доделка физики - ручки размера цветом темы, щипок/сдвиг и ручка высоты мини-холста «Физики», ревизия
 * маятника (устойчивость шага при низком fps, NaN, без рывков при смене настроек и длины цепочки), dt-кламп, кэш и
 * отсутствие выделений памяти, Undo/Redo и «.tsproj» без изменений формата.
 */
class Release0829Test {
    private fun file(path: String): File = File(path).takeIf { it.exists() } ?: File("../$path").takeIf { it.exists() } ?: File("app/$path")
    private fun kt(path: String) = file("src/main/java/com/vibetoon/$path").readText()
    private val vm by lazy { kt("ui/MainViewModel.kt") }
    private val overlay by lazy { kt("ui/ParamPadOverlay.kt") }
    private val dialog by lazy { kt("ui/PadPhysicsDialog.kt") }

    private fun body(src: String, head: String): String {
        val i = src.indexOf(head)
        assertTrue("нет: $head", i >= 0)
        val f = src.substring(i)
        return f.substring(0, f.indexOf("\n}\n").let { if (it < 0) f.length else it })
    }

    private val HEAD = 1
    private val HAIR = 2
    /** Голова: X от 0.5 к [to] за [at] кадров (ступенька при at = 1). */
    private fun head(at: Int = 6, to: Float = 1f) = ParamPad(HEAD, "Голова", emptyList(),
        PadAxis("X", 2, value = 0.5f, keys = listOf(PadKey(0, 0.5f, PadEase.LINEAR), PadKey(at, to, PadEase.LINEAR))), PadAxis("Y", 2, value = 0.5f))
    private val hair = ParamPad(HAIR, "Волосы", emptyList(), PadAxis("X", 2, value = 0.5f), PadAxis("Y", 2, value = 0.5f))
    private fun group(segs: List<PhysSeg> = listOf(PhysSeg()), scale: Float = 1f, id: Int = 7) =
        PhysGroup(id, "Физика", HEAD, segs, listOf(PhysOut(HAIR, 0, 0, -1, scale)))

    private fun lags(fps: Int, frames: Int, g: PhysGroup, p: ParamPad = head()): FloatArray {
        val e = PhysEval(); val d = PadDrive()
        return FloatArray(frames) { f -> e.lagAt(listOf(p, hair), listOf(g), fps, f, 0, 0, 0).also { e.drive(listOf(p, hair), listOf(g), fps, f, d) } }
    }

    // ---------------------------------------------------------------- 1. маятник: устойчивость, знаки, границы

    @Test fun stepIsStableForEveryStiffnessAndFps() {
        // самое жёсткое звено: ω·dt в пределах устойчивости полунеявного Эйлера при любом fps проекта
        val wMax = PhysMath.omega(PhysSeg(stiffness = 1f))
        for (fps in 1..240) {
            val sub = PhysMath.substeps(fps)
            val dt = 1f / fps / sub
            assertTrue("fps $fps: шаг $dt", dt <= PhysMath.DT + 1e-6f)
            assertTrue("fps $fps: ω·dt", wMax * dt <= PhysMath.STABLE_WDT)
        }
        // раньше при fps 1 шаг был 1/8 с: жёсткая цепочка «взрывалась» до упора LAG_MAX
        val stiff = group(listOf(PhysSeg(1f, 0f, 2f, 1f), PhysSeg(1f, 0f, 2f, 1f), PhysSeg(1f, 0f, 2f, 1f)))
        for (fps in listOf(1, 2, 5, 7, 12, 24, 60)) {
            val l = lags(fps, 40, stiff, head(1, 1f))
            for (v in l) { assertTrue("fps $fps: $v", v.isFinite()); assertTrue("fps $fps: без упора ($v)", abs(v) < PhysMath.LAG_MAX * 0.75f) }
        }
    }

    @Test fun signsReflectionAndRest() {
        // покой: вход стоит - отставание ровно ноль на всех кадрах
        val still = ParamPad(HEAD, "Голова", emptyList(), PadAxis("X", 2, value = 0.8f), PadAxis("Y", 2, value = 0.5f))
        for (v in lags(24, 30, group(), still)) assertEquals(0f, v, 0f)
        // вход вправо (+X) - звено отстаёт влево (минус), потом догоняет и качается
        val l = lags(24, 60, group())
        assertTrue(l[3] < 0f)
        assertTrue("качается через ноль", l.drop(6).any { it > 0f })
        // вверх (+Y, v -> 1 - верх) - отстаёт вниз
        val up = ParamPad(HEAD, "Голова", emptyList(), PadAxis("X", 2, value = 0.5f),
            PadAxis("Y", 2, value = 0.5f, keys = listOf(PadKey(0, 0.5f, PadEase.LINEAR), PadKey(6, 1f, PadEase.LINEAR))))
        val e = PhysEval()
        assertTrue(e.lagAt(listOf(up, hair), listOf(group()), 24, 3, 0, 0, 1) < 0f)
        // «Отражение» выхода - добавка в обратную сторону, на ту же величину
        val a = PadDrive(); val b = PadDrive()
        PhysEval().drive(listOf(head(), hair), listOf(group(scale = 1f)), 24, 4, a)
        PhysEval().drive(listOf(head(), hair), listOf(group(scale = -1f)), 24, 4, b)
        assertEquals(a.u(hair, 4f) - 0.5f, -(b.u(hair, 4f) - 0.5f), 1e-5f)
        // «Влияние» 0 - звено не качается
        for (v in lags(24, 30, group(listOf(PhysSeg(influence = 0f))))) assertEquals(0f, v, 1e-6f)
    }

    @Test fun slidersChangeTheSwingAsShown() {
        // «Жёсткость» - частота; «Затухание» - как скоро стихает; «Отклик» - запаздывание; числа строки под ползунками
        assertTrue(PhysMath.freqHz(PhysSeg(stiffness = 0.8f)) > PhysMath.freqHz(PhysSeg(stiffness = 0.2f)))
        assertEquals(PhysMath.F_MIN, PhysMath.freqHz(PhysSeg(stiffness = 0f)), 1e-6f)
        assertEquals(PhysMath.F_MAX, PhysMath.freqHz(PhysSeg(stiffness = 1f)), 1e-6f)
        assertTrue(PhysMath.settleSec(PhysSeg(damping = 0.9f)) < PhysMath.settleSec(PhysSeg(damping = 0.1f)))
        assertTrue(PhysMath.settleSec(PhysSeg(stiffness = 0f, damping = 0f)) <= PhysMath.SETTLE_MAX)
        assertEquals(0f, PhysMath.delaySec(PhysSeg(response = 1f)), 0f)
        assertEquals(PhysMath.TAU_MAX, PhysMath.delaySec(PhysSeg(response = 0f)), 1e-6f)
        // и сам расчёт с этим согласен: мягкое звено качается медленнее, сильнее затухание - тише хвост
        fun crossings(l: FloatArray): Int { var c = 0; for (i in 1 until l.size) if ((l[i - 1] < 0f) != (l[i] < 0f)) c++; return c }
        assertTrue(crossings(lags(60, 240, group(listOf(PhysSeg(0.9f, 0.05f))))) > crossings(lags(60, 240, group(listOf(PhysSeg(0.1f, 0.05f))))))
        val loose = lags(60, 240, group(listOf(PhysSeg(0.5f, 0.05f)))); val tight = lags(60, 240, group(listOf(PhysSeg(0.5f, 0.8f))))
        assertTrue(loose.drop(120).maxOf { abs(it) } > tight.drop(120).maxOf { abs(it) })
        // строка в окне показывает эти числа
        assertTrue(dialog.contains("TRow { SegInfo(s) }"))
        val info = body(dialog, "private fun SegInfo(s: PhysSeg) {")
        for (s in listOf("PhysMath.freqHz(s)", "PhysMath.settleSec(s)", "PhysMath.delaySec(s)", "s.influence")) assertTrue(s, info.contains(s))
    }

    @Test fun noNaNFromBrokenInputsOrState() {
        val bad = PhysSeg(Float.NaN, Float.POSITIVE_INFINITY, -5f, Float.NaN).clean()
        assertTrue(listOf(bad.stiffness, bad.damping, bad.influence, bad.response).all { it.isFinite() })
        val cf = FloatArray(PhysMath.MAX_SEGS * PhysMath.COEF); PhysCore.coef(listOf(bad, bad, bad), cf, 0)
        assertTrue(cf.all { it.isFinite() })
        val st = FloatArray(PhysMath.GROUP_STRIDE)
        PhysCore.reset(st, 0, 3, 0f, 0f)
        st[2] = Float.NaN; st[4] = Float.POSITIVE_INFINITY; st[8] = Float.NaN    // испорченное состояние фильтра и скорости
        for (i in 0 until 120) PhysCore.step(st, 0, cf, 0, 3, if (i % 7 == 0) Float.NaN else 0.3f, Float.NEGATIVE_INFINITY, PhysMath.DT)
        assertTrue(st.all { it.isFinite() })
        for (s in 0 until 3) assertTrue(abs(PhysCore.lag(st, 0, s, 0, 0.3f, 0f)) <= PhysMath.LAG_MAX * 3)
        // вход NaN в «Пробе пальцем» - прежняя точка
        val live = PhysLive(); live.reset(group(), 0.5f, 0.5f)
        for (i in 0 until 30) live.tick(if (i == 10) Float.NaN else 0.6f, Float.NaN, 1f / 60f)
        assertTrue(live.lag(0, 0).isFinite() && live.lag(0, 1).isFinite())
        // огромный размах на выходе - ось в 0..1
        assertEquals(1f, PhysMath.output(0.5f, 1e30f, 3f), 0f)
        assertEquals(0.5f, PhysMath.output(0.5f, Float.NaN, 3f), 0f)
    }

    // ---------------------------------------------------------------- 2. без рывков при смене настроек и длины цепочки

    private fun swing(g: PhysGroup): PhysLive {
        val live = PhysLive(); live.reset(g, 0.5f, 0.5f)
        for (i in 0 until 20) live.tick(0.5f + 0.3f * (i / 20f), 0.5f, 1f / 60f)
        return live
    }

    @Test fun retuneWithoutKicks() {
        // вес входа сменили у стоящей в стороне точки: раньше корень прыгал на следующем шаге и звенья дёргались
        val g = group()
        val live = PhysLive(); live.reset(g, 0.8f, 0.5f)
        for (i in 0 until 60) live.tick(0.8f, 0.5f, 1f / 60f)
        live.retune(g.copy(inX = 2f))
        live.tick(0.8f, 0.5f, 1f / 60f)
        assertTrue("без толчка: ${live.lag(0, 0)}", abs(live.lag(0, 0)) < 1e-3f)
        assertEquals(PhysMath.ctrlRoot(g.copy(inX = 2f), 0.8f, 0.5f, true, 0), live.ctrlX, 1e-6f)
        // «Дыхание» включили - тоже без толчка корня
        live.retune(g.copy(inX = 2f, breath = 0.5f))
        val before = live.lag(0, 0)
        live.tick(0.8f, 0.5f, 1f / 60f)
        assertTrue(abs(live.lag(0, 0) - before) < 0.05f)
        // качание при смене «Жёсткости» продолжается (не сброс в покой)
        val s = swing(g)
        val l0 = s.lag(0, 0)
        assertTrue(abs(l0) > 1e-3f)
        s.retune(g.copy(segs = listOf(PhysSeg(stiffness = 0.7f))))
        assertEquals(l0, s.lag(0, 0), 0f)
        // другая группа - с покоя
        s.retune(group(id = 8))
        assertEquals(0f, s.lag(0, 0), 1e-6f)
    }

    @Test fun chainLengthChangesKeepTheSwing() {
        val g = group()
        val s = swing(g)
        val l0 = s.lag(0, 0); val p0 = s.pos(0, 0)
        s.retune(PhysEdit.addSeg(g))
        assertEquals(2, s.segments)
        assertEquals("первое звено качается дальше", l0, s.lag(0, 0), 0f)
        assertEquals("новое звено - там, где висит последнее", p0, s.pos(1, 0), 1e-6f)
        s.tick(0.8f, 0.5f, 1f / 60f)
        assertTrue(abs(s.lag(1, 0) - l0) < 0.2f)
        // набор с тремя звеньями и обратно к одному - без NaN и без сброса
        s.retune(PhysEdit.preset(g, 2))
        assertEquals(3, s.segments)
        s.retune(PhysEdit.preset(g, 1))
        assertEquals(1, s.segments)
        for (i in 0 until 30) s.tick(0.5f, 0.5f, 1f / 60f)
        assertTrue(s.lag(0, 0).isFinite())
        // ядро: укорачивание ничего не трогает, удлинение - новые звенья в покое на конце цепочки
        val st = FloatArray(PhysMath.GROUP_STRIDE); PhysCore.reset(st, 0, 1, 0.2f, 0.1f)
        st[2 + 6] = 0.3f
        PhysCore.resize(st, 0, 1, 3)
        for (i in 1..2) { assertEquals(0.5f, PhysCore.pos(st, 0, i, 0), 1e-6f); assertEquals(0f, st[2 + i * PhysMath.SEG_STRIDE + 8], 0f) }
    }

    // ---------------------------------------------------------------- 3. dt-кламп, кэш, без выделений памяти

    @Test fun dtClampAfterPausesAndBackground() {
        val live = swing(group())
        val lag = live.lag(0, 0); val steps = live.steps
        // приложение свернули на 5 с: шаг пропускается, качание не дёргается
        assertEquals(0, live.tick(0.8f, 0.5f, 5f))
        assertEquals(lag, live.lag(0, 0), 1e-6f)
        assertEquals(steps, live.steps)
        assertEquals(0, live.tick(0.8f, 0.5f, Float.NaN))
        assertEquals(0, live.tick(0.8f, 0.5f, -1f))
        // медленный кадр (0,2 с) - не длиннее LIVE_MAX_DT, подшаги не длиннее DT
        val n = live.tick(0.8f, 0.5f, 0.2f)
        assertEquals(kotlin.math.ceil(PhysMath.LIVE_MAX_DT / PhysMath.DT - 1e-4f).toInt(), n)
        assertTrue(PhysMath.LIVE_MAX_DT < PhysMath.LIVE_GAP)
        // окно: dt из часов кадра, первый кадр - ноль (PhysLive пропускает)
        assertTrue(dialog.contains("val dt = if (last < 0) 0f else ((t - last) / 1_000_000_000.0).toFloat()"))
    }

    @Test fun cacheAndNoAllocations() {
        val e = PhysEval(); val d = PadDrive()
        val pads = listOf(head(), hair); val list = listOf(group(listOf(PhysSeg(), PhysSeg(), PhysSeg())))
        e.drive(pads, list, 1, 30, d)
        val computed = e.framesComputed
        for (f in 30 downTo 0) e.drive(pads, list, 1, f, d)
        assertEquals("перемотка назад - из кэша (и при fps 1 с 60 подшагами)", computed, e.framesComputed)
        val live = PhysLive(); live.reset(list[0], 0.5f, 0.5f)
        val g2 = list[0].copy(inX = 1.5f)
        val step = Step { i ->
            live.tick(0.5f + 0.2f * ((i % 30) / 30f), 0.5f, 1f / 60f)
            if (i % 50 == 0) live.retune(if (i % 100 == 0) g2 else list[0])
            d.clear(); live.drive(pads, 0f, d)
            e.drive(pads, list, 24, i % 40, d)
            PhysView.pinch(-10f, 120f, 1.5f, 1.6f, 2f, 300f) + PhysDialogLayout.dragCanvas(200f, i.toFloat(), 700f)
        }
        var sink = 0f
        for (i in 0 until 400) sink += step.run(i)
        repeat(32) { allocated() }
        val a = allocated()
        if (a >= 0) {
            for (i in 0 until 400) sink += step.run(i)
            val used = allocated() - a
            assertTrue("выделено $used Б", used < 4096)
        }
        assertTrue(sink.isFinite())
    }

    fun interface Step { fun run(i: Int): Float }
    private val allocBean: Any? = runCatching { Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null) }.getOrNull()
    private val allocMethod = runCatching { Class.forName("com.sun.management.ThreadMXBean").getMethod("getCurrentThreadAllocatedBytes") }.getOrNull()
    private fun allocated(): Long = runCatching { allocMethod!!.invoke(allocBean) as Long }.getOrDefault(-1L)

    // ---------------------------------------------------------------- 4. мини-холст: масштаб, сдвиг, ручка высоты

    @Test fun miniCanvasZoomAndPanBounds() {
        assertEquals(1f, PhysView.zoom(0.3f), 0f); assertEquals(PhysView.MAX_ZOOM, PhysView.zoom(50f), 0f); assertEquals(1f, PhysView.zoom(Float.NaN), 0f)
        // без увеличения сдвига нет; увеличенная картинка закрывает окно - за край пустотой не уводится
        assertEquals(0f, PhysView.clampPan(40f, 1f, 300f), 0f)
        assertEquals(0f, PhysView.clampPan(-40f, 1f, 300f), 0f)
        assertEquals(-300f, PhysView.clampPan(-900f, 2f, 300f), 0f)
        assertEquals(0f, PhysView.clampPan(50f, 2f, 300f), 0f)
        assertEquals(0f, PhysView.clampPan(Float.NaN, 2f, 300f), 0f)
        // щипок: точка под пальцами остаётся на месте
        val pan = PhysView.pinch(0f, 120f, 1f, 2f, 0f, 300f)
        assertEquals(PhysView.content(120f, 0f, 1f), PhysView.content(120f, pan, 2f), 1e-4f)
        val pan2 = PhysView.pinch(pan, 200f, 2f, 3f, 0f, 300f)
        assertEquals(PhysView.content(200f, pan, 2f), PhysView.content(200f, pan2, 3f), 1e-4f)
        // уменьшение до 1 - сдвиг снова ноль; протяжка двигает в пределах
        assertEquals(0f, PhysView.pinch(pan2, 150f, 3f, 0.5f, 0f, 300f), 0f)
        assertEquals(PhysView.clampPan(pan - 30f, 2f, 300f), PhysView.pinch(pan, 120f, 2f, 2f, -30f, 300f), 1e-4f)
        // окно: масштаб - свойствами слоя (кадр мини-холста не перерисовывается), сброс двойным тапом и «1:1»
        for (s in listOf("detectTransformGestures { c, pan, z, _ ->", "transformOrigin = TransformOrigin(0f, 0f)",
                "scaleX = zoom; scaleY = zoom; translationX = panX; translationY = panY", "detectTapGestures(onDoubleTap = { c ->",
                "if (zoomed) ModeChip(\"1:1\"", "derivedStateOf { zoom > PhysView.ZOOMED }"))
            assertTrue(s, dialog.contains(s))
        // «Проба пальцем»: схема забирает касание (consume) - щипок мини-холста с ней не спорит
        val chain = body(dialog, "private fun ChainView(")
        assertTrue(chain.contains("put(down.position.x, down.position.y); down.consume()") && chain.contains("put(c.position.x, c.position.y); c.consume()"))
        // схема читает кадр, такт и точку входа при рисовании (лямбды), не в композиции
        assertTrue(chain.contains("frameOf: () -> Int") && chain.contains("tickOf: () -> Int") && chain.contains("val redraw = tickOf()"))
        assertTrue(dialog.contains("ChainView(g, input, { frame }, live, demo, { liveU }, { liveV }, phys, vm, { tick },"))
        // жесты мини-холста не трогают модель: ни правок, ни пересборки сцены
        val canvas = dialog.substring(dialog.indexOf("val canvasView = @Composable"), dialog.indexOf("val timeline = @Composable"))
        assertFalse(canvas.contains("padPhysEdit") || canvas.contains("pushScene") || canvas.contains("padPhysPreview("))
    }

    @Test fun canvasHeightHandle() {
        for (h in listOf(360f, 480f, 640f, 800f, 1000f)) {
            val g = CurveEditorLayout.plan(380f, h).graphHeightDp
            // без ручки - как в 0.8.27
            assertEquals(PhysDialogLayout.stackCanvas(g, h), PhysDialogLayout.canvasHeight(PhysDialogLayout.AUTO, g, h), 0f)
            // в пределах: мини-холст не меньше USER_MIN, под ним всегда таймлайн, ручка и полоска настроек
            val max = PhysDialogLayout.userMax(h)
            assertTrue(max + PhysDialogLayout.TIMELINE_DP + PhysDialogLayout.HANDLE_DP + PhysDialogLayout.USER_MIN_SETTINGS_DP <= h + 0.5f || max == PhysDialogLayout.USER_MIN_CANVAS_DP)
            assertEquals(max, PhysDialogLayout.canvasHeight(5000f, g, h), 0f)
            assertEquals(PhysDialogLayout.USER_MIN_CANVAS_DP, PhysDialogLayout.canvasHeight(10f, g, h), 0f)
            assertEquals(max, PhysDialogLayout.dragCanvas(200f, 9999f, h), 0f)
            assertEquals(PhysDialogLayout.USER_MIN_CANVAS_DP, PhysDialogLayout.dragCanvas(200f, -9999f, h), 0f)
        }
        assertEquals(250f, PhysDialogLayout.dragCanvas(200f, 50f, 800f), 0f)
        assertEquals(200f, PhysDialogLayout.dragCanvas(200f, Float.NaN, 800f), 0f)
        assertEquals(PhysDialogLayout.stackCanvas(300f, 700f), PhysDialogLayout.canvasHeight(Float.NaN, 300f, 700f), 0f)
        // окно: ручка под мини-холстом, высота во время протяжки - своя, в модель - когда палец отпущен
        for (s in listOf("CanvasHeightHandle(", "dragCanvasH = PhysDialogLayout.dragCanvas(h0, dy, boxH.value)",
                "vm.padSetPhysCanvasH(dragCanvasH); dragCanvasH = -1f", "vm.padSetPhysCanvasH(PhysDialogLayout.AUTO)",
                "PhysDialogLayout.canvasHeight(userCanvasH, plan.graphHeightDp, boxH.value)"))
            assertTrue(s, dialog.contains(s))
        // высота - только вид: без Undo, без «изменён», без пересборки сцены
        val set = body(vm, "    fun padSetPhysCanvasH(dp: Float) {").substringBefore("\n    }\n")
        assertFalse(set.contains("checkpoint(") || set.contains("markDirty()") || set.contains("pushScene()"))
    }

    // ---------------------------------------------------------------- 5. ручки цветом темы

    @Test fun gripsUseThemeColorsLikeTheTimelineHandle() {
        val grip = body(overlay, "private fun PadGrip(")
        assertFalse("без ярко-белого", grip.contains("Color.White") || grip.contains("0x99000000"))
        assertTrue(grip.contains("MaterialTheme.colorScheme.outline") && grip.contains("MaterialTheme.colorScheme.primary"))
        assertTrue(grip.contains("look.BAR_THICK_DP.dp.toPx()") && grip.contains("look.BAR_LEN_DP.dp.toPx()"))
        val handle = body(dialog, "private fun CanvasHeightHandle(")
        assertTrue(handle.contains("MaterialTheme.colorScheme.outline") && handle.contains("ResizeLook.BAR_LEN_DP.dp") && handle.contains("ResizeLook.BAR_THICK_DP.dp"))
        assertFalse(handle.contains("Color.White"))
        // те же размеры и цвет, что у хвата над нижним таймлайном
        val shell = kt("ui/shell/EditorShell.kt")
        assertTrue(shell.contains("Box(Modifier.width(44.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.outline))"))
        assertEquals(44f, ResizeLook.BAR_LEN_DP, 0f); assertEquals(4f, ResizeLook.BAR_THICK_DP, 0f)
    }

    // ---------------------------------------------------------------- 6. Undo/Redo и «.tsproj»

    @Test fun undoAndTsprojCompatible() {
        assertTrue(vm.contains("checkpoint(\"pad-phys-\$id-\$key\", force = !merge)"))
        assertTrue(vm.contains("physics = _padPhys.value") && vm.contains("snap.physics?.let { _padPhys.value = it }"))
        // новые состояния окна - не в проекте
        val json = kt("domain/project/PadPhysicsJson.kt") + kt("domain/project/ParamPadJson.kt") + kt("domain/project/ProjectJson.kt")
        assertFalse(json.contains("CanvasH") || json.contains("zoom\"") || json.contains("panX"))
        // проект 0.8.25 (без «Типов» и «Дыхания») и 0.8.27 (с ними) открываются как прежде
        val old = PadPhysicsJson.fromJson(MiniJson.parse("""[{"id":3,"n":"Старая","in":1,"ix":1.0,"iy":1.0,"s":[[0.4,0.3,1.0,1.0]],"o":[[2,0,0,-1,1.0]]}]"""), setOf(HEAD, HAIR))
        assertEquals(1, old.size); assertEquals(PhysSeg(0.4f, 0.3f, 1f, 1f), old[0].segs[0]); assertEquals(0f, old[0].breath, 0f)
        val g = group(listOf(PhysSeg(0.2f, 0.6f, 1.5f, 0.8f), PhysSeg(), PhysSeg(0.9f, 1f, 2f, 0f))).copy(inXDir = 1, breath = -0.4f, breathDir = 0, breathRate = 30f)
        val back = PadPhysicsJson.fromJson(MiniJson.parse(MiniJson.stringify(PadPhysicsJson.toJson(listOf(g)))), setOf(HEAD, HAIR))
        assertEquals(g, back[0])
        // правки длины цепочки и наборы - чистые функции (Undo хранит списки целиком)
        assertEquals(g.segs.size - 1, PhysEdit.removeSeg(g, 1).segs.size)
        assertTrue(PhysEdit.preset(g, 0).segs.all { it == it.clean() })
    }

    @Test fun versionTranslationsAndDocs() {
        val gradle = file("build.gradle.kts").readText()
        assertTrue(Regex("versionCode = (\\d+)").find(gradle)!!.groupValues[1].toInt() >= 109)
        assertTrue(Regex("versionName = \"0\\.8\\.(\\d+)\"").find(gradle)!!.groupValues[1].toInt() >= 29)
        val ru = file("../tools/i18n/pairs2.py").readText()
        val zh = file("../tools/i18n/pairs_zh.py").readText(); val ja = file("../tools/i18n/pairs_ja.py").readText()
        for ((r, en) in listOf("Два пальца - масштаб, двойной тап - сброс" to "Two fingers - zoom, double tap - reset", "Сбросить масштаб" to "Reset zoom",
                "Высота мини-холста: потяните вверх или вниз, двойной тап - как было" to "Mini canvas height: drag up or down, double tap - default",
                "стихает за" to "settles in", "без запаздывания" to "no delay", "запаздывание" to "delay", "размах" to "amplitude", "Гц" to "Hz")) {
            assertTrue(r, ru.contains("\n$r|$en\n"))
            assertTrue(en, zh.contains("\n$en|")); assertTrue(en, ja.contains("\n$en|"))
        }
        assertTrue(file("src/main/res/values-zh-rCN/strings.xml").readText().contains("重置缩放"))
        assertTrue(file("src/main/res/values-ja/strings.xml").readText().contains("ズームをリセット"))
        assertTrue(file("src/main/res/values-en/strings.xml").readText().contains(">Reset zoom<"))
        for (d in listOf("docs/CHANGELOG_RU.md", "docs/RELEASE_NOTES_RU.md", "docs/SPRINT_SETTINGS_RU.md", "docs/testing/TESTING_GUIDE_RU.md"))
            assertTrue(d, file("../$d").readText().contains("0.8.29"))
    }
}
