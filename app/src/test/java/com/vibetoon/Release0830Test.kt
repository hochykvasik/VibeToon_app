package com.vibetoon

import com.vibetoon.domain.anim.PadAxis
import com.vibetoon.domain.anim.PadDrive
import com.vibetoon.domain.anim.PadEase
import com.vibetoon.domain.anim.PadKey
import com.vibetoon.domain.anim.ParamPad
import com.vibetoon.domain.anim.PhysEdit
import com.vibetoon.domain.anim.PhysEval
import com.vibetoon.domain.anim.PhysFrames
import com.vibetoon.domain.anim.PhysGroup
import com.vibetoon.domain.anim.PhysLive
import com.vibetoon.domain.anim.PhysMath
import com.vibetoon.domain.anim.PhysOut
import com.vibetoon.domain.anim.PhysSeg
import com.vibetoon.domain.project.MiniJson
import com.vibetoon.domain.project.PadPhysicsJson
import com.vibetoon.domain.ui.PhysGroupList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * 0.8.30 (Бета): много групп физики - меню группы (долгое нажатие: «Переименовать» / «Удалить»), вертикальный список
 * групп, до 32 групп; «Дыхание» - период, стык цикла без шва, без дрейфа и рывков на паузе; много групп без выделений
 * памяти на кадре и без лишних пересчётов.
 */
class Release0830Test {
    private fun file(path: String): File = File(path).takeIf { it.exists() } ?: File("../$path").takeIf { it.exists() } ?: File("app/$path")
    private fun kt(path: String) = file("src/main/java/com/vibetoon/$path").readText()
    private val vm by lazy { kt("ui/MainViewModel.kt") }
    private val dialog by lazy { kt("ui/PadPhysicsDialog.kt") }

    private fun body(src: String, head: String): String {
        val i = src.indexOf(head)
        assertTrue("нет: $head", i >= 0)
        val f = src.substring(i)
        return f.substring(0, f.indexOf("\n}\n").let { if (it < 0) f.length else it })
    }

    private val HEAD = 1
    private val HAIR = 2
    private val still = ParamPad(HEAD, "Голова", emptyList(), PadAxis("X", 2, value = 0.5f), PadAxis("Y", 2, value = 0.5f))
    private val hair = ParamPad(HAIR, "Волосы", emptyList(), PadAxis("X", 2, value = 0.5f), PadAxis("Y", 2, value = 0.5f))
    private fun breathGroup(rate: Float = 15f, loop: Boolean = true, segs: List<PhysSeg> = listOf(PhysSeg(), PhysSeg()), id: Int = 1) =
        PhysGroup(id, "Дыхание", HEAD, segs, listOf(PhysOut(HAIR, 0, 0, -1, 1f)), breath = 0.6f, breathDir = 0, breathRate = rate, breathLoop = loop)

    // ---------------------------------------------------------------- 1. переименование и удаление группы

    @Test fun renameCleansTheNameAndKeepsTheRest() {
        assertEquals("Чёлка", PhysEdit.cleanName("  Чёлка \n"))
        assertEquals("Прядь слева", PhysEdit.cleanName("Прядь\nслева"))
        assertNull(PhysEdit.cleanName("   \n\t "))
        assertEquals(PhysMath.MAX_NAME, PhysEdit.cleanName("я".repeat(100))!!.length)
        val a = breathGroup(id = 1); val b = breathGroup(id = 2).copy(name = "Хвост")
        val list = listOf(a, b)
        val r = PhysEdit.rename(list, 2, "  Коса ")
        assertEquals("Коса", r[1].name)
        assertEquals("остальное в группе не меняется", b.copy(name = "Коса"), r[1])
        assertSame("соседняя группа - тот же объект", a, r[0])
        // пустое имя, то же имя, нет группы - тот же список (без записи Undo)
        assertSame(list, PhysEdit.rename(list, 2, "  "))
        assertSame(list, PhysEdit.rename(list, 2, "Хвост"))
        assertSame(list, PhysEdit.rename(list, 99, "Коса"))
        // переименование не сбрасывает кэш расчёта: движение то же
        assertTrue(r[1].sameDynamics(b))
        // имя хранится в «.tsproj» (ключ «n»)
        val back = PadPhysicsJson.fromJson(MiniJson.parse(MiniJson.stringify(PadPhysicsJson.toJson(r))), setOf(HEAD, HAIR))
        assertEquals("Коса", back[1].name)
    }

