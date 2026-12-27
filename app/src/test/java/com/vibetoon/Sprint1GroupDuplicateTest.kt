package com.vibetoon

import com.vibetoon.domain.project.GroupSubtree
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Спринт 1 / дубль поддерева папки: чистый план (PSD отдельно, без пустых папок, чужие узлы не попадают)
 * и связка VM/диалога (одна точка Undo, очередь PSD через psdDupBusy, выбор «с анимацией / только слои»).
 */
class Sprint1GroupDuplicateTest {
    private fun src(path: String): String = (File(path).takeIf { it.isFile } ?: File("app/$path")).readText()
    private val vm by lazy { src("src/main/java/com/vibetoon/ui/MainViewModel.kt") }
    private val dialogs by lazy { src("src/main/java/com/vibetoon/ui/timeline/TimingDialogs.kt") }

    private fun body(text: String, start: String): String {
        val i = text.indexOf(start)
        assertTrue("нет: $start", i >= 0)
        val s = text.substring(i)
        return s.substring(0, s.indexOf("\n    }\n").let { if (it < 0) s.length else it })
    }

    @Test fun planSplitsPsdFromPlainAndKeepsOutsideNodesOut() {
        val nodes = listOf(
            GroupSubtree.Node(10, -1, false),  // папка
            GroupSubtree.Node(11, 10, false),  // обычный слой в папке
            GroupSubtree.Node(12, 10, true),   // PSD-ребёнок
            GroupSubtree.Node(13, 11, true),   // PSD во вложенной папке
            GroupSubtree.Node(20, -1, false),  // вне папки
        )
        var next = 100
        val plan = GroupSubtree.plan(10, nodes) { next++ }!!
        assertEquals(100, plan.root)
        assertEquals(setOf(12, 13), plan.psdIds.toSet())
        assertEquals(listOf(11), plan.plainIds)
        assertFalse(plan.idMap.containsKey(20))
        assertTrue(plan.regroup.contains(plan.idMap.getValue(13) to plan.idMap.getValue(11)))
        assertTrue(plan.regroup.contains(plan.idMap.getValue(11) to plan.root))
        assertNull(GroupSubtree.plan(99, nodes) { next++ })
    }

    @Test fun duplicateGroupIsWiredWithOneUndoAndSequentialPsdQueue() {
        val dup = body(vm, "private fun duplicateGroup(")
        assertTrue(dup.contains("GroupSubtree.plan(id, nodes) { nextMediaId() }"))
        assertEquals(1, Regex("checkpoint\\(\"dup\", force = true\\)").findAll(dup).count())
        assertTrue(dup.contains("copyMediaLayer(root, id, rootNew, withAnimation, true, true, pid)"))
        assertTrue(dup.contains("if (jobs.isNotEmpty()) runPsdGroupQueue(pid, jobs, withAnimation, fitAt)"))
        assertTrue(dup.contains("if (psdDupBusy)"))
        val queue = body(vm, "private fun runPsdGroupQueue(")
        assertTrue(queue.contains("psdDupBusy = true"))
        assertTrue(queue.contains("copyPsdLayerInto(pid, old, newId, parent, withAnimation, fitAt)"))
        assertTrue(queue.contains("finally { psdDupBusy = false }"))
        val psd = body(vm, "private suspend fun copyPsdLayerInto(")
        assertTrue(psd.contains("cloneLayerState(id, newId, psd = true, fitAt = fitAt, animated = withAnimation)"))
        assertFalse(psd.contains("checkpoint("))   // одна запись Undo на всю папку
    }

    @Test fun duplicateLayerSendsGroupsToSubtreeAndAsksFirst() {
        val dl = body(vm, "fun duplicateLayer(id: Int, above: Int?, withAnimation: Boolean = true)")
        assertTrue(dl.contains("if (item != null && item.kind == MediaKind.GROUP) { duplicateGroup(item.id, above, withAnimation); return }"))
        val req = body(vm, "fun requestDuplicate(")
        assertTrue(req.contains("if (isGroupItem(id)) { _duplicateAsk.value = id to above; return }"))
        assertTrue(dialogs.contains("if (vm.isGroupItem(target.first)) { GroupDuplicateDialog(vm); return }"))
        assertTrue(dialogs.contains("vm.answerDuplicate(true)") && dialogs.contains("vm.answerDuplicate(false)"))
    }
}
