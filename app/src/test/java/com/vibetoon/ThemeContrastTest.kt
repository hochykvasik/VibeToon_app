package com.vibetoon

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.vibetoon.ui.theme.ACCENTS
import com.vibetoon.ui.theme.schemeFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Exercise the actual Compose schemes used by all theme and accent combinations. */
class ThemeContrastTest {
    private fun contrast(a: Color, b: Color): Float {
        val lighter = maxOf(a.luminance(), b.luminance())
        val darker = minOf(a.luminance(), b.luminance())
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    @Test fun textOnFilledControlsAndContainersIsReadableForEveryAccent() {
        val failures = mutableListOf<String>()
        for (dark in listOf(false, true)) for (accent in ACCENTS) {
            val s = schemeFor(accent.color, dark)
            val pairs = listOf(
                Triple("primary", s.onPrimary, s.primary),
                Triple("secondary", s.onSecondary, s.secondary),
                Triple("tertiary", s.onTertiary, s.tertiary),
                Triple("primaryContainer", s.onPrimaryContainer, s.primaryContainer),
                Triple("secondaryContainer", s.onSecondaryContainer, s.secondaryContainer),
                Triple("tertiaryContainer", s.onTertiaryContainer, s.tertiaryContainer),
                Triple("background", s.onBackground, s.background),
                Triple("surface", s.onSurface, s.surface),
                Triple("surfaceVariant", s.onSurfaceVariant, s.surfaceVariant),
                Triple("error", s.onError, s.error),
                Triple("errorContainer", s.onErrorContainer, s.errorContainer)
            )
            for ((role, text, fill) in pairs) {
                val ratio = contrast(text, fill)
                if (ratio < 4.5f) failures += "dark=$dark accent=${accent.name} role=$role contrast=$ratio"
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun accentActionsRemainReadableOnTintedPanels() {
        val failures = mutableListOf<String>()
        for (dark in listOf(false, true)) for (accent in ACCENTS) {
            val s = schemeFor(accent.color, dark)
            val panels = listOf("background" to s.background, "surface" to s.surface,
                "surfaceVariant" to s.surfaceVariant, "primaryContainer" to s.primaryContainer)
            for ((role, panel) in panels) {
                val ratio = contrast(s.primary, panel)
                if (ratio < 4.5f) failures += "dark=$dark accent=${accent.name} panel=$role contrast=$ratio"
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun lightSecondaryAndTertiaryActionsRemainReadableOnPanels() {
        for (accent in ACCENTS) {
            val s = schemeFor(accent.color, false)
            for (panel in listOf(s.background, s.surface, s.surfaceVariant, s.primaryContainer)) {
                assertTrue(accent.name, contrast(s.secondary, panel) >= 4.5f)
                assertTrue(accent.name, contrast(s.tertiary, panel) >= 4.5f)
            }
        }
    }

    @Test fun accentSwatchesKeepTheirOriginalColors() {
        val colors = listOf(0xFF4558E8, 0xFFE84747, 0xFF2FBF62, 0xFFAA4BE8,
            0xFFEB9438, 0xFFE848C8, 0xFF3FA6EA, 0xFF70757D)
        assertEquals(colors.size, ACCENTS.size)
        for ((accent, color) in ACCENTS.zip(colors)) assertEquals(accent.name, Color(color), accent.color)
    }
}
