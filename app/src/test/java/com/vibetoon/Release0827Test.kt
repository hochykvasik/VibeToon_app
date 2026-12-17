package com.vibetoon

import com.vibetoon.domain.anim.Mesh
import com.vibetoon.domain.anim.PadAxis
import com.vibetoon.domain.anim.PadDef
import com.vibetoon.domain.anim.PadDrive
import com.vibetoon.domain.anim.PadEase
import com.vibetoon.domain.anim.PadKey
import com.vibetoon.domain.anim.PadTarget
import com.vibetoon.domain.anim.PadXf
import com.vibetoon.domain.anim.ParamPad
import com.vibetoon.domain.anim.ParamPadRig
import com.vibetoon.domain.anim.PhysEdit
import com.vibetoon.domain.anim.PhysEval
import com.vibetoon.domain.anim.PhysFrames
import com.vibetoon.domain.anim.PhysGroup
import com.vibetoon.domain.anim.PhysIo
import com.vibetoon.domain.anim.PhysLive
import com.vibetoon.domain.anim.PhysMath
import com.vibetoon.domain.anim.PhysOut
import com.vibetoon.domain.anim.PhysPreview
import com.vibetoon.domain.anim.PhysPreviewDef
import com.vibetoon.domain.anim.PhysPreviewLayer
import com.vibetoon.domain.anim.PhysPreviewLevel
import com.vibetoon.domain.anim.PhysPreviewXf
import com.vibetoon.domain.anim.PhysSeg
import com.vibetoon.domain.model.Affine2D
import com.vibetoon.domain.project.MiniJson
import com.vibetoon.domain.project.PadPhysicsJson
import com.vibetoon.domain.render.GroupDeformationMesh
import com.vibetoon.domain.render.LayerTransform
import com.vibetoon.domain.ui.CurveEditorLayout
import com.vibetoon.domain.ui.PhysDialogLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * 0.8.27 (Бета): физика не выключается при открытой панели контроллера и на Play, совпадает на холсте и в экспорте при
 * любом порядке расчёта кадров; мини-холст окна «Физика» повторяет холст (трансформации и Warp/Perspective
 * контроллеров у слоя и групп над ним - голова поворачивается целиком); «Проба пальцем» - плавно; вход «Дыхание» со
 * скоростью; таблицы разделов и раскладка телефона.
 */
class Release0827Test {
    private fun file(path: String): File = File(path).takeIf { it.exists() } ?: File("../$path").takeIf { it.exists() } ?: File("app/$path")
    private val vm by lazy { file("src/main/java/com/vibetoon/ui/MainViewModel.kt").readText() }
    private val dialog by lazy { file("src/main/java/com/vibetoon/ui/PadPhysicsDialog.kt").readText() }

    private val HEAD = 1
    private val HAIR = 2
    private val FACE = 3
    private val FPS = 24

    private fun axis(at: Int, to: Float) = PadAxis("A", 2, value = 0.5f, keys = listOf(PadKey(0, 0.5f, PadEase.LINEAR), PadKey(at, to, PadEase.LINEAR)))
    /** Голова: X 0.5 -> 1 за [at] кадров (резкий поворот), Y - покой. */
    private fun head(at: Int = 6, to: Float = 1f) = ParamPad(HEAD, "Голова", emptyList(), axis(at, to), PadAxis("B", 2, value = 0.5f))
    private fun hair() = ParamPad(HAIR, "Волосы", emptyList(), PadAxis("X", 2, value = 0.5f), PadAxis("Y", 2, value = 0.5f))
    private fun group(segs: List<PhysSeg> = listOf(PhysSeg(), PhysSeg()), breath: Float = 0f, rate: Float = PhysMath.BREATH_DEF, input: Int = HEAD) =
        PhysGroup(1, "Физика 1", input, segs, listOf(PhysOut(HAIR, 0, 0), PhysOut(HAIR, 1, 1)), breath = breath, breathRate = rate)

    private fun hairU(d: PadDrive?, pads: List<ParamPad>, f: Int) = PadDrive.u(d, pads[1], f.toFloat())

    // ---------------------------------------------------------------- 1. физика при открытой панели, на Play и в экспорте

