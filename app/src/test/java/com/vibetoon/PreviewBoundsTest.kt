package com.vibetoon

import com.vibetoon.domain.project.PreviewBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PreviewBoundsTest {
    private fun preview(border: Int = 0xff333338.toInt()) = IntArray(64 * 36) {
        if (it % 64 in 8..39 && it / 64 in 2..19) -1 else border
    }

    @Test fun recognizesOffCenterCanvas() {
        assertEquals(PreviewBounds(8, 2, 32, 18), PreviewBounds.detect(preview(), 64, 36, 1920, 1080))
    }

    @Test fun ignoresDifferentAspectOrMissingCanvas() {
        assertNull(PreviewBounds.detect(preview(), 64, 36, 1080, 1920))
        assertNull(PreviewBounds.detect(IntArray(64 * 36) { 0xff333338.toInt() }, 64, 36, 1920, 1080))
    }

    @Test fun preservesFullBleedAndTransparentArtwork() {
        assertNull(PreviewBounds.detect(preview(0), 64, 36, 1920, 1080))
        assertNull(PreviewBounds.detect(preview().apply { this[0] = -1 }, 64, 36, 1920, 1080))
    }
}