    @Test fun deleteSelectsTheNeighbour() {
        val list = (1..5).map { breathGroup(id = it) }
        assertEquals(4, PhysEdit.neighborAfterRemove(list, 3))
        assertEquals("последняя - предыдущая", 4, PhysEdit.neighborAfterRemove(list, 5))
        assertEquals(2, PhysEdit.neighborAfterRemove(list, 1))
        assertEquals(-1, PhysEdit.neighborAfterRemove(listOf(breathGroup(id = 9)), 9))
        assertEquals(listOf(1, 2, 4, 5), PhysEdit.remove(list, 3).map { it.id })
    }

    @Test fun vmRenameIsUndoableAndBlockedOnPlay() {
        val f = body(vm, "fun padPhysRename(id: Int, name: String): Boolean {")
        assertTrue(f.contains("if (padPlayBlocked()) return false"))
        assertTrue(f.contains("PhysEdit.rename(list, id, name)"))
        assertTrue("отдельная запись Undo", f.contains("checkpoint(\"pad-phys-name-\$id\", force = true)"))
        assertTrue(f.contains("markDirty()"))
        assertTrue(f.indexOf("if (next === list) return false") < f.indexOf("checkpoint("))
    }

    @Test fun groupMenuOnLongPress() {
        // чип группы: касание - выбор, долгое нажатие - меню
        val chip = body(dialog, "private fun GroupChip(")
        assertTrue(chip.contains("combinedClickable(onClick = onClick, onLongClick = onLong)"))
        val menu = body(dialog, "private fun GroupMenu(")
        assertTrue(menu.contains("StudioMenuItem(\"Переименовать\"") && menu.contains("StudioMenuItem(\"Удалить\""))
        assertTrue(menu.contains("destructive = true"))
        val bar = body(dialog, "private fun GroupBar(")
        assertTrue(bar.contains("GroupChip(gr.name, gr.id == g?.id, gr.enabled, { onSelect(gr.id) }) { menuFor = gr.id }"))
        assertTrue(bar.contains("vm.padPhysRename(gr.id, name)"))
        // удаление из меню - с подтверждением; активная группа переходит к соседней
        assertTrue(bar.contains("Text(\"Удалить группу физики?\")"))
        assertTrue(bar.contains("PhysEdit.neighborAfterRemove(groups, gr.id)"))
        assertTrue(bar.indexOf("Text(\"Удалить группу физики?\")") < bar.indexOf("vm.padPhysDelete(gr.id)"))
        // окно имени: пустое имя не принимается
        val name = body(dialog, "private fun GroupNameDialog(")
        assertTrue(name.contains("enabled = PhysEdit.cleanName(text) != null"))
        assertTrue(name.contains("it.take(PhysMath.MAX_NAME)"))
    }

    // ---------------------------------------------------------------- 2. вертикальный список групп