    @Test fun physicsStaysOnWithControllerOpenAndOnPlay() {
        // контроллер панели больше не выключает физику всё время, пока панель открыта: только на паузе и только при правке форм
        assertTrue(vm.contains("return padPhysFrames.at(_pads.value, groups, _animation.value.settings.fps, frame, padPhysSkip())"))
        assertTrue(vm.contains("if (_playing.value || _padPhysOpen.value || !padHoldMesh()) return Int.MIN_VALUE"))
        assertTrue(vm.contains("padSkipVal = if (padHasPending()) _padActive.value else Int.MIN_VALUE"))
        assertTrue(vm.contains("padSceneStamp++"))
        assertFalse("старое правило: открытая панель = без физики", vm.contains("if (padHoldMesh() && !_padPhysOpen.value) _padActive.value else Int.MIN_VALUE"))
        // правило «без физики» по-прежнему точное: пропущенный контроллер получает значения по ключам
        val pads = listOf(head(), hair())
        val pf = PhysFrames()
        assertNotNull(pf.at(pads, listOf(group()), FPS, 10))
        assertNull("единственный выход пропущен - записи нет", pf.at(pads, listOf(group()), FPS, 10, skip = HAIR))
        assertNotNull("снова с физикой", pf.at(pads, listOf(group()), FPS, 10))
    }

    @Test fun sameResultInAnyCallOrderLikePlayPrebuildAndExport() {
        val pads = listOf(head(), hair())
        val list = listOf(group(breath = 0.3f))
        val ref = PhysFrames()
        val expected = FloatArray(60) { f -> hairU(ref.fresh(pads, list, FPS, f), pads, f) }
        // Play: текущий кадр и предсборка следующих вперемешку (prebuildPlayScene) - тот же результат
        val pf = PhysFrames()
        for (f in 0 until 59) {
            assertEquals("кадр $f", expected[f], hairU(pf.at(pads, list, FPS, f), pads, f), 1e-6f)
            assertEquals("предсборка ${f + 1}", expected[f + 1], hairU(pf.at(pads, list, FPS, f + 1), pads, f + 1), 1e-6f)
        }
        // назад, вразброс, по кругу (цикл Play) - без сброса расчёта и с теми же значениями
        val resets = pf.eval.resets
        for (f in intArrayOf(40, 3, 57, 0, 22, 59, 1)) assertEquals(expected[f], hairU(pf.at(pads, list, FPS, f), pads, f), 1e-6f)
        // новый список тех же контроллеров (пересборка списка в VM) - кэш расчёта годен
        val pads2 = ArrayList(pads)
        for (f in 0 until 60 step 7) assertEquals(expected[f], hairU(pf.at(pads2, list, FPS, f), pads2, f), 1e-6f)
        assertEquals("без пересчёта с начала", resets, pf.eval.resets)
        // экспорт - свой расчёт (fresh), те же числа
        for (f in 0 until 60) assertEquals(expected[f], hairU(PhysFrames().fresh(pads, list, FPS, f), pads, f), 1e-6f)
        assertTrue("физика действует", expected.any { abs(it - 0.5f) > 0.01f })
    }

    @Test fun exportUsesFreshPhysicsForXformsShapesAndGroups() {
        assertTrue(vm.contains("PadXf.withPads(tt, padsExp, baseCopy, id, qf.toFloat(), physFramesExp.fresh(padsExp, physExp, st.fps, qf))"))
        assertTrue(vm.contains("ParamPadRig.sumOf(padsExp, lid, m.count, mf.toFloat(), physFramesExp.fresh(padsExp, physExp, st.fps, mf))"))
        assertTrue(vm.contains("val physExp = if (_padBeta.value) _padPhys.value else emptyList()"))
    }

    // ---------------------------------------------------------------- 2. маятник: плавно, звенья отстают, без рывков

    @Test fun pendulumChainSmoothWithLagBetweenSegments() {
        val pads = listOf(head(at = 4), hair())
        val g = group(listOf(PhysSeg(), PhysSeg(), PhysSeg()))
        val e = PhysEval()
        val n = 120
        val l = Array(3) { s -> FloatArray(n) { f -> e.lagAt(pads, listOf(g), FPS, f, 0, s, 0) } }
        fun peak(a: FloatArray): Int { var b = 0; for (i in a.indices) if (abs(a[i]) > abs(a[b])) b = i; return b }
        assertTrue("второе звено - позже первого", peak(l[1]) >= peak(l[0]))
        assertTrue("третье - позже второго", peak(l[2]) >= peak(l[1]))
        for (s in 0 until 3) {
            // положение звена (корень + отставание) - без изломов: ускорение ограничено даже при резкой остановке головы
            val a = FloatArray(n) { f -> PhysMath.ctrlRoot(g, pads[0].x.valueAt(f.toFloat()), 0.5f, true, 0) + l[s][f] }
            for (f in 2 until n) {
                val acc = abs(a[f] - 2 * a[f - 1] + a[f - 2])
                assertTrue("звено $s кадр $f: рывок $acc", acc < 0.3f && acc.isFinite())
            }
            assertTrue("затухает", abs(l[s][n - 1]) < 0.05f)
        }
        // плавные ключи головы (по умолчанию) - выход «Волосы» без рывков
        val smooth = ParamPad(HEAD, "Голова", emptyList(), PadAxis("A", 2, value = 0.5f, keys = listOf(PadKey(0, 0.5f), PadKey(8, 1f))), PadAxis("B", 2, value = 0.5f))
        val ps = listOf(smooth, hair()); val pf = PhysFrames()
        val h = FloatArray(n) { f -> hairU(pf.at(ps, listOf(g), FPS, f), ps, f) }
        for (f in 2 until n) assertTrue("волосы кадр $f", abs(h[f] - 2 * h[f - 1] + h[f - 2]) < 0.15f)
        assertTrue("волосы качаются", h.any { abs(it - 0.5f) > 0.1f })
    }

