package com.vibetoon

import com.vibetoon.domain.anim.Mesh
import com.vibetoon.domain.anim.PadAxis
import com.vibetoon.domain.anim.PadDrive
import com.vibetoon.domain.anim.PadEase
import com.vibetoon.domain.anim.PadKey
import com.vibetoon.domain.anim.PadTarget
import com.vibetoon.domain.anim.ParamPad
import com.vibetoon.domain.anim.ParamPadRig
import com.vibetoon.domain.anim.PhysCore
import com.vibetoon.domain.anim.PhysEdit
import com.vibetoon.domain.anim.PhysEval
import com.vibetoon.domain.anim.PhysFrames
import com.vibetoon.domain.anim.PhysGroup
import com.vibetoon.domain.anim.PhysLive
import com.vibetoon.domain.anim.PhysMath
import com.vibetoon.domain.anim.PhysOut
import com.vibetoon.domain.anim.PhysPreview
import com.vibetoon.domain.anim.PhysPreviewLayer
import com.vibetoon.domain.anim.PhysSeg
import com.vibetoon.domain.project.PadPhysicsJson
import com.vibetoon.domain.project.ProjectData
import com.vibetoon.domain.project.ProjectJson
import com.vibetoon.domain.project.ProjectMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 0.8.25 (Бета): упрощённая физика 2D-контроллеров (вход -> цепочка 1-3 звеньев -> выходы на оси других контроллеров).
 * Проверяется: отдельные оси, диагонали и углы, знак Y (верх площадки = вверх, без переворота), цепочка, кэш расчёта и
 * отсутствие выделений памяти в кадре, защита от большого dt, .tsproj, Undo/Redo и подключение к холсту и экспорту.
 */
class Release0825Test {
    private fun file(path: String): File = File(path).takeIf { it.exists() } ?: File("../$path").takeIf { it.exists() } ?: File("app/$path")
    private val vm by lazy { file("src/main/java/com/vibetoon/ui/MainViewModel.kt").readText() }
    private val dialog by lazy { file("src/main/java/com/vibetoon/ui/PadPhysicsDialog.kt").readText() }

    private val FPS = 24
    private val HEAD = 1
    private val HAIR = 2

    /** Ось с ключами: кадр 0 - центр, кадр [at] - [to] (линейно, чтобы ускорения были в начале и в конце). */
    private fun axis(to: Float, at: Int = 6): PadAxis =
        if (to == 0.5f) PadAxis("A", 2, value = 0.5f) else PadAxis("A", 2, value = 0.5f, keys = listOf(PadKey(0, 0.5f, PadEase.LINEAR), PadKey(at, to)))

    private fun head(u: Float, v: Float, at: Int = 6) = ParamPad(HEAD, "Голова", emptyList(), axis(u, at), axis(v, at))
    private fun hair() = ParamPad(HAIR, "Волосы", emptyList(), PadAxis("X", 2, value = 0.5f), PadAxis("Y", 2, value = 0.5f))

    private fun group(segs: List<PhysSeg> = listOf(PhysSeg()), scale: Float = 1f, seg: Int = -1) =
        PhysGroup(1, "Физика 1", HEAD, segs, listOf(PhysOut(HAIR, 0, 0, seg, scale), PhysOut(HAIR, 1, 1, seg, scale)))

    /** Отставание (X, Y) последнего звена по кадрам 0..[n]. */
    private fun lags(pads: List<ParamPad>, g: PhysGroup, n: Int, fps: Int = FPS): Array<FloatArray> {
        val e = PhysEval()
        val list = listOf(g)
        return Array(n + 1) { f -> floatArrayOf(e.lagAt(pads, list, fps, f, 0, g.segs.size - 1, 0), e.lagAt(pads, list, fps, f, 0, g.segs.size - 1, 1)) }
    }

    // ---------------------------------------------------------------- оси, диагонали, углы, знак Y

    @Test fun rootSignMatchesPad() {
        // площадка контроллера: v = 1 - верх; физика: +Y - вверх; u = 1 - право
        assertEquals(1f, PhysMath.root(1f, 1f), 1e-6f)
        assertEquals(-1f, PhysMath.root(0f, 1f), 1e-6f)
        assertEquals(0f, PhysMath.root(0.5f, 1f), 1e-6f)
        assertEquals(-1f, PhysMath.root(1f, -1f), 1e-6f)   // минус веса - отражение
    }

