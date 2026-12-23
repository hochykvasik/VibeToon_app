package com.vibetoon

import com.vibetoon.domain.anim.GroupRescale
import com.vibetoon.domain.anim.PsdSplit
import com.vibetoon.domain.element.ElementInsert
import com.vibetoon.domain.element.ElementInsertPerf
import com.vibetoon.domain.export.ExportCompleteness
import com.vibetoon.domain.export.ExportVideo
import com.vibetoon.domain.model.BlockMove
import com.vibetoon.domain.project.Bone
import com.vibetoon.domain.project.Clip
import com.vibetoon.domain.project.MediaItem
import com.vibetoon.domain.project.MediaKind
import com.vibetoon.domain.project.ProjectData
import com.vibetoon.domain.project.ProjectMeta
import com.vibetoon.domain.raster.RasterMath
import com.vibetoon.domain.raster.SmudgePreview
import com.vibetoon.nativebridge.LayerKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 0.8.34: вставка анимированного элемента (плашки, кости, прямая загрузка текстур, замер), ножницы по слою PSD и
 * пропорциональный край группы, компактная панель слоёв, «Смазка», кэш эффектов группы, полнота кадров экспорта.
 */
class Release0834Test {
    private fun src(path: String) = File("src/main/java/com/vibetoon/$path").readText()
    private fun cpp(path: String) = File("src/main/cpp/$path").readText()
    private fun member(s: String, start: String): String {
        val i = s.indexOf(start); assertTrue(start, i >= 0)
        val t = s.substring(i)
        return t.substring(0, t.indexOf("\n    }\n").let { if (it < 0) t.length else it })
    }
    private val vm by lazy { src("ui/MainViewModel.kt") }

    // ---------------------------------------------------------------- 1. элементы .vtelem

    @Test
    fun clipEndingAtElementEndRunsToProjectEnd() {
        // плашка до последнего кадра элемента (48) в проекте на 120 кадров - до конца проекта: слой не пропадает на Play
        assertEquals(Clip(0, 120), ElementInsert.fitClip(Clip(0, 48), 48, 120))
        assertEquals(Clip(10, 120), ElementInsert.fitClip(Clip(10, 48), 48, 120))
        // плашка, кончающаяся раньше, не меняется (свой ритм появления)
        assertEquals(Clip(0, 30), ElementInsert.fitClip(Clip(0, 30), 48, 120))
        // видео/звук (длина задана источником) и цикл - без продления
        assertEquals(Clip(0, 48), ElementInsert.fitClip(Clip(0, 48), 48, 120, extendable = false))
        assertEquals(Clip(0, 48, loop = true), ElementInsert.fitClip(Clip(0, 48, loop = true), 48, 120))
        // проект короче элемента - обрезка по концу проекта, как раньше
        assertEquals(24, ElementInsert.fitClip(Clip(0, 48), 48, 24).end)
        assertEquals(Clip(0, 48), ElementInsert.fitClip(Clip(0, 48), 48, 48))
    }

    private fun animatedElement() = ProjectData(
        ProjectMeta("e", "Робот", 200, 200, durationFrames = 48),
        media = listOf(
            MediaItem(100_000, MediaKind.GROUP, "Робот", ""),
            MediaItem(100_001, MediaKind.IMAGE, "Провод", "assets/wire.png", 4, 80, 98f, 60f, 4f, 80f),
            MediaItem(100_002, MediaKind.IMAGE, "Рука", "assets/arm.png", 20, 60, 120f, 80f, 20f, 60f)
        ),
        regroup = listOf(100_001 to 100_000, 100_002 to 100_000),
        stackOrder = mapOf(-1 to listOf(100_000), 100_000 to listOf(100_002, 100_001)),
        clips = mapOf(100_002 to Clip(0, 48), 100_001 to Clip(5, 30)),
        bones = listOf(Bone(200_000, "Плечо", 100f, 100f, 130f, 100f))
    )

    private fun bigTarget() = ProjectData(ProjectMeta("dst", "Сцена", 400, 400, durationFrames = 120),
        media = listOf(MediaItem(100_000, MediaKind.IMAGE, "Фон", "assets/bg.png", 10, 10, 0f, 0f, 10f, 10f)),
        stackOrder = mapOf(-1 to listOf(100_000)))