    @Test fun softEdgeHasNoStepAtTheAxisLimit() {
        // большая добавка больше не «прилипает» к краю ступенькой: плавно и монотонно, за край не выходит
        assertEquals(0.85f, PhysMath.output(0.5f, 0.7f, 1f), 1e-6f)          // в пределах - как есть
        assertEquals(1f, PhysMath.output(0.9f, 3f, 1f), 0f)                  // упор - ровно край
        assertEquals(0.6f, PhysMath.softAdd(0.6f, 0f), 0f)                    // покой не меняется
        var prev = PhysMath.softAdd(0.5f, 0f); var prevStep = 0f
        var d = 0f
        while (d < 2f) {
            d += 0.005f
            val y = PhysMath.softAdd(0.5f, d)
            assertTrue(y in 0f..1f); assertTrue("монотонно", y >= prev)
            val step = y - prev
            if (d > 0.01f) assertTrue("без излома: $d", step <= prevStep + 1e-4f)
            prev = y; prevStep = step
        }
        assertTrue(PhysMath.softAdd(0.5f, -5f) >= 0f)
        // запись осей с добавкой физики - мягкий край, оси без добавки - обычное ограничение
        val p = hair(); val dr = PadDrive()
        dr.add(p, 0, 0.45f, 0f); dr.put(99, 1.5f, -1f); dr.clamp()
        val u = dr.u(p, 0f)
        assertTrue(u < 0.95f && u > 0.85f)
        assertEquals(1f, dr.u(ParamPad(99, "п", emptyList(), PadAxis("X", 1), PadAxis("Y", 0)), 0f), 0f)
    }

    // ---------------------------------------------------------------- 3. мини-холст: полный отклик (голова XY поворачивается целиком)

    private val quad = floatArrayOf(0f, 0f, 100f, 0f, 100f, 100f, 0f, 100f)

    /** XY-контроллер «Голова»: в правом узле X - поворот группы на [rot] и сдвиг на [dx] (трансформация узла). */
    private fun headXf(layer: Int, rot: Float, dx: Float): ParamPad {
        val xf = arrayOfNulls<FloatArray>(9)
        xf[4] = FloatArray(PadXf.SIZE)                                                  // центр - нейтраль
        xf[5] = FloatArray(PadXf.SIZE).also { it[PadXf.ROT] = rot; it[PadXf.DX] = dx }  // вправо
        return ParamPad(HEAD, "Голова", listOf(PadTarget(layer, xforms = xf.toList())), PadAxis("X", 2, value = 0.5f), PadAxis("Y", 2, value = 0.5f))
    }

    private fun rotAround(x: Float, y: Float, px: Float, py: Float, a: Float, dx: Float) =
        floatArrayOf(px + (x - px) * kotlin.math.cos(a) - (y - py) * kotlin.math.sin(a) + dx, py + (x - px) * kotlin.math.sin(a) + (y - py) * kotlin.math.cos(a))

    @Test fun faceInsideHeadGroupRotatesFullyOnMiniCanvas() {
        val G = 50
        val pad = headXf(G, 0.3f, 10f)
        // лицо (слой без своей сетки) внутри группы «Голова»; группа - в корне (родитель - холст), опора в центре (50, 50)
        val chain = listOf(PhysPreviewLevel(null, PhysPreviewXf(G, Affine2D.IDENTITY, 50f, 50f, LayerTransform(), null)))
        val face = PhysPreviewLayer(FACE, null, quad.copyOf(), null, chain = chain)
        val pv = PhysPreview(listOf(face))
        pv.layout(pvW, pvH)
        val rig = ParamPadRig()
        val d = PadDrive()
        d.put(HEAD, 0.5f, 0.5f); pv.update(listOf(pad), rig, 0f, d)
        for (k in 0 until 4) { assertEquals(pv.sx(quad[k * 2]), face.pos[k * 2], 1e-3f); assertEquals(pv.sy(quad[k * 2 + 1]), face.pos[k * 2 + 1], 1e-3f) }
        // XY вправо: лицо поворачивается вокруг опоры головы целиком (все 4 угла), а не стоит
        d.put(HEAD, 1f, 0.5f); pv.update(listOf(pad), rig, 0f, d)
        for (k in 0 until 4) {
            val r = rotAround(quad[k * 2], quad[k * 2 + 1], 50f, 50f, 0.3f, 10f)
            assertEquals("угол $k x", pv.sx(r[0]), face.pos[k * 2], 1e-2f)
            assertEquals("угол $k y", pv.sy(r[1]), face.pos[k * 2 + 1], 1e-2f)
        }
        // половина пути - половина поворота (как на холсте: веса узлов)
        d.put(HEAD, 0.75f, 0.5f); pv.update(listOf(pad), rig, 0f, d)
        val r = rotAround(0f, 0f, 50f, 50f, 0.15f, 5f)
        assertEquals(pv.sx(r[0]), face.pos[0], 1e-2f); assertEquals(pv.sy(r[1]), face.pos[1], 1e-2f)
    }