    @Test fun singleAxisXMovesOnlyX() {
        val l = lags(listOf(head(1f, 0.5f), hair()), group(), 240)
        assertTrue("звено отстаёт против движения", l[3][0] < -1e-3f)
        for (f in l.indices) assertEquals("Y не трогается", 0f, l[f][1], 0f)
        // после остановки - перелёт и затухание
        assertTrue((7..30).any { l[it][0] > 1e-3f })
        assertEquals(0f, l[240][0], 1e-3f)
    }

    @Test fun singleAxisYMovesOnlyYAndSignIsNotFlipped() {
        val lx = lags(listOf(head(1f, 0.5f), hair()), group(), 60)
        val ly = lags(listOf(head(0.5f, 1f), hair()), group(), 60)
        for (f in ly.indices) {
            assertEquals(0f, ly[f][0], 0f)
            // вверх (+Y) - точно как вправо (+X): тот же знак и та же величина
            assertEquals(lx[f][0], ly[f][1], 0f)
        }
        assertTrue("вход вверх - прядь отстаёт вниз", ly[3][1] < -1e-3f)
    }

    @Test fun diagonalIsSumOfAxes() {
        val d = lags(listOf(head(1f, 1f), hair()), group(), 60)
        val x = lags(listOf(head(1f, 0.5f), hair()), group(), 60)
        for (f in d.indices) {
            assertEquals(x[f][0], d[f][0], 0f)
            assertEquals(d[f][0], d[f][1], 0f)
        }
    }

    @Test fun cornersKeepSigns() {
        for (u in floatArrayOf(0f, 1f)) for (v in floatArrayOf(0f, 1f)) {
            val l = lags(listOf(head(u, v), hair()), group(), 4)
            assertEquals("угол ($u, $v): X", -Math.signum(u - 0.5f), Math.signum(l[3][0]), 0f)
            assertEquals("угол ($u, $v): Y", -Math.signum(v - 0.5f), Math.signum(l[3][1]), 0f)
            assertEquals("угол ($u, $v): |X| = |Y|", kotlin.math.abs(l[3][0]), kotlin.math.abs(l[3][1]), 1e-6f)
        }
    }

    @Test fun outputsGoToPadAxesWithSameYSign() {
        // вход в правый верхний угол: во время разгона прядь - влево и вниз (v < 0.5 - ниже центра площадки)
        val pads = listOf(head(1f, 1f), hair())
        val d = PadDrive()
        assertTrue(PhysEval().drive(pads, listOf(group()), FPS, 3, d))
        val h = pads[1]
        assertTrue(d.u(h, 3f) < 0.5f)
        assertTrue(d.v(h, 3f) < 0.5f)
        assertFalse("вход физикой не переписывается", d.has(HEAD))
        // множитель −1 - зеркально
        val m = PadDrive()
        PhysEval().drive(pads, listOf(group(scale = -1f)), FPS, 3, m)
        assertEquals(1f - d.u(h, 3f), m.u(h, 3f), 1e-5f)
        assertEquals(1f - d.v(h, 3f), m.v(h, 3f), 1e-5f)
        assertEquals(0.5f + 0.5f * 0.7f, PhysMath.output(0.5f, 0.7f, 1f), 1e-6f)
        assertEquals(1f, PhysMath.output(0.9f, 3f, 1f), 0f)   // в пределах оси
    }

    // ---------------------------------------------------------------- цепочка, жёсткость, затухание, отклик

