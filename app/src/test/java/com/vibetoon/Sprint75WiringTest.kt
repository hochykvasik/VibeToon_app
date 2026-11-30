package com.vibetoon

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 0.3.9: проводка экспорта с прозрачностью, фона проекта, расширения слоя, мягкого края выделения и ручек рамки. */
class Sprint75WiringTest {
    private fun src(p: String) = File("src/main/java/com/vibetoon/$p").readText()
    private val vm by lazy { src("ui/MainViewModel.kt") }
    private val screen by lazy { src("ui/MainScreen.kt") }

    @Test fun exportNeverUsesEditorGreyForOpaqueFormats() {
        val gl = src("render/VtGLSurfaceView.kt")
        assertTrue(gl.contains("ExportBackground.forCapture("))
        assertTrue(gl.contains("ExportBackground.opaque("))
        assertTrue(vm.contains("ExportBackground.effectiveAlpha("))
        assertTrue(vm.contains("\"mp4_fill\""))
        val dlg = src("ui/ExportDialog.kt")
        assertTrue(dlg.contains("ExportBackground.Fill.values()"))
        assertFalse("плейсхолдеры правок не должны попасть в код", Regex("\\$[A-Z]{2,4}\\.").containsMatchIn(vm + dlg))
    }

    @Test fun projectBackgroundIsEditableUndoableAndReset() {
        assertTrue(vm.contains("fun setProjectBackground("))
        assertTrue(vm.contains("ProjectBackground.restored("))
        assertTrue(vm.contains("ProjectBackground.afterSave("))
        assertTrue(vm.contains("background = meta?.background"))   // снимок Undo несёт фон
        assertTrue(vm.contains("_projectBg.value = 0L"))            // закрытие проекта
        assertTrue(src("ui/shell/SettingsDialog.kt").contains("ProjectBackgroundSection(vm)"))
    }

    @Test fun strokeOutsideLayerGrowsTextureFirst() {
        assertTrue(vm.contains("LayerCanvasCover.plan("))
        assertTrue(vm.contains("startLayerGrow("))
        assertTrue(vm.contains("rasterTransactionGate.run grow@{"))
        assertFalse(vm.substringAfter("private fun growPlainLayer(").substringBefore("private fun growCellLayer(").contains("return@run"))
        assertTrue(vm.contains("ExpandedLayerHistory(change)"))
        assertTrue(vm.contains("checkpoint(\"grow-layer\", force = true)"))
    }

    @Test fun selectionUsesSoftCoverageAndVectorOutline() {
        assertTrue(vm.contains("SelectionEdge.ovalCoverage("))
        assertTrue(vm.contains("SelectionEdge.coverage("))
        assertTrue(vm.contains("SelectionEdge.clearSoft("))
        assertTrue(vm.contains("SelectionOutlineMap.toScreen("))
        assertTrue(vm.contains("erase, alphaLock, selMask, selSoft)"))
        assertTrue(screen.contains("so.outline"))
        assertTrue(screen.contains("PathEffect.dashPathEffect"))
    }

    @Test fun layerHandlesWiredIntoGesture() {
        assertTrue(screen.contains("LayerHandlesLayer(vm)"))
        assertTrue(screen.contains("vm.handleDown("))
        assertTrue(screen.contains("vm.handleMove("))
        assertTrue(screen.contains("if (handleCapture) vm.handleUp()"))
        assertTrue(screen.contains("!handleGesture"))   // тап по ручке не выбирает другой слой
        assertTrue(vm.contains("onTransformLayer(st.sx, st.sy, st.rotDeg * handleRotSign, 0f, 0f)"))
        assertTrue(src("ui/theme/AppTheme.kt").contains("\"transform_handles\""))
        assertTrue(src("ui/shell/SettingsDialog.kt").contains("\"Transform Handles\""))
    }
}