    @Test
    fun animatedElementKeepsBonesClipsAndSizesInBiggerProject() {
        val plan = ElementInsert.plan(animatedElement(), null, ElementInsert.Target(bigTarget(), 100_001, emptySet()), "Робот")
        val f = plan.fragment
        // корневая группа сдвигает содержимое к центру нового холста (одна сдвижка, без масштаба)
        val root = f.base[plan.rootId]; assertNotNull(root)
        assertEquals(100f, root!!.dx, 1e-4f); assertEquals(100f, root.dy, 1e-4f)
        assertEquals(1f, root.scaleX, 1e-6f); assertEquals(1f, root.scaleY, 1e-6f)
        // размеры и рамки слоёв не меняются (провод не «раздувается»)
        val wire = f.media.first { it.id == plan.idMap.getValue(100_001) }
        assertEquals(4f, wire.w, 1e-4f); assertEquals(80f, wire.h, 1e-4f); assertEquals(98f, wire.x, 1e-4f)
        // кости - в координатах холста: сдвинуты так же, как содержимое
        val b = f.bones.single()
        assertEquals(200f, b.hx, 1e-4f); assertEquals(200f, b.hy, 1e-4f)
        assertEquals(230f, b.tx, 1e-4f); assertEquals(200f, b.ty, 1e-4f)
        // плашка «до конца элемента» - до конца проекта; короткая - как была
        assertEquals(Clip(0, 120), f.clips[plan.idMap.getValue(100_002)])
        assertEquals(Clip(5, 30), f.clips[plan.idMap.getValue(100_001)])
        // на кадре Play после конца элемента рука видна (раньше пропадала)
        assertTrue(f.clips.getValue(plan.idMap.getValue(100_002)).let { 100 in it.start until it.end })
    }

    @Test
    fun insertTimingAndDirectUpload() {
        assertTrue(ElementInsertPerf.directUpload(2048, 1024, 2048))
        assertFalse(ElementInsertPerf.directUpload(2049, 10, 2048))
        assertFalse(ElementInsertPerf.directUpload(0, 10, 2048))
        val t = ElementInsertPerf.Timer(1000)
        t.mark("plan", 1010); t.mark("files", 1060); t.mark("upload", 1300)
        assertEquals(300L, t.totalMs)
        val r = t.report(64, 60)
        assertTrue(r, r.contains("64 layers") && r.contains("60 direct") && r.contains("300 ms"))
        val ins = member(vm, "fun insertElement(")
        assertTrue(ins.contains("UiState.Rendering("))
        assertTrue(ins.contains("ElementInsertPerf.directUpload("))
        assertTrue(ins.contains("perf.report("))
        assertTrue("одна запись Undo", Regex("checkpoint\\(").findAll(ins).count() <= 1)
    }

    // ---------------------------------------------------------------- 2. таймлайн, PSD, группы

    @Test
    fun psdLayerSplitsAsOneUndo() {
        assertTrue(PsdSplit.isPsdLeaf(12, false, LayerKind.LAYER))
        assertFalse("группа PSD не режется", PsdSplit.isPsdLeaf(12, false, LayerKind.GROUP_OPEN))
        assertFalse("медиа - обычный путь", PsdSplit.isPsdLeaf(100_005, true, LayerKind.LAYER))
        assertTrue(PsdSplit.unchanged(mapOf(1 to Clip(0, 10)), mapOf(1 to Clip(0, 10))))
        assertFalse(PsdSplit.unchanged(mapOf(1 to Clip(0, 10)), mapOf(1 to Clip(0, 12))))
        val split = vm.substring(vm.indexOf("    fun splitSelected() {"), vm.indexOf("    private fun splitCells("))
        assertFalse("запрет «слои PSD - позже» снят", split.contains("слои PSD - позже"))
        assertTrue(split.contains("PsdSplit.isPsdLeaf("))
        assertTrue(split.contains("cloneLayerState(p.psdId, newId, psd = true"))
        assertEquals(1, Regex("""checkpoint\("split", force = true\)""").findAll(split).count())
    }