    @Test fun groupListLayout() {
        assertTrue(PhysGroupList.showChips(PhysGroupList.CHIPS_MAX))
        assertFalse(PhysGroupList.showChips(PhysGroupList.CHIPS_MAX + 1))
        assertFalse(PhysGroupList.showListButton(1)); assertTrue(PhysGroupList.showListButton(2))
        // список: все строки, но не выше 60% экрана и не ниже трёх строк
        assertEquals(4 * PhysGroupList.ROW_DP, PhysGroupList.listHeightDp(4, 800f), 0f)
        assertEquals(800f * PhysGroupList.SCREEN_SHARE, PhysGroupList.listHeightDp(32, 800f), 0f)
        assertEquals(3 * PhysGroupList.ROW_DP, PhysGroupList.listHeightDp(32, 100f), 0f)
        assertTrue(PhysGroupList.listHeightDp(20, Float.NaN) > 0f)
        // открывается прокрученным к активной: она посередине, у краёв - край списка
        val vis = PhysGroupList.visibleRows(PhysGroupList.listHeightDp(20, 600f))
        for (active in 0 until 20) {
            val first = PhysGroupList.firstVisible(active, 20, vis)
            assertTrue("активная $active видна", active in first until first + vis)
            assertTrue(first >= 0 && first + vis <= 20)
        }
        assertEquals(0, PhysGroupList.firstVisible(-1, 20, vis))
        assertEquals(0, PhysGroupList.firstVisible(2, 2, vis))
        val list = (1..20).map { breathGroup(id = it) }
        assertEquals("3 / 20", PhysGroupList.counter(list, 3))
        assertEquals("20 / ${PhysMath.MAX_GROUPS}", PhysGroupList.counter(list, -1))
    }

    @Test fun groupListWiring() {
        val bar = body(dialog, "private fun GroupBar(")
        assertTrue(bar.contains("val chips = PhysGroupList.showChips(groups.size)"))
        assertTrue("много групп - кнопка вместо строки чипов", bar.contains("PhysGroupList.counter(groups, g?.id ?: -1)"))
        assertTrue(bar.contains("if (listOpen) GroupListDialog("))
        val list = body(dialog, "private fun GroupListDialog(")
        assertTrue("вертикальная прокрутка", list.contains("androidx.compose.foundation.lazy.LazyColumn("))
        assertTrue("прокручен к активной", list.contains("PhysGroupList.firstVisible(active, groups.size, PhysGroupList.visibleRows(listH))"))
        assertTrue("активная подсвечена", list.contains("background(if (on) cs.primaryContainer else Color.Transparent)"))
        assertTrue("касание - выбор, долгое - меню", list.contains("combinedClickable(onClick = { onPick(gr.id) }, onLongClick = { menuFor = gr.id })"))
        assertTrue(list.contains("items(groups.size, key = { groups[it].id })"))
        assertTrue(list.contains("GroupMenu(menuFor == gr.id"))
    }

    @Test fun upToMaxGroupsAndOldFilesStillLoad() {
        assertEquals(50, PhysMath.MAX_GROUPS)   // 0.8.32: предел поднят с 32 до 50
        val pads = listOf(still, hair)
        val full = (1..PhysMath.MAX_GROUPS).fold(emptyList<PhysGroup>()) { acc, _ -> PhysEdit.add(acc, pads, HEAD, HAIR, "g")!! }
        assertNull(PhysEdit.add(full, pads, HEAD, HAIR, "g"))
        val back = PadPhysicsJson.fromJson(MiniJson.parse(MiniJson.stringify(PadPhysicsJson.toJson(full + full.map { it.copy(id = it.id + 100) }))), setOf(HEAD, HAIR))
        assertEquals(PhysMath.MAX_GROUPS, back.size)
        // кэш при 50 группах в пределах
        val stride = PhysMath.MAX_GROUPS * PhysMath.MAX_SEGS * 2
        assertTrue(PhysMath.maxFrames(stride) * stride <= PhysMath.MAX_CACHE_FLOATS)
        assertTrue("минуты анимации при 24 fps", PhysMath.maxFrames(stride) >= 24 * 60 * 5)
        // файл 0.8.27-0.8.29 (без «bl») - «Без шва» выкл., как было; новые группы - вкл.
        val old = "[{\"id\":1,\"n\":\"Физика 1\",\"in\":1,\"ix\":1.0,\"iy\":1.0,\"s\":[[0.45,0.3,1.0,1.0]],\"o\":[[2,0,0,-1,1.0]],\"b\":0.5,\"bd\":0,\"br\":15.0}]"
        val g = PadPhysicsJson.fromJson(MiniJson.parse(old), setOf(HEAD, HAIR)).single()
        assertFalse(g.breathLoop)
        assertFalse("старая группа сохраняется без нового ключа", MiniJson.stringify(PadPhysicsJson.toJson(listOf(g))).contains("\"bl\""))
        assertTrue(full[0].breathLoop)
        val g2 = PadPhysicsJson.fromJson(MiniJson.parse(MiniJson.stringify(PadPhysicsJson.toJson(listOf(g.copy(breathLoop = true))))), setOf(HEAD, HAIR)).single()
        assertTrue(g2.breathLoop)
        assertFalse("«Без шва» - это движение: кэш пересчитывается", g.sameDynamics(g2))
    }