    @Test fun chainOfThreeAndSegmentChoice() {
        val pads = listOf(head(1f, 0.5f), hair())
        val segs = listOf(PhysSeg(), PhysSeg(), PhysSeg())
        val e = PhysEval(); val list = listOf(group(segs))
        var peak0 = 0f; var peak2 = 0f
        for (f in 0..48) {
            peak0 = maxOf(peak0, kotlin.math.abs(e.lagAt(pads, list, FPS, f, 0, 0, 0)))
            peak2 = maxOf(peak2, kotlin.math.abs(e.lagAt(pads, list, FPS, f, 0, 2, 0)))
        }
        assertTrue("конец цепочки качается сильнее начала: $peak2 > $peak0", peak2 > peak0)
        val first = PadDrive(); val last = PadDrive()
        PhysEval().drive(pads, listOf(group(segs, seg = 0)), FPS, 10, first)
        PhysEval().drive(pads, listOf(group(segs, seg = -1)), FPS, 10, last)
        assertTrue(kotlin.math.abs(first.u(pads[1], 10f) - last.u(pads[1], 10f)) > 1e-4f)
        // убрать звено: выходы на него - на последнее, следующие сдвигаются
        val g = PhysGroup(1, "g", HEAD, segs, listOf(PhysOut(HAIR, 0, 0, 1), PhysOut(HAIR, 0, 0, 2), PhysOut(HAIR, 0, 0, 0)))
        val r = PhysEdit.removeSeg(g, 1)
        assertEquals(2, r.segs.size)
        assertEquals(listOf(-1, 1, 0), r.outs.map { it.seg })
        val one = g.copy(segs = listOf(PhysSeg()))
        assertSame("одно звено остаётся всегда", one, PhysEdit.removeSeg(one, 0))
        assertEquals(PhysMath.MAX_SEGS, PhysEdit.addSeg(g).segs.size)
    }

    @Test fun dampingStiffnessAndResponse() {
        val pads = listOf(head(1f, 0.5f), hair())
        fun overshoot(s: PhysSeg): Float { val l = lags(pads, group(listOf(s)), 72); return (6..72).maxOf { l[it][0] } }
        assertTrue(overshoot(PhysSeg(damping = 0.9f)) < overshoot(PhysSeg(damping = 0.1f)))
        // медленный отклик - звено отстаёт сильнее в начале
        val fast = lags(pads, group(listOf(PhysSeg(response = 1f))), 6)
        val slow = lags(pads, group(listOf(PhysSeg(response = 0f))), 6)
        assertTrue(kotlin.math.abs(slow[4][0]) > kotlin.math.abs(fast[4][0]))
        // жёсткость - частота: мягкое звено возвращается позже
        fun firstCross(s: PhysSeg): Int { val l = lags(pads, group(listOf(s)), 120); return (7..120).first { l[it][0] > 0f } }
        assertTrue(firstCross(PhysSeg(stiffness = 0.1f)) > firstCross(PhysSeg(stiffness = 0.9f)))
        assertTrue(PhysMath.omega(PhysSeg(stiffness = 1f)) * PhysMath.DT < 2f)   // устойчивость полунеявного шага
    }

    @Test fun disabledOrBrokenGroupsDoNothing() {
        val pads = listOf(head(1f, 1f), hair())
        val d = PadDrive()
        assertFalse(PhysEval().drive(pads, listOf(group().copy(enabled = false)), FPS, 3, d))
        assertFalse(PhysEval().drive(pads, listOf(group().copy(input = 99)), FPS, 3, d))
        assertFalse(PhysEval().drive(pads, listOf(group().copy(outs = emptyList())), FPS, 3, d))
        assertFalse(PhysEval().drive(pads, emptyList(), FPS, 3, d))
        assertEquals(0, d.size)
        // выход на вторую ось у контроллера с одной осью - пропуск
        val oneAxis = ParamPad(HAIR, "h", emptyList(), PadAxis("X", 2, value = 0.5f), PadAxis("Y", 0))
        assertTrue(PhysEval().drive(listOf(pads[0], oneAxis), listOf(group()), FPS, 3, d))
        assertEquals(1, d.size)
        assertEquals(0f, d.v(oneAxis, 3f), 0f)
    }

    // ---------------------------------------------------------------- кэш, детерминизм, большой dt

    @Test fun scrubbingIsCacheLookupAndDeterministic() {
        val pads = listOf(head(1f, 0f, at = 12), hair())
        val list = listOf(group(listOf(PhysSeg(), PhysSeg())))
        val e = PhysEval()
        val d = PadDrive()
        e.drive(pads, list, FPS, 100, d)
        assertEquals(101L, e.framesComputed)
        val atBack = PadDrive().also { e.drive(pads, list, FPS, 50, it) }
        assertEquals("назад - из кэша", 101L, e.framesComputed)
        e.drive(pads, list, FPS, 100, d)
        assertEquals(101L, e.framesComputed)
        // тот же кадр у нового расчёта (по одному кадру подряд) - те же числа
        val step = PhysEval(); val s = PadDrive()
        for (f in 0..50) step.drive(pads, list, FPS, f, s)
        assertEquals(atBack.u(pads[1], 50f), s.u(pads[1], 50f), 0f)
        assertEquals(atBack.v(pads[1], 50f), s.v(pads[1], 50f), 0f)
        // скачок плейхеда далеко вперёд = последовательный расчёт (большого dt нет)
        val jump = PhysEval(); val j = PadDrive()
        jump.drive(pads, list, FPS, 0, j); jump.drive(pads, list, FPS, 2000, j)
        val seq = PhysEval(); val q = PadDrive()
        for (f in 0..2000) seq.drive(pads, list, FPS, f, q)
        assertEquals(q.u(pads[1], 2000f), j.u(pads[1], 2000f), 0f)
    }

