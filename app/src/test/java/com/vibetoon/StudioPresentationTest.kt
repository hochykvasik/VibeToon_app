package com.vibetoon

import com.vibetoon.domain.tutorial.CoachMenuTargets
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class StudioPresentationTest {
    private fun source(path: String) = File("src/main/java/com/vibetoon/$path").readText()

    @Test fun tutorialsOpenTheSectionContainingTheirTarget() {
        val sections = mapOf(
            "Тестовый PSD" to "main", "Окно референса…" to "main", "Настройки" to "main",
            "Камера (Pan & Zoom)" to "add", "SVG в текущий проект (векторные слои)" to "add",
            "Сбросить вид холста" to "canvas", "Границы кадра" to "canvas", "Затемнение за камерой" to "canvas",
            "Затемнение вне холста при рисовании" to "canvas"
        )
        assertEquals(CoachMenuTargets.ACTIONS_MENU.toSet(), sections.keys)
        for ((target, section) in sections) assertEquals(target, section, CoachMenuTargets.actionPageFor(target))
        assertEquals("main", CoachMenuTargets.actionPageFor(null))
        assertEquals("main", CoachMenuTargets.actionPageFor("unregistered"))
        assertTrue(source("ui/shell/EditorShell.kt").contains("CoachMenuTargets.actionPageFor(coachTarget)"))
    }

    @Test fun dialogPresentationPreservesDismissalAndSecureWindowPolicy() {
        val alert = source("ui/motion/AlertDialog.kt")
        for (property in listOf("dismissOnBackPress", "dismissOnClickOutside", "securePolicy"))
            assertTrue(property, alert.contains("$property = properties.$property"))
        assertTrue(alert.contains("enabled = properties.dismissOnClickOutside"))
        assertTrue(alert.contains("modifier.motionAppear()"))
        assertTrue(alert.contains("StudioDialogSurface("))
        val adaptive = source("ui/shell/AdaptiveDialog.kt")
        assertTrue(adaptive.contains("StudioDialogSurface("))
        assertTrue(adaptive.contains("scrollable = scrollable"))
        assertTrue(adaptive.contains("overlay?.invoke()"))
        assertTrue(source("ui/shell/StudioDialogSurface.kt").contains("LocalContentColor provides textColor"))
    }

    @Test fun allPopupMenusUseTheSharedPresentation() {
        val offenders = File("src/main/java/com/vibetoon/ui").walkTopDown()
            .filter { it.extension == "kt" && it.name != "DropdownMenu.kt" }
            .filter { it.readText().contains("androidx.compose.material3.DropdownMenu") }
            .map { it.name }.toList()
        assertEquals(emptyList<String>(), offenders)
        val popup = source("ui/motion/DropdownMenu.kt")
        assertTrue(popup.contains("properties = properties"))
        assertTrue(popup.contains("scrollState = scrollState"))
        assertTrue(popup.contains("onDismissRequest = onDismissRequest"))
    }
}