    // ---------------------------------------------------------------- 3. «Дыхание»: период, стык, дрейф, пауза

    @Test fun breathPeriodAndNoDriftOnLongTime() {
        val g = breathGroup(rate = 15f)
        assertEquals(4f, PhysMath.breathPeriod(g), 1e-6f)
        for (t in listOf(0.3, 17.25, 3_600.7, 1_000_000.1, 50_000_000.3)) {
            val a = PhysMath.breathAtRate(g, 15f, t, 0); val b = PhysMath.breathAtRate(g, 15f, t + 4.0, 0)
            assertEquals("цикл через период (t = $t)", a, b, 1e-4f)
            // гладко: приращение за 1 мс - по производной, без скачков фазы и на больших t
            val h = 0.001
            val d = (PhysMath.breathAtRate(g, 15f, t + h, 0) - a) / h.toFloat()
            assertEquals("t = $t", PhysMath.breathVelRate(g, 15f, t, 0), d, 0.02f)
        }
        // отрицательное время (разгон до кадра 0) - то же продолжение синусоиды
        assertEquals(PhysMath.breathAtRate(g, 15f, 1.0, 0), PhysMath.breathAtRate(g, 15f, -3.0, 0), 1e-5f)
        // не та компонента или нет дыхания - 0
        assertEquals(0f, PhysMath.breathAtRate(g, 15f, 1.0, 1), 0f)
        assertEquals(0f, PhysMath.breathAtRate(g.copy(breath = 0f), 15f, 1.0, 0), 0f)
        assertEquals(0f, PhysMath.breathAtRate(g, 15f, Double.NaN, 0), 0f)
    }

    @Test fun breathRateFitsTheAnimationLength() {
        val g = breathGroup(rate = 14f)
        // 10 с анимации, 14 циклов в минуту = 2.33 цикла -> 2 цикла -> 12 в минуту: кадр «длина» = кадр 0
        assertEquals(2, PhysMath.breathCycles(g, 10f))
        assertEquals(12f, PhysMath.breathRateFor(g, 10f), 1e-5f)
        assertEquals(5f, PhysMath.breathPeriodFor(g, 10f), 1e-5f)
        // выкл. или длина неизвестна - как задано
        assertEquals(14f, PhysMath.breathRateFor(g.copy(breathLoop = false), 10f), 0f)
        assertEquals(14f, PhysMath.breathRateFor(g, 0f), 0f)
        // короткая анимация - хотя бы один цикл
        assertEquals(1, PhysMath.breathCycles(breathGroup(rate = 4f), 2f))
        for (rate in listOf(4f, 7.5f, 15f, 33f, 60f)) for (sec in listOf(1f, 2.5f, 4f, 10f, 61f)) {
            val gg = breathGroup(rate = rate)
            val r = PhysMath.breathRateFor(gg, sec)
            val cycles = r * sec / 60f
            assertEquals("rate $rate, $sec с", Math.round(cycles).toFloat(), cycles, 1e-3f)
            assertEquals(PhysMath.breathAtRate(gg, r, 0.37, 0), PhysMath.breathAtRate(gg, r, 0.37 + sec, 0), 1e-4f)
        }
    }