    @Test fun cacheResetsOnlyWhenMotionChanges() {
        val h = head(1f, 1f); val hr = hair()
        val g = group()
        val e = PhysEval(); val d = PadDrive()
        e.drive(listOf(h, hr), listOf(g), FPS, 30, d)
        val r0 = e.resets
        // выходы (множитель) и имя - движение то же
        e.drive(listOf(h, hr), listOf(g.copy(name = "x", outs = listOf(PhysOut(HAIR, 0, 0, -1, 2f)))), FPS, 30, d)
        // правка выходного контроллера (новый объект, оси входа те же)
        e.drive(listOf(h, ParamPad(HAIR, "Волосы 2", emptyList(), hr.x, hr.y)), listOf(g), FPS, 30, d)
        assertEquals(r0, e.resets)
        // звено, ключи входа, fps - сброс
        e.drive(listOf(h, hr), listOf(g.copy(segs = listOf(PhysSeg(stiffness = 0.9f)))), FPS, 30, d)
        assertEquals(r0 + 1, e.resets)
        e.drive(listOf(head(0f, 1f), hr), listOf(g.copy(segs = listOf(PhysSeg(stiffness = 0.9f)))), FPS, 30, d)
        assertEquals(r0 + 2, e.resets)
        e.drive(listOf(head(0f, 1f), hr), listOf(g.copy(segs = listOf(PhysSeg(stiffness = 0.9f)))), 30, 30, d)
        assertEquals(r0 + 3, e.resets)
    }

    @Test fun substepsAndCacheLimits() {
        assertEquals(1, PhysMath.substeps(60))
        assertEquals(3, PhysMath.substeps(24))
        assertEquals(2, PhysMath.substeps(30))
        assertEquals(5, PhysMath.substeps(12))
        assertEquals(1, PhysMath.substeps(240))
        // 0.8.29: шаг расчёта не длиннее DT и при fps 1 (раньше - не больше 8 подшагов, шаг до 1/8 с)
        assertEquals(60, PhysMath.substeps(1))
        assertEquals(PhysMath.MAX_SUB_TIMELINE, PhysMath.substeps(1))
        assertEquals(PhysMath.MAX_FRAMES, PhysMath.maxFrames(6))
        assertTrue(PhysMath.maxFrames(PhysMath.MAX_GROUPS * PhysMath.MAX_SEGS * 2) * PhysMath.MAX_GROUPS * PhysMath.MAX_SEGS * 2 <= PhysMath.MAX_CACHE_FLOATS)
    }

    @Test fun framesMemoServesEveryLayerOfOneFrame() {
        val pads = listOf(head(1f, 1f), hair())
        val list = listOf(group())
        val pf = PhysFrames()
        val a = pf.at(pads, list, FPS, 5)
        val b = pf.at(pads, list, FPS, 5)
        assertSame(a, b)
        assertEquals(1L, pf.builds)
        pf.at(pads, list, FPS, 6)
        assertEquals(2L, pf.builds)
        // контроллер, открытый для правки форм, физика не двигает
        assertNull(pf.at(pads, list, FPS, 6, skip = HAIR))
        // экспорт - своя запись (другой поток)
        assertNotSame(pf.fresh(pads, list, FPS, 6), pf.fresh(pads, list, FPS, 6))
        assertNull(pf.at(pads, emptyList(), FPS, 6))
    }

