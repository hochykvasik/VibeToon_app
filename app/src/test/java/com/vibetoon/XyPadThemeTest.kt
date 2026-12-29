package com.vibetoon

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.vibetoon.ui.inspector.xyPadAccent
import com.vibetoon.ui.theme.ACCENTS
import com.vibetoon.ui.theme.schemeFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class XyPadThemeTest {
    private fun contrast(a: Color, b: Color): Float =
        (maxOf(a.luminance(), b.luminance()) + 0.05f) /
            (minOf(a.luminance(), b.luminance()) + 0.05f)

    @Test fun linkedAxisLabelIsReadableInEveryThemeAndAccent() {
        for (dark in listOf(false, true)) for (accent in ACCENTS) {
            val scheme = schemeFor(accent.color, dark)
            val teal = xyPadAccent(scheme.surface)
            val section = scheme.surfaceVariant.copy(alpha = 0.35f).compositeOver(scheme.surface)
            for (panel in listOf(scheme.background, scheme.surface, scheme.surfaceVariant, section)) {
                val fill = teal.copy(alpha = 0.18f).compositeOver(panel)
                val ratio = contrast(teal, fill)
                assertTrue("dark=" + dark + " accent=" + accent.name + " linkedAxisContrast=" + ratio, ratio >= 4.5f)
            }
        }
    }

    @Test fun linkedAxesRetainTheirOwnSemanticColorAcrossAccents() {
        for (dark in listOf(false, true)) {
            val first = xyPadAccent(schemeFor(ACCENTS.first().color, dark).surface)
            for (accent in ACCENTS) {
                assertEquals(first, xyPadAccent(schemeFor(accent.color, dark).surface))
            }
        }
        assertTrue(xyPadAccent(Color.White) != xyPadAccent(Color.Black))
    }
}