    @Test
    fun groupEdgeScalesNestedClipsProportionally() {
        // одинаковые слои PSD: края совпадают и после растяжения
        val same = mapOf(1 to Clip(0, 40), 2 to Clip(0, 40), 3 to Clip(0, 40))
        val s2 = GroupRescale.rescale(same, 0, 40, 0, 80, 200)
        assertEquals(setOf(Clip(0, 80)), s2.values.toSet())
        // лесенка: относительный ритм сохраняется (вдвое длиннее - все начала и длины вдвое)
        val ladder = mapOf(1 to Clip(0, 10), 2 to Clip(10, 20), 3 to Clip(20, 40))
        val l2 = GroupRescale.rescale(ladder, 0, 40, 0, 80, 200)
        assertEquals(Clip(0, 20), l2[1]); assertEquals(Clip(20, 40), l2[2]); assertEquals(Clip(40, 80), l2[3])
        // сжатие вдвое
        val l3 = GroupRescale.rescale(ladder, 0, 40, 0, 20, 200)
        assertEquals(Clip(0, 5), l3[1]); assertEquals(Clip(5, 10), l3[2]); assertEquals(Clip(10, 20), l3[3])
        // левый край группы: правый неподвижен
        val l4 = GroupRescale.rescale(ladder, 0, 40, 20, 40, 200)
        assertEquals(Clip(20, 25), l4[1]); assertEquals(Clip(30, 40), l4[3])
        // хвост за границей (плашка шире видимой группы) обрезается по новой границе
        val tail = GroupRescale.rescale(mapOf(1 to Clip(0, 60)), 0, 40, 0, 20, 200)
        assertEquals(20, tail.getValue(1).end)
        // плашка не короче кадра, скорость и прочее не меняются
        val tiny = GroupRescale.rescale(mapOf(1 to Clip(0, 1, speed = 2f)), 0, 40, 0, 4, 200).getValue(1)
        assertTrue(tiny.end - tiny.start >= Clip.MIN_LENGTH); assertEquals(2f, tiny.speed)
        // протяжка считается от снимка начала: туда-обратно - исходные плашки в точности
        val o = GroupRescale.Origin(100, 0, 40, ladder)
        val t = o.target(2, 23, 0, 40, 200)
        val mid = o.apply(t[0], t[1], 200); o.remember(mid)
        assertTrue(o.matches(100, mid))
        val back = o.target(2, 40, 0, 23, 200)
        assertEquals(ladder, o.apply(back[0], back[1], 200))
        val g = member(vm, "private fun dragGroupEdge(id: Int, start: Int, end: Int) {")
        assertTrue(g.contains("GroupRescale.Origin("))
        assertTrue(g.contains("checkpoint(\"clip\$id\")"))
    }

    @Test
    fun compactPanelMovesBlockAndGroups() {
        // снизу вверх: 1 2 3 4 5, выделены 3 и 4 - блок идёт вверх целиком
        assertEquals(listOf(1, 2, 5, 3, 4), BlockMove.result(listOf(1, 2, 3, 4, 5), setOf(3, 4), true))
        // верхний упёрся - выделенный под ним не перепрыгивает его (порядок выделенных сохраняется)
        assertEquals(listOf(1, 2, 3, 4, 5), BlockMove.result(listOf(1, 2, 3, 4, 5), setOf(4, 5), true))
        assertTrue(BlockMove.moves(listOf(1, 2, 3, 4, 5), setOf(4, 5), true).isEmpty())
        assertEquals(listOf(1, 2, 4, 3, 5), BlockMove.result(listOf(1, 2, 3, 4, 5), setOf(4), false))
        assertEquals(listOf(2, 1, 4, 3, 5), BlockMove.result(listOf(1, 2, 3, 4, 5), setOf(2, 4), false))
        val shell = src("ui/shell/EditorShell.kt")
        val compact = shell.substring(shell.indexOf("private fun CompactLayersColumn("), shell.indexOf("private fun FloatingLayersWindow("))
        assertTrue(compact.contains("vm.moveSelectionStep(true)"))
        assertTrue(compact.contains("vm.groupSelected()"))
        assertFalse(compact.contains("selectLayer(null)"))
        val step = member(vm, "fun moveSelectionStep(up: Boolean) {")
        assertEquals("одна запись Undo", 1, Regex("checkpoint\\(").findAll(step).count())
        assertFalse("выделение не меняется", step.contains("selectLayer("))
    }

    // ---------------------------------------------------------------- 3. «Смазка»

    @Test
    fun smudgePullsPaintWithSubPixelSteps() {
        val w = 32; val h = 8
        fun layer(): ByteArray {
            val px = ByteArray(w * h * 4)
            for (y in 0 until h) for (x in 16 until w) { val o = (y * w + x) * 4; px[o] = 255.toByte(); px[o + 3] = 255.toByte() }
            return px
        }
        // мазок влево шагом 0.4 px: краска справа подтягивается (раньше (x + 0.4).toInt() = x - ничего не менялось)
        val left = layer()
        RasterMath.smudgeStep(left, 0, w, h, 16f, 4f, 4f, -0.4f, 0f, 0.9f)
        assertTrue("влево подхватывает краску", (left[(4 * w + 15) * 4 + 3].toInt() and 255) > 0)
        // вправо - столько же (направление не важно)
        val right = layer()
        RasterMath.smudgeStep(right, 0, w, h, 16f, 4f, 4f, 0.4f, 0f, 0.9f)
        val a = left[(4 * w + 15) * 4 + 3].toInt() and 255
        val b = 255 - (right[(4 * w + 16) * 4 + 3].toInt() and 255)
        assertTrue("симметрично: $a vs $b", kotlin.math.abs(a - b) <= 2)
        // предумноженная альфа: цвет не больше альфы
        for (i in 0 until w * h) assertTrue((left[i * 4].toInt() and 255) <= (left[i * 4 + 3].toInt() and 255))
        assertTrue(SmudgePreview.due(0, 16)); assertFalse(SmudgePreview.due(10, 20))
        val smudge = member(vm, "private fun pxSmudgeDown(")
        assertTrue(smudge.contains("SmudgePreview.due(lastPush, now)"))
        assertTrue("показ - только новый участок", smudge.contains("val d = fresh"))
    }