    @Test fun liveClampsDtAndSkipsPauses() {
        val g = group()
        val l = PhysLive()
        l.reset(g, 0.5f, 0.5f)
        assertEquals(4, l.tick(0.6f, 0.5f, 0.2f))   // 0.2 с -> не больше 1/15 с, по 1/60 с
        assertEquals(1, l.tick(0.6f, 0.5f, 1f / 60f))
        val before = l.lag(0, 0)
        // пауза: вход телепортировался - цепочка переехала с ним, без толчка
        assertEquals(0, l.tick(1f, 1f, 5f))
        assertEquals(before, l.lag(0, 0), 1e-6f)
        assertEquals(0, l.tick(1f, 1f, Float.NaN))
        l.tick(1f, 1f, 1f / 60f)
        assertTrue(kotlin.math.abs(l.lag(0, 0)) < kotlin.math.abs(before) + 0.05f)
        assertTrue(l.lag(0, 1).isFinite())
    }

    @Test fun brokenNumbersNeverExplode() {
        val st = FloatArray(PhysMath.GROUP_STRIDE); val cf = FloatArray(PhysMath.COEF)
        PhysCore.coef(listOf(PhysSeg()), cf, 0)
        PhysCore.reset(st, 0, 1, 0f, 0f)
        PhysCore.step(st, 0, cf, 0, 1, Float.NaN, Float.POSITIVE_INFINITY, PhysMath.DT)
        PhysCore.step(st, 0, cf, 0, 1, 1e30f, -1e30f, PhysMath.DT)
        for (v in st) assertTrue(v.isFinite())
        assertTrue(kotlin.math.abs(st[2 + 6]) <= PhysMath.LAG_MAX)
        val c = PhysGroup(1, "n".repeat(200), 1, List(9) { PhysSeg(Float.NaN, -3f, 99f, 7f) }, List(20) { PhysOut(2, 5, 9, 50, 1e9f) }, Float.NaN, 9f).clean()
        assertEquals(PhysMath.MAX_SEGS, c.segs.size)
        assertEquals(PhysMath.MAX_OUTS, c.outs.size)
        assertEquals(PhysMath.MAX_NAME, c.name.length)
        assertEquals(0.45f, c.segs[0].stiffness, 0f); assertEquals(0f, c.segs[0].damping, 0f)
        assertEquals(PhysMath.MAX_INFLUENCE, c.segs[0].influence, 0f); assertEquals(1f, c.segs[0].response, 0f)
        assertEquals("неверная ось - X", 0, c.outs[0].axis); assertEquals(0, c.outs[0].comp); assertEquals(PhysMath.MAX_SEGS - 1, c.outs[0].seg)
        assertEquals(PhysMath.MAX_SCALE, c.outs[0].scale, 0f)
        assertEquals(1f, c.inX, 0f); assertEquals(PhysMath.MAX_IN, c.inY, 0f)
    }

    // ---------------------------------------------------------------- без выделений памяти в кадре

