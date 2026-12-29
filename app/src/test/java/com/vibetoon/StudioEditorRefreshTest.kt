package com.vibetoon

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class StudioEditorRefreshTest {
    private fun source(path: String) = File("src/main/java/com/vibetoon/ui/$path").readText()

    @Test fun effectLibraryUsesThemeColorsAndReadableAdaptiveCards() {
        val s = source("inspector/EffectLibrary.kt")
        val dialog = s.substringAfter("fun EffectLibraryDialog(").substringBefore("fun EffectThumb(")
        assertTrue(dialog.contains("color = scheme.background"))
        assertTrue(dialog.contains("contentColor = scheme.onBackground"))
        assertTrue(dialog.contains("GridCells.Adaptive(156.dp)"))
        assertFalse(dialog.contains("color = Navy"))
        assertFalse(dialog.contains("color = Color.White"))
        assertTrue(dialog.contains("onPick(d.type)"))
    }

    @Test fun groupedLayerMenuPreservesEveryAction() {
        val s = source("shell/EditorShell.kt").substringAfter("private fun LayerContextMenu(").substringBefore("private fun LayerPropsPanel(")
        for (event in listOf("vm.toggleSelect(l.id)", "onRename(l.id)", "vm.toggleLocked(l.id)", "vm.copyLayer(l.id)",
            "vm.pasteAbove(l.id)", "vm.duplicateSelected()", "vm.moveLayerToEdge(l.id, top = true)",
            "vm.moveLayerToEdge(l.id, top = false)", "vm.deleteSelected()", "vm.clearLayer(l.id)",
            "vm.toggleClipMask(l.id)", "vm.rasterizeLayer(l.id)", "vm.mergeDown(l.id)", "vm.mergeVisible()",
            "onSymbolMode(l.id)", "vm.createSymbol(l.id)", "vm.enterSymbol(l.id)", "vm.openMarkerPanel(l.id)",
            "vm.addLayerMask(l.id)", "vm.deleteMask(l.id)")) assertTrue(event, s.contains(event))
        assertTrue(s.contains("remember(expanded, l.id)"))
        assertTrue(s.contains("destructive = title in listOf"))
    }

    @Test fun compactToolWindowsShareOpaqueThemeSurface() {
        val surface = source("shell/StudioFloatingSurface.kt")
        assertTrue(surface.contains("glassPanelColor(com.vibetoon.domain.ui.GlassSurfacePolicy.Preset.FLOATING_PANEL)"))
        assertTrue(surface.contains("maxOf(0.98f, panelColor.alpha)"))
        assertTrue(surface.contains("contentColor = MaterialTheme.colorScheme.onSurface"))
        for (file in listOf("ColorWindowOverlay.kt", "ParamPadOverlay.kt", "SymbolDialogs.kt", "shell/CleanBrushPicker.kt", "shell/Coach.kt"))
            assertTrue(file, source(file).contains("StudioFloatingSurface("))
        assertFalse(source("SymbolDialogs.kt").contains("0xFF7E57C2"))
    }

    @Test fun inspectorRetainsInteractiveNumberFieldAndRelationships() {
        val s = source("inspector/InspectorPanel.kt")
        assertTrue(s.contains("fun NumberField("))
        for (token in listOf("pointerInput", "onDrag", "setParent", "StudioSection"))
            assertTrue(token, s.contains(token))
    }

    @Test fun loopValidationUsesAccessibleThemeErrorColor() {
        val s = source("timeline/TimelinePanel.kt").substringAfter("fun FrameCycleDialog(").substringBefore("private val CYCLE_REPEATS")
        assertTrue(s.contains("color = MaterialTheme.colorScheme.error"))
        assertFalse(s.contains("Color(0xFFE57373)"))
    }
}