    // ---------------------------------------------------------------- 4. Play: кэш эффектов группы

    @Test
    fun groupEffectsResultIsCached() {
        val r = cpp("render/Renderer.cpp")
        assertTrue(r.contains("groupfxcache::cacheable(isolated && groupCacheOn, groupFx)"))
        assertTrue(r.contains("if (!(f.cacheable && keepGroupEntry(f, out))) releaseFbo(out);"))
        assertTrue(r.contains("groupfxcache::withEffects("))
        assertTrue("выборки размытия - по радиусу", r.contains("for (int i = 0; i < 160; ++i)"))
        val ci = File("../.github/workflows/android-build.yml").readText()
        assertTrue(ci.contains("GroupFxCachePolicyTest.cpp") && ci.contains("BlurTapPolicyTest.cpp"))
    }

    // ---------------------------------------------------------------- 5. экспорт

    @Test
    fun exportWaitsForMissingTexturesAndReportsIncompleteFrames() {
        val c = ExportCompleteness()
        assertEquals(ExportCompleteness.Decision.ACCEPT, c.onFrame(0, 0, 0))
        assertEquals(ExportCompleteness.Decision.RETRY, c.onFrame(1, 2, 100))
        assertEquals(ExportCompleteness.Decision.RETRY, c.onFrame(1, 2, 2000))
        // текстура пришла - кадр полный
        assertEquals(ExportCompleteness.Decision.ACCEPT, c.onFrame(1, 0, 2100))
        assertNull(c.note())
        // не пришла за 3 с - кадр записан неполным и учтён
        assertEquals(ExportCompleteness.Decision.RETRY, c.onFrame(2, 3, 3000))
        assertEquals(ExportCompleteness.Decision.ACCEPT_INCOMPLETE, c.onFrame(2, 3, 6000))
        // следующий кадр ждёт коротко
        assertEquals(ExportCompleteness.Decision.RETRY, c.onFrame(3, 1, 6010))
        assertEquals(ExportCompleteness.Decision.ACCEPT_INCOMPLETE, c.onFrame(3, 1, 6300))
        assertEquals(2, c.incompleteFrames); assertEquals(2, c.firstIncomplete); assertEquals(3, c.maxMissing)
        val note = c.note()!!
        assertTrue(note, note.contains("в 2 кадрах") && note.contains("с кадра 3") && note.contains("до 3 слоёв"))
        // общий предел ожидания: экспорт не зависает
        val cap = ExportCompleteness(frameWaitMs = 3000, totalWaitMs = 1000)
        cap.onFrame(0, 1, 0)
        assertEquals(ExportCompleteness.Decision.ACCEPT_INCOMPLETE, cap.onFrame(0, 1, 1000))
        assertEquals(0, ExportCompleteness.missingOf(null))
        assertEquals(4, ExportCompleteness.missingOf(intArrayOf(10, 0, 0, 0, 0, 4, 0)))
        val view = src("render/VtGLSurfaceView.kt")
        assertTrue(view.contains("private inline fun awaitComplete("))
        assertTrue(view.contains("RenderNative.frameStats(handle)"))
        assertTrue(vm.contains("completeness.note()"))
    }

    @Test
    fun exportSessionUsesExportSizeNotCanvas() {
        // холст 1280x720, экспорт 1080p/1440p - текстуры сеанса по стороне кадра, а не 1280
        assertEquals(1920, ExportVideo.sessionLongSide(1280, 720, 1920, 1072))
        assertEquals(2560, ExportVideo.sessionLongSide(1280, 720, 2560, 1440))
        assertEquals(1280, ExportVideo.sessionLongSide(1280, 720, 1280, 720))
        assertEquals(1280, ExportVideo.sessionLongSide(1280, 720, 0, 0))
    }
}