    /** Отставание звена 0 на кадрах 0..[n] с длиной анимации [loop] кадров. */
    private fun lagsLoop(g: PhysGroup, fps: Int, loop: Int, n: Int, seg: Int = 1, pad: ParamPad = still): FloatArray {
        val e = PhysEval(); e.loopFrames = loop
        return FloatArray(n + 1) { f -> e.lagAt(listOf(pad, hair), listOf(g), fps, f, 0, seg, 0) }
    }

    @Test fun loopSeamIsSmooth() {
        for (fps in listOf(12, 24, 30, 60)) for (sec in listOf(2, 3, 5)) for (rate in listOf(8f, 15f, 40f)) {
            val loop = fps * sec
            val g = breathGroup(rate = rate)
            val l = lagsLoop(g, fps, loop, loop * 2)
            val amp = l.maxOf { abs(it) }
            assertTrue("качается (fps $fps, $sec с, $rate)", amp > 0.01f)
            // кадр «длина» (первый кадр следующего круга) - как кадр 0, и кадр 1 - как «длина + 1»
            assertEquals("стык fps $fps, $sec с, $rate", l[0], l[loop], amp * 0.02f)
            assertEquals(l[1], l[loop + 1], amp * 0.02f)
            // повтор Play: шаг с последнего кадра на кадр 0 - как обычный шаг между кадрами
            var maxStep = 0f
            for (f in 1 until loop) maxStep = maxOf(maxStep, abs(l[f] - l[f - 1]))
            assertTrue("переход на кадр 0 без толчка (fps $fps, $sec с, $rate)", abs(l[0] - l[loop - 1]) <= maxStep * 1.1f + 1e-4f)
        }
        // без «Без шва» стык с толчком (так было в 0.8.27-0.8.29): кадр 0 - из покоя
        val off = lagsLoop(breathGroup(rate = 14f, loop = false), 24, 48, 96)
        val on = lagsLoop(breathGroup(rate = 14f, loop = true), 24, 48, 96)
        assertTrue(abs(on[0] - on[48]) < abs(off[0] - off[48]))
    }

    @Test fun loopSeamWithMovingController() {
        // контроллер ходит туда-обратно за цикл анимации (ключи 0 и «длина» совпадают) + дыхание: стык без толчка
        val loop = 48
        val head = ParamPad(HEAD, "Голова", emptyList(), PadAxis("X", 2, value = 0.5f, keys = listOf(PadKey(0, 0.3f, PadEase.LINEAR),
            PadKey(24, 0.7f, PadEase.LINEAR), PadKey(48, 0.3f, PadEase.LINEAR))), PadAxis("Y", 2, value = 0.5f))
        val l = lagsLoop(breathGroup(rate = 15f), 24, loop, loop * 2, pad = head)
        val amp = l.maxOf { abs(it) }
        assertEquals(l[0], l[loop], amp * 0.03f)
    }

    @Test fun lengthChangeRecomputesAndRepeatDoesNot() {
        val e = PhysEval(); val pads = listOf(still, hair); val list = listOf(breathGroup()); val d = PadDrive()
        e.loopFrames = 48
        e.drive(pads, list, 24, 10, d)
        val r0 = e.resets; val pre = e.prerolled
        assertEquals(1L, pre)
        for (i in 0 until 50) e.drive(pads, list, 24, i % 30, d)
        assertEquals("повтор кадров - без пересчёта", r0, e.resets)
        assertEquals(pre, e.prerolled)
        e.loopFrames = 72
        e.drive(pads, list, 24, 10, d)
        assertEquals("новая длина анимации - пересчёт", r0 + 1, e.resets)
        // кэш кадров тоже видит смену длины
        val pf = PhysFrames(); pf.eval.loopFrames = 48
        val a = pf.at(pads, list, 24, 5)!!.u(hair, 5f)
        val b0 = pf.builds
        pf.at(pads, list, 24, 5); assertEquals(b0, pf.builds)
        pf.eval.loopFrames = 72
        val b = pf.at(pads, list, 24, 5)!!.u(hair, 5f)
        assertEquals(b0 + 1, pf.builds)
        assertTrue(a.isFinite() && b.isFinite())
    }