    private val pvW = 300f
    private val pvH = 200f

    @Test fun frameOpenedMidPoseKeepsRelativeTransform() {
        // окно открыто, когда голова уже повёрнута: рамка слоя - уже повёрнутая; без движения - на месте, назад - к нейтрали
        val G = 50
        val pad = headXf(G, 0.4f, 0f)
        val x0 = FloatArray(PadXf.SIZE).also { it[PadXf.ROT] = 0.4f }
        val open = FloatArray(8)
        for (k in 0 until 4) { val p = rotAround(quad[k * 2], quad[k * 2 + 1], 50f, 50f, 0.4f, 0f); open[k * 2] = p[0]; open[k * 2 + 1] = p[1] }
        val face = PhysPreviewLayer(FACE, null, open, null, chain = listOf(PhysPreviewLevel(null, PhysPreviewXf(G, Affine2D.IDENTITY, 50f, 50f, LayerTransform(), x0))))
        val pv = PhysPreview(listOf(face)); pv.layout(pvW, pvH)
        val d = PadDrive()
        d.put(HEAD, 1f, 0.5f); pv.update(listOf(pad), ParamPadRig(), 0f, d)
        assertEquals(pv.sx(open[2]), face.pos[2], 1e-2f)
        d.put(HEAD, 0.5f, 0.5f); pv.update(listOf(pad), ParamPadRig(), 0f, d)
        assertEquals(pv.sx(100f), face.pos[2], 1e-2f); assertEquals(pv.sy(0f), face.pos[3], 1e-2f)
    }

    @Test fun groupWarpFromControllerBendsLayerOnMiniCanvas() {
        val G = 60
        val defs = arrayOfNulls<FloatArray>(3)
        defs[0] = FloatArray(PadDef.SIZE)
        defs[2] = FloatArray(PadDef.SIZE).also { it[PadDef.warpSlot(5) * 2] = 0.2f; it[PadDef.warpSlot(6) * 2] = 0.2f; it[PadDef.warpSlot(9) * 2] = 0.2f; it[PadDef.warpSlot(10) * 2] = 0.2f }
        val pad = ParamPad(HEAD, "Голова", listOf(PadTarget(G, defs = defs.toList())), PadAxis("X", 2, value = 0f), PadAxis("Y", 0))
        val gd = PhysPreviewDef(G, FloatArray(32), 4, 4, null, Affine2D.IDENTITY, GroupDeformationMesh.Bounds(0f, 0f, 100f, 100f))
        val face = PhysPreviewLayer(FACE, null, quad.copyOf(), null, chain = listOf(PhysPreviewLevel(gd, null)))
        assertNotNull("слой без сетки под деформацией - равномерная сетка", face.shape)
        assertTrue(face.count <= (PhysPreviewLayer.GRID_CELLS + 1) * (PhysPreviewLayer.GRID_CELLS + 1))
        val pv = PhysPreview(listOf(face)); pv.layout(pvW, pvH)
        val d = PadDrive()
        d.put(HEAD, 0f, 0f); pv.update(listOf(pad), ParamPadRig(), 0f, d)
        val mid = (face.count - 1) / 2                     // центр сетки 9×9
        val x0 = face.pos[mid * 2]
        assertEquals(pv.sx(50f), x0, 1e-2f)
        d.put(HEAD, 1f, 0f); pv.update(listOf(pad), ParamPadRig(), 0f, d)
        assertTrue("центр головы ушёл вправо Warp группы", face.pos[mid * 2] > x0 + 5f)
        assertEquals("угол не двигается (точки Warp внутри)", pv.sx(0f), face.pos[0], 1e-2f)
    }

