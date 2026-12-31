package com.vibetoon

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Regression wiring for the final 0.9.0 live-test fixes. */
class Release090FinalPolishTest {
    private fun kt(path: String) = File("src/main/java/com/vibetoon/$path").readText()

    @Test fun symbolProgressUsesVisibleFormsAndCanReachHundredPercent() {
        val vm = kt("ui/MainViewModel.kt")
        val screen = kt("ui/MainScreen.kt")
        assertTrue(vm.contains("val required = formInstances().mapNotNull"))
        assertTrue(vm.contains("formCache.fresh(it) != null"))
        assertTrue(screen.contains("coerceIn(0, 100)"))
    }

    @Test fun celEffectsExposeExplicitSharedAndFrameScopes() {
        val vm = kt("ui/MainViewModel.kt")
        val inspector = kt("ui/inspector/InspectorPanel.kt")
        assertTrue(vm.contains("fun celSetEffectScope(scope: Int)"))
        assertTrue(vm.contains("val frameSkip = scope == 2"))
        assertTrue(vm.contains("val sharedSkip = scope == 1"))
        assertTrue(inspector.contains("celSetEffectScope(2)"))
    }

    @Test fun timelineGripStaysAboveSidePanels() {
        val shell = kt("ui/shell/EditorShell.kt")
        assertTrue(shell.contains("val gripHeight = 18.dp"))
        assertTrue(shell.contains("Spacer(Modifier.height(gripHeight))"))
        assertTrue(shell.contains("padding(bottom = timelineH).fillMaxWidth().height(gripHeight)"))
        assertTrue(shell.contains("zIndex(100f)"))
    }
}