    @Test fun liveTrialPauseAndResumeWithoutJerk() {
        val g = breathGroup(rate = 15f)
        val live = PhysLive(); live.loopSec = 10f
        live.reset(g, 0.5f, 0.5f)
        for (i in 0 until 120) live.tick(0.5f, 0.5f, 1f / 60f)
        val t0 = live.time; val p0 = live.lag(1, 0)
        // пауза (окно свернули, кадр не рисовался): время дыхания стоит, звенья не прыгают
        live.tick(0.5f, 0.5f, 3f)
        assertEquals(t0, live.time, 0f)
        assertEquals(p0, live.lag(1, 0), 0.05f)
        // продолжение - с того же места
        live.tick(0.5f, 0.5f, 1f / 60f)
        assertEquals(t0 + 1f / 60f, live.time, 1e-5f)
        assertTrue(abs(live.lag(1, 0) - p0) < 0.05f)
        // долгая проба (час при 60 Гц): время в double - фаза без дрейфа
        val l2 = PhysLive(); l2.reset(g, 0.5f, 0.5f)
        for (i in 0 until 216_000) l2.tick(0.5f, 0.5f, 1f / 60f)
        assertEquals(3600f, l2.time, 0.01f)
        assertTrue(l2.lag(1, 0).isFinite())
        // скорость в пробе - как на таймлайне (с подгонкой к длине анимации)
        assertTrue(body(dialog, "fun PadPhysicsDialog(").contains("phys.loopSec = dur.toFloat() / fps"))
    }

    @Test fun breathUiAndWiring() {
        assertTrue(dialog.contains("Text(\"Без шва на стыке цикла\""))
        assertTrue(dialog.contains("edit(\"bl\", false) { it.copy(breathLoop = on) }"))
        assertTrue(dialog.contains("PhysMath.breathPeriodFor(g, loopSec)"))
        assertTrue(dialog.contains("GroupSettings(vm, g, pads, dur.toFloat() / fps)"))
        // холст, окно и экспорт - с длиной анимации проекта
        assertTrue(body(vm, "private fun padPhysLoop(): Boolean {").contains("padPhysFrames.eval.loopFrames = _animation.value.settings.durationFrames"))
        assertTrue(body(vm, "private fun padDrive(frame: Int)").contains("padPhysLoop()"))
        assertTrue(vm.contains("_padBeta.value && padPhysLoop() && padPhysFrames.eval.drive("))
        assertTrue(vm.contains("physFramesExp.eval.loopFrames = _animation.value.settings.durationFrames"))
    }

    // ---------------------------------------------------------------- 4. много групп: без выделений, без лишней работы

    private fun manyPads(n: Int): List<ParamPad> = (1..n).map { id ->
        ParamPad(id, "П$id", emptyList(), PadAxis("X", 2, value = 0.5f, keys = listOf(PadKey(0, 0.2f, PadEase.LINEAR), PadKey(30, 0.8f, PadEase.LINEAR), PadKey(60, 0.2f, PadEase.LINEAR))),
            PadAxis("Y", 2, value = 0.5f))
    }

    private fun manyGroups(pads: List<ParamPad>): List<PhysGroup> = (1..PhysMath.MAX_GROUPS).map { i ->
        val outs = (0 until PhysMath.MAX_OUTS).map { k -> PhysOut(pads[(i + k) % pads.size].id, k % 2, k % 2, k % 3, 0.5f) }
        PhysGroup(i, "Физика $i", pads[i % pads.size].id, listOf(PhysSeg(), PhysSeg(0.3f, 0.2f), PhysSeg(0.6f, 0.5f)), outs,
            breath = if (i % 2 == 0) 0.4f else 0f, breathRate = 6f + i, breathLoop = i % 4 == 0)
    }