    @Test fun miniCanvasKeepsMeshShapesAndPins() {
        val m = Mesh(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f), intArrayOf(0, 1, 2, 1, 3, 2))
        val v0 = floatArrayOf(0.1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)       // пин уже сдвинул вершину 0
        val l = PhysPreviewLayer(10, m, quad.copyOf(), v0)
        assertSame(m, l.shape)
        val pv = PhysPreview(listOf(l)); pv.layout(pvW, pvH)
        pv.update(emptyList(), ParamPadRig(), 0f, null)
        assertEquals(pv.sx(10f), l.pos[0], 1e-3f)
        // VM: V0 мини-холста - с пинами, но без форм контроллеров (их прибавляет мини-холст), слои внутри привязанных групп
        assertTrue(vm.contains("fullMeshOffsets(id, it, f, fx, withPads = false)"))
        assertTrue(vm.contains("val pad = _padBeta.value && _pads.value.isNotEmpty() && withPads"))
        assertTrue(vm.contains("if (id in direct || ancestors[id].orEmpty().any { it in direct }) order += id"))
        assertTrue(vm.contains("PhysPreviewXf(id, pw, px, py, effective(id), padRig.xform(pads, id, f.toFloat(), drive)?.copyOf())"))
    }

    // ---------------------------------------------------------------- 4. «Проба пальцем»: плавно

    @Test fun fingerTestFollowsSmoothlyWithJitteryFrames() {
        val g = group(listOf(PhysSeg(), PhysSeg()))
        val live = PhysLive()
        live.reset(g, 0.5f, 0.5f)
        val dts = floatArrayOf(1 / 60f, 1 / 120f, 1 / 30f, 1 / 90f, 1 / 60f)
        var t = 0f; var prevLag = 0f; var maxJump = 0f
        for (i in 0 until 600) {
            val dt = dts[i % dts.size]; t += dt
            val u = 0.5f + 0.4f * kotlin.math.sin(t * 3f)      // палец ведёт по кругу
            live.tick(u, 0.5f, dt)
            val lag = live.lag(1, 0)
            assertTrue(lag.isFinite())
            maxJump = maxOf(maxJump, abs(lag - prevLag)); prevLag = lag
            assertEquals("корень - под пальцем", PhysMath.root(u, 1f), live.ctrlX, 1e-5f)
        }
        assertTrue("без скачков: $maxJump", maxJump < 0.08f)
        assertTrue("звенья качаются", abs(prevLag) > 0f || maxJump > 0.001f)
        // долгая пауза кадра - цепочка к пальцу без толчка
        val before = live.lag(1, 0)
        live.tick(0.9f, 0.5f, 1.5f)
        assertEquals(before, live.lag(1, 0), 1e-4f)
        // точка входа на схеме - под пальцем (а не в масштабе веса)
        assertTrue(dialog.contains("var px = u * w; var py = (1f - v) * h"))
        assertTrue(dialog.contains("phys.tick(liveU, liveV, dt)"))
        assertTrue(dialog.contains("(1f - y / size.height)"))
    }

    // ---------------------------------------------------------------- 5. «Дыхание» со скоростью

    private fun crossings(a: FloatArray): Int { var c = 0; for (i in 1 until a.size) if ((a[i - 1] - 0.5f) * (a[i] - 0.5f) < 0f) c++; return c }

    @Test fun breathCyclesWithAdjustableSpeed() {
        assertEquals(4f, PhysMath.breathPeriod(group(breath = 0.5f, rate = 15f)), 1e-5f)
        assertEquals(0f, PhysMath.breathAt(group(breath = 0.5f), 0f, 0), 1e-6f)
        assertEquals(0.5f, PhysMath.breathAt(group(breath = 0.5f, rate = 15f), 1f, 0), 1e-5f)   // четверть цикла - пик
        assertEquals(0f, PhysMath.breathAt(group(breath = 0.5f), 1f, 1), 0f)                    // другой тип - не качает
        // без движения контроллера: только «Дыхание» качает выход, медленно и быстро
        val pads = listOf(ParamPad(HEAD, "Голова", emptyList(), PadAxis("A", 2, value = 0.5f), PadAxis("B", 2, value = 0.5f)), hair())
        fun run(rate: Float): FloatArray {
            val list = listOf(group(listOf(PhysSeg(stiffness = 0.8f)), breath = 0.6f, rate = rate))
            val pf = PhysFrames()
            return FloatArray(FPS * 20) { f -> hairU(pf.at(pads, list, FPS, f), pads, f) }
        }
        val slow = run(8f); val fast = run(30f)
        assertTrue("дышит", slow.any { abs(it - 0.5f) > 0.05f })
        val cs = crossings(slow.copyOfRange(FPS * 4, slow.size)); val cf = crossings(fast.copyOfRange(FPS * 4, fast.size))
        // 16 с: медленно 8/мин ≈ 2.1 цикла (≈4 перехода через покой), быстро 30/мин = 8 циклов (≈16 переходов)
        assertTrue("медленно: $cs", cs in 3..5)
        assertTrue("быстро: $cf", cf in 14..18)
        // плавно: без рывков
        for (f in 2 until fast.size) assertTrue(abs(fast[f] - 2 * fast[f - 1] + fast[f - 2]) < 0.05f)
        // скорость в пределах, группа только с «Дыханием» (без контроллера входа) действует
        assertEquals(PhysMath.BREATH_MAX, group(rate = 999f).clean().breathRate, 0f)
        assertEquals(PhysMath.BREATH_MIN, group(rate = 0f).clean().breathRate, 0f)
        val only = group(breath = 0.5f, input = PhysIo.NO_PAD)
        assertTrue(PhysMath.active(only, pads))
        assertEquals("«Дыхание» влево-вправо не качает выход Y", PhysIo.DEAD_OUT, PhysIo.issue(only, pads))
        assertEquals(PhysIo.OK, PhysIo.issue(PhysIo.fixDead(only, pads), pads))
        assertTrue(PhysFrames().fresh(pads, listOf(only), FPS, 12) != null)
        // проба пальцем: дыхание идёт и без движения пальца
        val live = PhysLive(); live.reset(only, 0.5f, 0.5f, false)
        var moved = 0f
        for (i in 0 until 240) { live.tick(0.5f, 0.5f, 1 / 60f); moved = maxOf(moved, abs(live.lag(0, 0))) }
        assertTrue(moved > 0.1f)
    }

    @Test fun breathAndTypesRoundTripTsprojAndKeepOldFiles() {
        val g = group(breath = -0.7f, rate = 22f).copy(inXDir = 1, inYDir = 0, breathDir = 1)
        val back = PadPhysicsJson.fromJson(MiniJson.parse(MiniJson.stringify(PadPhysicsJson.toJson(listOf(g)))), setOf(HEAD, HAIR))
        assertEquals(1, back.size)
        assertEquals(-0.7f, back[0].breath, 1e-6f); assertEquals(22f, back[0].breathRate, 1e-5f); assertEquals(1, back[0].breathDir)
        assertEquals(1, back[0].inXDir); assertEquals(0, back[0].inYDir)
        // по умолчанию - ничего лишнего в файле (проекты 0.8.25/0.8.26 не меняются)
        val plain = PadPhysicsJson.toJson(listOf(group()))[0]
        assertFalse(plain.containsKey("b") || plain.containsKey("ixd") || plain.containsKey("iyd") || plain.containsKey("br"))
        val old = PadPhysicsJson.fromJson(MiniJson.parse("""[{"id":3,"n":"Старая","in":1,"ix":1.0,"iy":1.0,"s":[[0.4,0.3,1.0,1.0]],"o":[[2,0,0,-1,1.0]]}]"""), setOf(HEAD, HAIR))
        assertEquals(0f, old[0].breath, 0f); assertEquals(0, old[0].inXDir); assertEquals(1, old[0].inYDir)
        // группа только с «Дыханием»: контроллер входа удалён - группа остаётся
        val only = PadPhysicsJson.fromJson(MiniJson.parse(MiniJson.stringify(PadPhysicsJson.toJson(listOf(group(breath = 0.5f))))), setOf(HAIR))
        assertEquals(PhysIo.NO_PAD, only[0].input)
        assertEquals(1, PhysEdit.prune(listOf(group(breath = 0.5f)), setOf(HAIR)).size)
        assertEquals(0, PhysEdit.prune(listOf(group()), setOf(HAIR)).size)
    }

    @Test fun breathEditsGoThroughUndo() {
        // правки «Дыхания» - через padPhysEdit (checkpoint: Undo/Redo, ползунок сливается в одну запись)
        assertTrue(dialog.contains("edit(\"br\", true) { PhysIo.withBreathRate(it, v) }"))
        assertTrue(dialog.contains("edit(\"bm\", true) { PhysIo.withBreath(it, v, PhysIo.breathReflect(it)) }"))
        assertTrue(dialog.contains("PhysIo.withBreath(it, if (on) PhysIo.BREATH_ON else 0f, false)"))
        assertTrue(vm.contains("checkpoint(\"pad-phys-\$id-\$key\", force = !merge)"))
        assertTrue("Undo/Redo хранит группы целиком (с «Дыханием» и типом осей)", vm.contains("physics = _padPhys.value") && vm.contains("snap.physics?.let { _padPhys.value = it }"))
        assertTrue("мини-холст обновляется после ADD KEY", dialog.contains("pads.size, previewTargets) { g?.let { vm.padPhysPreview(it.id) } }"))
        val g = group()
        val on = PhysIo.withBreath(g, 0.5f, true)
        assertEquals(-0.5f, on.breath, 0f); assertTrue(PhysIo.breathReflect(on))
        assertEquals(30f, PhysIo.withBreathRate(on, 30f).breathRate, 0f)
        assertEquals(2, PhysIo.breathPace(30f)); assertEquals(-1, PhysIo.breathPace(21f))
        assertFalse("кэш расчёта сбрасывается при смене дыхания", g.sameDynamics(on))
        assertTrue(on.sameDynamics(on.copy(name = "другое")))
    }

    @Test fun inputTypeAndDeadOutputFix() {
        // ползунок (одна ось) раскачивает только «влево-вправо»; выход «вверх-вниз» стоял - теперь видно и исправляется
        val slider = ParamPad(HEAD, "Голова", emptyList(), PadAxis("A", 2, value = 0.5f), PadAxis("B", 0))
        val pads = listOf(slider, hair())
        val g = group()
        assertEquals(PhysIo.DEAD_OUT, PhysIo.issue(g, pads))
        assertTrue(PhysIo.deadOut(g, g.outs[1], pads))
        val fixed = PhysIo.fixDead(g, pads)
        assertEquals(0, fixed.outs[1].comp)
        assertEquals(PhysIo.OK, PhysIo.issue(fixed, pads))
        assertSame(fixed, PhysIo.fixDead(fixed, pads))
        // или тип оси: ползунок «вверх-вниз» качает Y цепочки
        val vert = PhysIo.withInType(g, 0, 1)
        assertEquals(1f, PhysMath.ctrlRoot(vert, 1f, 0.5f, false, 1), 1e-6f)
        assertEquals(0f, PhysMath.ctrlRoot(vert, 1f, 0.5f, false, 0), 1e-6f)
        // новая группа от ползунка - без мёртвого выхода Y
        val created = PhysEdit.add(emptyList(), pads, HEAD, HAIR, "Ф")!!
        assertEquals(1, created[0].outs.size)
    }

    // ---------------------------------------------------------------- 6. таблицы и раскладка телефона

    @Test fun roundedTablesForEverySection() {
        assertTrue(dialog.contains("private fun PhysTable("))
        assertTrue(dialog.contains("RoundedCornerShape(14.dp), border = BorderStroke(1.dp, line)"))
        assertTrue(dialog.contains("HorizontalDivider(color = line)"))
        for (s in listOf("PhysTable(\"Вход\"", "PhysTable(\"Маятник\"", "PhysTable(\"Дыхание\"", "PhysTable(PhysIo.outTitle(L(\"Выход\")"))   // 0.8.28: заголовок выхода - PhysIo.outTitle
            assertTrue(s, dialog.contains(s))
        assertTrue(dialog.contains("PhysTab(L(\"Вход\")") && dialog.contains("PhysTab(L(\"Выход\")") && dialog.contains("PhysTab(L(\"Дыхание\")"))
        // таблица маятника - столбцы как в Live2D
        assertTrue(dialog.contains("listOf(\"№\" to 0.5f, L(\"Жёсткость\") to 1f, L(\"Затухание\") to 1f, L(\"Влияние\") to 1f, L(\"Отклик\") to 1f)"))
        assertTrue(dialog.contains("PhysIo.issue(g, pads)"))
    }

    @Test fun phoneLayoutsFitPortraitAndLandscape() {
        assertTrue(dialog.contains("headerActions = { TextButton(onClick = onDismiss) { Text(\"Готово\") } }"))
        assertTrue(dialog.contains("settings(Modifier.fillMaxWidth().weight(1f))"))
        assertTrue(dialog.contains("canvasView(Modifier.fillMaxWidth().weight(1f).heightIn(min = 120.dp))"))
        // содержимое окна (dp): телефон портрет, маленький телефон, ландшафт, планшет
        for ((w, h) in listOf(330f to 560f, 300f to 470f, 760f to 250f, 980f to 640f)) {
            val plan = CurveEditorLayout.plan(w, h)
            if (plan.mode == CurveEditorLayout.Mode.STACK) {
                val c = PhysDialogLayout.stackCanvas(plan.graphHeightDp, h)
                assertTrue("$w×$h: мини-холст $c", c >= PhysDialogLayout.MIN_CANVAS_DP)
                assertTrue("$w×$h: всё помещается", c + PhysDialogLayout.TIMELINE_DP + PhysDialogLayout.MIN_SETTINGS_DP <= h + 0.5f)
            } else assertTrue("$w×$h: мини-холст над таймлайном", h - PhysDialogLayout.TIMELINE_DP >= 120f)
            val chain = PhysDialogLayout.chainDp(w, minOf(h, 300f))
            assertTrue(chain in 96f..200f)
        }
    }

    // ---------------------------------------------------------------- 7. без выделений памяти (слабые телефоны)

    private val allocBean: Any? = runCatching { Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null) }.getOrNull()
    private val allocMethod = runCatching { Class.forName("com.sun.management.ThreadMXBean").getMethod("getCurrentThreadAllocatedBytes") }.getOrNull()
    private fun allocated(): Long = runCatching { allocMethod!!.invoke(allocBean) as Long }.getOrDefault(-1L)

    fun interface Step { fun run(i: Int) }

    private fun allocs(n: Int, block: Step): Long {
        for (i in 0 until n) block.run(i)
        // JDK 17: после ~15 вызовов Method.invoke создаёт класс-ускоритель (несколько КБ) - прогреть заранее, вне замера
        repeat(32) { allocated() }
        val a = allocated()
        if (a < 0) return -1
        for (i in 0 until n) block.run(i)
        return allocated() - a
    }

    @Test fun noAllocationsWithFullMiniCanvasAndBreath() {
        val G = 50
        val pads = listOf(head(), hair(), headXf(G, 0.3f, 5f).let { ParamPad(7, "XY", it.targets, it.x, it.y) })
        val list = listOf(group(breath = 0.4f))
        val gd = PhysPreviewDef(G, FloatArray(32), 4, 4, FloatArray(8), Affine2D.IDENTITY, GroupDeformationMesh.Bounds(0f, 0f, 100f, 100f))
        val chain = listOf(PhysPreviewLevel(gd, PhysPreviewXf(G, Affine2D.IDENTITY, 50f, 50f, LayerTransform(), null)))
        val m = Mesh(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f), intArrayOf(0, 1, 2, 1, 3, 2))
        val pv = PhysPreview(listOf(PhysPreviewLayer(10, m, quad.copyOf(), null, PhysPreviewDef(10, FloatArray(32), 4, 4, null), chain),
            PhysPreviewLayer(FACE, null, quad.copyOf(), null, chain = chain)))
        pv.layout(pvW, pvH)
        val rig = ParamPadRig()
        val pf = PhysFrames()
        val d = PadDrive()
        pf.at(pads, list, FPS, 400)
        val prev = allocs(5000) { i -> pf.eval.drive(pads, list, FPS, i % 400, d); pv.update(pads, rig, (i % 400).toFloat(), d) }
        val live = PhysLive().also { it.reset(list[0], 0.5f, 0.5f) }
        val liveB = allocs(5000) { i -> live.tick(0.5f + (i % 50) / 100f, 0.5f, 1f / 60f); d.clear(); live.drive(pads, 0f, d) }
        if (prev >= 0) {
            assertTrue("мини-холст: $prev байт", prev < 4096)
            assertTrue("проба: $liveB байт", liveB < 4096)
        }
        assertTrue(pv.updates >= 5000)
    }

    // ---------------------------------------------------------------- 8. выпуск

    @Test fun versionTranslationsAndDocs() {
        val gradle = file("build.gradle.kts").readText()
        val code = Regex("versionCode = (\\d+)").find(gradle)!!.groupValues[1].toInt()
        assertTrue(code >= 107)
        assertTrue(Regex("versionName = \"0\\.8\\.(\\d+)\"").find(gradle)!!.groupValues[1].toInt() >= 27)
        val table = file("src/main/java/com/vibetoon/ui/i18n/I18nTable.kt").readText() +
            (file("src/main/java/com/vibetoon/ui/i18n").listFiles()?.filter { it.name.startsWith("I18nTable") }?.joinToString("") { it.readText() } ?: "")
        for (s in listOf("Дыхание", "Плавный цикл вдох-выдох сам по себе, без ключей", "Темп", "Ведите пальцем по схеме",
            "Выход стоит: эту сторону цепочки ничто не качает")) assertTrue(s, table.contains("\"$s\""))
        for (lang in listOf("values-en", "values-zh-rCN", "values-ja")) {
            val x = file("src/main/res/$lang/strings.xml").readText()
            assertFalse(lang, x.contains(">Дыхание<"))
        }
        assertTrue(file("src/main/res/values-zh-rCN/strings.xml").readText().contains(">呼吸<"))
        for (d in listOf("docs/CHANGELOG_RU.md", "docs/RELEASE_NOTES_RU.md", "docs/SPRINT_SETTINGS_RU.md", "docs/testing/TESTING_GUIDE_RU.md"))
            assertTrue(d, file("../$d").readText().contains("0.8.27"))
    }
}
