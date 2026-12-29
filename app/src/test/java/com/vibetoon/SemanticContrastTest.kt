package com.vibetoon

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.vibetoon.ui.projects.TUTORIALS
import com.vibetoon.ui.projects.tutorialStepInk
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SemanticContrastTest {
    private fun contrast(a: Color, b: Color): Float =
        (maxOf(a.luminance(), b.luminance()) + 0.05f) /
            (minOf(a.luminance(), b.luminance()) + 0.05f)

    @Test fun stepNumbersHaveReadableInkForEveryTutorialColor() {
        for (tutorial in TUTORIALS) {
            assertTrue(tutorial.title, contrast(tutorialStepInk(tutorial.color), tutorial.color) >= 4.5f)
        }
    }

    @Test fun brushSandboxHintRetainsReadableInkOnItsWhitePaper() {
        val source = File("src/main/java/com/vibetoon/ui/shell/BrushStudioDialog.kt").readText()
        val hint = source.lineSequence().first { it.contains("Проведите здесь, чтобы попробовать кисть") }
        assertTrue(hint.contains("Color(0xFF616161)"))
        assertTrue(contrast(Color(0xFF616161), Color.White) >= 4.5f)
    }
}