    @Test fun manyGroupsAreStableAndCheap() {
        val pads = manyPads(40); val list = manyGroups(pads)
        for (fps in listOf(1, 12, 24, 60)) {
            val e = PhysEval(); e.loopFrames = 60; val d = PadDrive()
            for (f in 0 until 120) {
                assertTrue(e.drive(pads, list, fps, f, d))
                for (p in pads) { val u = d.u(p, f.toFloat()); assertTrue("fps $fps, кадр $f", u.isFinite() && u in 0f..1f) }
            }
            assertEquals("разгон только у групп с «Без шва» и дыханием", list.count { it.breathLoop && it.breathing }.toLong(), e.prerolled)
        }
        // повтор кадров: без привязки к спискам и без пересчёта
        val e = PhysEval(); e.loopFrames = 60; val d = PadDrive()
        for (f in 0 until 60) e.drive(pads, list, 24, f, d)
        val binds = e.binds; val resets = e.resets; val computed = e.framesComputed
        for (i in 0 until 500) e.drive(pads, list, 24, i % 60, d)
        assertEquals(binds, e.binds); assertEquals(resets, e.resets); assertEquals(computed, e.framesComputed)
        // переименование - новый список, но движение то же: привязка да, пересчёта нет
        val renamed = PhysEdit.rename(list, 5, "Чёлка")
        e.drive(pads, renamed, 24, 10, d)
        assertEquals(resets, e.resets); assertEquals(binds + 1, e.binds)
        // выход на удалённый контроллер пропускается (номер в списке ищется заново)
        val fewer = pads.drop(1)
        assertTrue(e.drive(fewer, renamed, 24, 10, d))
    }

    @Test fun manyGroupsNoAllocationsPerFrame() {
        val pads = manyPads(40); val list = manyGroups(pads)
        val e = PhysEval(); e.loopFrames = 60; val d = PadDrive()
        val pf = PhysFrames(); pf.eval.loopFrames = 60
        for (f in 0 until 60) { e.drive(pads, list, 24, f, d); pf.at(pads, list, 24, f) }
        val live = PhysLive(); live.loopSec = 2.5f; live.reset(list[3], 0.5f, 0.5f)
        val step = Step { i ->
            e.drive(pads, list, 24, i % 60, d)
            live.tick(0.5f + 0.2f * ((i % 30) / 30f), 0.5f, 1f / 60f)
            (pf.at(pads, list, 24, (i * 7) % 60)?.size ?: 0).toFloat() + e.lagAt(pads, list, 24, i % 60, i % PhysMath.MAX_GROUPS, i % 3, i % 2) + live.lag(1, 0)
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

    // ---------------------------------------------------------------- 5. версия, переводы, документы

    @Test fun versionTranslationsAndDocs() {
        val gradle = file("build.gradle.kts").readText()
        assertTrue(Regex("versionCode = (\\d+)").find(gradle)!!.groupValues[1].toInt() >= 110)
        assertTrue(Regex("versionName = \"0\\.8\\.(\\d+)\"").find(gradle)!!.groupValues[1].toInt() >= 30)
        val ru = file("../tools/i18n/pairs2.py").readText()
        val zh = file("../tools/i18n/pairs_zh.py").readText(); val ja = file("../tools/i18n/pairs_ja.py").readText()
        for (r in listOf("Список групп физики", "Группы физики", "Имя группы физики", "Удалить группу физики?", "Меню группы", "Выходов",
                "Без шва на стыке цикла", "Циклов за анимацию", "Скорость - как задана",
                "Звенья, выходы и «Дыхание» группы будут удалены. Отменить можно через Undo.")) {
            val line = ru.lines().firstOrNull { it.startsWith("$r|") }
            assertTrue(r, line != null)
            val en = line!!.substringAfter("|")
            assertTrue(en, zh.contains("\n$en|")); assertTrue(en, ja.contains("\n$en|"))
        }
        for (d in listOf("docs/CHANGELOG_RU.md", "docs/RELEASE_NOTES_RU.md", "docs/SPRINT_SETTINGS_RU.md", "docs/testing/TESTING_GUIDE_RU.md"))
            assertTrue(d, file("../$d").readText().contains("0.8.30"))
    }
}
