package com.vibetoon

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.vibetoon.ui.theme.ACCENTS
import com.vibetoon.ui.theme.schemeFor
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TimelineRulerThemeTest {
    private fun source() = File("src/main/java/com/vibetoon/ui/timeline/TimelinePanel.kt").readText()
    private fun contrast(a: Color, b: Color): Float =
        (maxOf(a.luminance(), b.luminance()) + 0.05f) / (minOf(a.luminance(), b.luminance()) + 0.05f)

    @Test fun rulerLabelsHaveContrastInEveryThemeAndAccent() {
        for (dark in listOf(false, true)) for (accent in ACCENTS) {
            val scheme = schemeFor(accent.color, dark)
            assertTrue("dark=$dark ${accent.name}", contrast(scheme.onSurfaceVariant, scheme.surfaceVariant) >= 4.5f)
        }
    }

    @Test fun rulerDrawUsesCurrentThemeInkWithCachedGeometry() {
        val source = source()
        assertTrue(source.contains("val rulerTextColor = MaterialTheme.colorScheme.onSurfaceVariant"))
        assertTrue(source.contains("val rulerTickColor = rulerTextColor.copy(alpha = 0.65f)"))
        assertTrue(source.contains("drawLine(rulerTickColor, Offset(x,"))
        assertTrue(source.contains("drawText(label, color = rulerTextColor,"))
    }

    @Test fun symbolLabelsAlsoSupplyThemeColorAtDrawTime() {
        val source = source()
        assertTrue(source.contains("drawText(label, color = textColor,"))
        assertTrue(source.contains("drawText(labelLayout, color = textColor.copy(alpha = 0.85f),"))
        assertFalse(source.contains("style = TextStyle(fontSize = 9.sp, color = textColor)"))
        assertFalse(source.contains("style = TextStyle(fontSize = 8.sp, color = textColor.copy(alpha = 0.85f))"))
    }
}