    // через отражение: в classpath модульных тестов Android (android.jar) нет java.lang.management, а JVM тестов его даёт
    private val allocBean: Any? = runCatching { Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null) }.getOrNull()
    private val allocMethod = runCatching { Class.forName("com.sun.management.ThreadMXBean").getMethod("getCurrentThreadAllocatedBytes") }.getOrNull()
    private fun allocated(): Long = runCatching { allocMethod!!.invoke(allocBean) as Long }.getOrDefault(-1L)

    /** Шаг замера с примитивным Int (обычная лямбда (Int) -> Unit упаковывала бы номер в Integer). */
    fun interface Step { fun run(i: Int) }

    /** Байты, выделенные [block] за [n] повторов (−1 - JVM не умеет считать; тогда проверка не выполняется). */
    private fun allocs(n: Int, block: Step): Long {
        for (i in 0 until n) block.run(i)   // разогрев (JIT, ёмкости буферов)
        allocated(); allocated()
        val a = allocated()
        if (a < 0) return -1
        for (i in 0 until n) block.run(i)
        return allocated() - a
    }

    @Test fun noAllocationsPerFrame() {
        val pads = listOf(head(1f, 0f, at = 12), hair().let { h -> ParamPad(h.id, h.name, listOf(shapeTarget()), h.x, h.y) })
        val list = listOf(group(listOf(PhysSeg(), PhysSeg())))
        // таймлайн: протяжка по посчитанным кадрам + запись осей холста
        val pf = PhysFrames()
        pf.at(pads, list, FPS, 400)
        val scrub = allocs(5000) { i -> pf.at(pads, list, FPS, i % 400) }
        val live = PhysLive().also { it.reset(list[0], 0.5f, 0.5f) }
        val d = PadDrive()
        val liveB = allocs(5000) { i -> live.tick(0.5f + (i % 50) / 100f, 0.5f, 1f / 60f); d.clear(); live.drive(pads, 0f, d) }
        // мини-холст: вершины слоя с формой контроллера под физикой
        val pv = PhysPreview(listOf(PhysPreviewLayer(10, mesh(), floatArrayOf(0f, 0f, 100f, 0f, 100f, 100f, 0f, 100f), null)))
        pv.layout(300f, 200f)
        val rig = ParamPadRig()
        val prev = allocs(5000) { i -> pf.eval.drive(pads, list, FPS, i % 400, d); pv.update(pads, rig, (i % 400).toFloat(), d) }
        if (scrub >= 0) {
            assertTrue("протяжка: $scrub байт", scrub < 4096)
            assertTrue("живое качание: $liveB байт", liveB < 4096)
            assertTrue("мини-холст: $prev байт", prev < 4096)
        }
        assertTrue(pv.updates >= 5000)
    }

    private fun mesh() = Mesh(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f), intArrayOf(0, 1, 2, 1, 3, 2))

    /** Слой 10 с сеткой из 4 вершин: в правом узле X - сдвиг вправо, в левом - влево. */
    private fun shapeTarget(): PadTarget {
        val shapes = arrayOfNulls<FloatArray>(9)
        shapes[3] = FloatArray(8) { if (it % 2 == 0) -0.2f else 0f }
        shapes[4] = FloatArray(8)
        shapes[5] = FloatArray(8) { if (it % 2 == 0) 0.2f else 0f }
        return PadTarget(10, 4, shapes.toList())
    }

    @Test fun rigUsesDrivenValuesForShapes() {
        val hairPad = ParamPad(HAIR, "Волосы", listOf(shapeTarget()), PadAxis("X", 2, value = 0.5f), PadAxis("Y", 2, value = 0.5f))
        val pads = listOf(head(1f, 0.5f), hairPad)
        val d = PadDrive()
        assertTrue(PhysEval().drive(pads, listOf(group()), FPS, 3, d))
        val rig = ParamPadRig()
        val got = rig.delta(pads, 10, 4, 3f, d)!!.copyOf()
        val want = ParamPadRig.deltaOf(hairPad, 10, d.u(hairPad, 3f), d.v(hairPad, 3f), 4)
        for (k in want.indices) assertEquals(want[k], got[k], 1e-6f)
        assertTrue("прядь качнулась влево", got[0] < 0f)
        // экспорт (sumOf) - те же числа
        val exp = ParamPadRig.sumOf(pads, 10, 4, 3f, d)!!
        for (k in want.indices) assertEquals(want[k], exp[k], 1e-6f)
        // без записи - как раньше (по ключам: центр, ноль)
        assertTrue(ParamPadRig.sumOf(pads, 10, 4, 3f)!!.all { it == 0f })
        // мини-холст сдвигает вершины так же
        val pv = PhysPreview(listOf(PhysPreviewLayer(10, mesh(), floatArrayOf(0f, 0f, 100f, 0f, 100f, 100f, 0f, 100f), null)))
        pv.layout(200f, 200f)
        pv.update(pads, ParamPadRig(), 3f, null); val x0 = pv.layers[0].pos[0]
        pv.update(pads, ParamPadRig(), 3f, d); val x1 = pv.layers[0].pos[0]
        assertTrue(x1 < x0)
    }

    @Test fun previewTexturesFollowLetterboxedThumb() {
        // слой 200×100: миниатюра вписана по ширине, по высоте - полоса по центру (как Renderer::layerThumb)
        val l = PhysPreviewLayer(1, null, floatArrayOf(0f, 0f, 200f, 0f, 200f, 100f, 0f, 100f), null)
        assertEquals(2f, l.aspect, 1e-5f)
        l.texFor(100)
        assertEquals(0f, l.tex[0], 1e-4f); assertEquals(25f, l.tex[1], 1e-4f)
        assertEquals(100f, l.tex[4], 1e-4f); assertEquals(75f, l.tex[5], 1e-4f)
        assertEquals(6, l.idx.size)
    }

    // ---------------------------------------------------------------- правки, .tsproj, Undo/Redo

    @Test fun editsAndPrune() {
        val pads = listOf(head(1f, 1f), hair())
        val a = PhysEdit.add(emptyList(), pads, HEAD, HAIR, "Физика 1")!!
        assertEquals(1, a.size)
        assertEquals(listOf(0, 1), a[0].outs.map { it.axis })
        assertNull(PhysEdit.add(a, pads, 99, HAIR, "x"))
        val full = (1..PhysMath.MAX_GROUPS).fold(emptyList<PhysGroup>()) { acc, _ -> PhysEdit.add(acc, pads, HEAD, HAIR, "g")!! }
        assertNull(PhysEdit.add(full, pads, HEAD, HAIR, "g"))
        assertEquals((1..PhysMath.MAX_GROUPS).toList(), full.map { it.id })
        assertSame(a, PhysEdit.update(a, a[0].id) { it })
        val u = PhysEdit.update(a, a[0].id) { it.copy(inX = 5f, id = 77) }
        assertEquals(PhysMath.MAX_IN, u[0].inX, 0f); assertEquals(a[0].id, u[0].id)
        // удалили выходной контроллер - выходы на него ушли; удалили вход - группа ушла
        assertTrue(PhysEdit.prune(a, setOf(HEAD))[0].outs.isEmpty())
        assertTrue(PhysEdit.prune(a, setOf(HAIR)).isEmpty())
        assertSame(a, PhysEdit.prune(a, setOf(HEAD, HAIR)))
        assertEquals(3, PhysEdit.preset(a[0], 2).segs.size)
        assertTrue(PhysEdit.remove(a, a[0].id).isEmpty())
    }

    @Test fun tsprojRoundTrip() {
        val pads = listOf(head(1f, 1f), hair())
        val g = PhysGroup(3, "Чёлка", HEAD, listOf(PhysSeg(0.2f, 0.4f, 1.5f, 0.7f), PhysSeg()),
            listOf(PhysOut(HAIR, 1, 0, 0, -1.5f), PhysOut(HAIR, 0, 1, -1, 0.5f)), inX = -1f, inY = 0.5f, enabled = false)
        val meta = ProjectMeta("p", "n", 100, 100, durationFrames = 48)
        val text = ProjectJson.encode(ProjectData(meta, paramPads = pads, padPhysics = listOf(g)))
        assertTrue(text.contains(PadPhysicsJson.KEY))
        val back = ProjectJson.decode(text).getOrThrow().padPhysics
        assertEquals(listOf(g), back)
        // без физики ключа нет; старый файл - пусто
        assertFalse(ProjectJson.encode(ProjectData(meta, paramPads = pads)).contains(PadPhysicsJson.KEY))
        assertTrue(ProjectJson.decode(ProjectJson.encode(ProjectData(meta))).getOrThrow().padPhysics.isEmpty())
        // группа на удалённый контроллер и мусор - пропуск
        val raw = listOf(mapOf("id" to 1, "in" to 99), mapOf("id" to 2, "in" to HEAD, "o" to listOf(listOf(99, 0, 0, -1, 1.0), listOf(HAIR, 0, 0, -1, 1.0))),
            mapOf("id" to 2, "in" to HEAD), "x", mapOf("in" to HEAD))
        val r = PadPhysicsJson.fromJson(raw, setOf(HEAD, HAIR))
        assertEquals(1, r.size)
        assertEquals(listOf(HAIR), r[0].outs.map { it.pad })
        assertEquals(1, r[0].segs.size)
    }

    @Test fun undoRedoAndSaveWiring() {
        // снимок Undo несёт физику; старые записи (null) физику не трогают
        assertTrue(vm.contains("val physics: List<com.vibetoon.domain.anim.PhysGroup>? = null"))
        assertTrue(vm.contains("background = meta?.background, physics = _padPhys.value, padFolders = _padFolders.value"))
        assertTrue(vm.contains("snap.physics?.let { _padPhys.value = it }"))
        assertTrue(vm.contains(".withFolders(padFolders).withPhysics(physics)"))
        assertTrue(vm.contains("pads = p, padFolders = padFolders, physics = physics)"))
        assertTrue(vm.contains("pads = pads, padFolders = f, physics = physics)"))
        // правки - через checkpoint (ползунок сливается, остальное - отдельная запись)
        assertTrue(vm.contains("checkpoint(\"pad-phys-\$id-\$key\", force = !merge)"))
        assertTrue(vm.contains("checkpoint(\"pad-phys-add\", force = true)"))
        assertTrue(vm.contains("checkpoint(\"pad-phys-del\", force = true)"))
        // .tsproj: сохранение, открытие, новый проект; удаление контроллера чистит группы в той же записи Undo
        assertTrue(vm.contains("padPhysics = _padPhys.value,"))
        assertTrue(vm.contains("_padPhys.value = data.padPhysics"))
        assertTrue(vm.contains("_padPhys.value = emptyList()"))
        assertTrue(vm.contains("_padPhys.value = com.vibetoon.domain.anim.PhysEdit.prune(_padPhys.value"))
    }

    @Test fun canvasPlayAndExportUseSamePhysics() {
        // холст: формы, трансформации, пины - с записью осей кадра
        assertTrue(vm.contains("padRig.delta(_pads.value, id, m.count, frame.toFloat(), padDrive(frame))"))
        assertTrue(vm.contains("padRig.xform(pads, id, frame.toFloat(), padDrive(frame))"))
        assertTrue(vm.contains("padRig.delta(_pads.value, t, m.count, _frame.value.toFloat(), padDrive(_frame.value))"))
        assertTrue(vm.contains("if (!_padBeta.value) return null"))
        // экспорт - свой расчёт на тех же (ступенчатых) кадрах
        assertTrue(vm.contains("PadXf.withPads(tt, padsExp, baseCopy, id, qf.toFloat(), physFramesExp.fresh(padsExp, physExp, st.fps, qf))"))
        assertTrue(vm.contains("ParamPadRig.sumOf(padsExp, lid, m.count, mf.toFloat(), physFramesExp.fresh(padsExp, physExp, st.fps, mf))"))
        assertTrue(vm.contains("val physExp = if (_padBeta.value) _padPhys.value else emptyList()"))
    }

    @Test fun windowLikeGraphEditor() {
        assertTrue(dialog.contains("maxWidth = 1040.dp, scrollable = false"))
        assertTrue(dialog.contains("CurveEditorLayout.plan(maxWidth.value, maxHeight.value)"))
        // мини-холст, упрощённый таймлайн с Play и протяжкой, «Проба пальцем», настройки
        assertTrue(dialog.contains("drawVertices(android.graphics.Canvas.VertexMode.TRIANGLES"))
        assertTrue(dialog.contains("PadTimeline.frames(pads, it.id)"))
        assertTrue(dialog.contains("Icons.Default.PlayArrow"))
        assertTrue(dialog.contains("phys.tick(liveU, liveV, dt)"))
        assertTrue(dialog.contains("\"Жёсткость\"") && dialog.contains("\"Затухание\"") && dialog.contains("\"Влияние\"") && dialog.contains("\"Отклик\""))
        // в кадре: без поиска по id (упаковки чисел) и без итераторов списков
        assertTrue(dialog.contains("paints.getOrNull(li)"))
        assertFalse(dialog.contains("for (l in p.layers)"))
        // площадка схемы: v = 1 - верх, как PadArea
        assertTrue(dialog.contains("(1f - y / size.height)"))
        assertTrue(file("src/main/java/com/vibetoon/ui/ParamPadOverlay.kt").readText().contains("vm.setPadPhysOpen(true)"))
        assertTrue(file("src/main/java/com/vibetoon/ui/MainScreen.kt").readText().contains("PadPhysicsDialog(vm)"))
    }

    @Test fun versionAndDocs() {
        val g = file("build.gradle.kts").readText()
        val code = Regex("versionCode = (\\d+)").find(g)!!.groupValues[1].toInt()
        assertTrue(code >= 105)
        assertTrue(Regex("versionName = \"0\\.8\\.(2[5-9]|[3-9]\\d)").containsMatchIn(g) || code > 105)
        for (d in listOf("docs/CHANGELOG_RU.md", "docs/RELEASE_NOTES_RU.md", "docs/SPRINT_SETTINGS_RU.md", "docs/testing/TESTING_GUIDE_RU.md"))
            assertTrue(d, file("../$d").readText().contains("0.8.25"))
    }
}
