package com.vibetoon

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CelLayersParityWiringTest {
    private fun repoRoot(): File {
        var dir = File(System.getProperty("user.dir")).absoluteFile
        while (true) {
            if (File(dir, "settings.gradle.kts").isFile || File(dir, "settings.gradle").isFile) return dir
            dir = dir.parentFile ?: break
        }
        error("Repository root not found from ${System.getProperty("user.dir")}")
    }

    private fun source(path: String): String = File(repoRoot(), "app/src/main/$path").readText()
    @Test fun panelHasCompactFrameNavigationAndLayerOperations() {
        val ui = source("java/com/vibetoon/ui/shell/CelLayersTab.kt")
        listOf("PreviewTile", "Предыдущий кадр", "Следующий кадр", "Дублировать кадр", "opacity", "celGroup", "Объединить", "Обтравка").forEach { assertTrue(it, ui.contains(it)) }
    }
    @Test fun viewModelKeepsCelScopeAndRoutesPaintingAndMutations() {
        val vm = source("java/com/vibetoon/ui/MainViewModel.kt")
        listOf("SelectionScope.CEL", "fun clearCelSelection", "if (inCelScope)", "fun celCopyOrMerge", "fun celSetLayer", "fun celMoveLayer", "paintTargetId").forEach { assertTrue(it, vm.contains(it)) }
    }
    @Test fun hybridRenderAndDeepDuplicateRemainWired() {
        val render = source("java/com/vibetoon/domain/project/CelRender.kt")
        val stack = source("java/com/vibetoon/domain/project/CelStack.kt")
        val vm = source("java/com/vibetoon/ui/MainViewModel.kt")
        assertTrue(render.contains("CelTrackStack.COMMON_BASE_ID"))
        assertTrue(render.contains("if (c.layer.id >= CelTrackStack.COMMON_BASE_ID)"))
        assertTrue(vm.contains("celDupCopy"))
        assertTrue(vm.contains("CelStack.rekeyDuplicate"))
        assertTrue(stack.contains("fun rekeyDuplicate"))
    }

    @Test fun celScrubFixesStayWired() {
        val vm = source("java/com/vibetoon/ui/MainViewModel.kt")
        val tab = source("java/com/vibetoon/ui/shell/CelLayersTab.kt")
        listOf(
            "fun celTexture(owner: Int, layerId: Int",
            "CelRender.id(owner, layerId)",
            "fun celReadyForFrame",
            "if (!celReadyForFrame(f)) return",
            "fun stillCurrent()",
            "FrameMath.visible(m.cells, f, duration())",
            "FillReference.orderedRefs",
            "celStale"
        ).forEach { assertTrue(it, vm.contains(it)) }
        assertTrue("playScenes evict", vm.contains("playScenes.clear()   // собранные сцены Play"))
        assertTrue("no descending cel ids", !vm.contains("PadDef.BONE_START - 1 - celIds.size"))
        assertTrue("tab uses COMMON_BASE_ID", tab.contains("CelTrackStack.COMMON_BASE_ID"))
        assertTrue("tab has no literal 128 id checks", !tab.contains(">= 128") && !tab.contains("< 128") && !tab.contains("- 128"))
    }

}
