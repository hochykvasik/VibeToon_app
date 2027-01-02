package com.vibetoon

import com.vibetoon.domain.project.CanvasMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CanvasMathTest {
    @Test fun resizeScalesPositionsSizesAndOffsets() {
        val m = CanvasMap.resize(1920, 1080, 960, 540)
        assertEquals(100f, m.x(200f), 0.001f); assertEquals(50f, m.y(100f), 0.001f)
        assertEquals(240f, m.w(480f), 0.001f); assertEquals(-10f, m.dx(-20f), 0.001f)
        assertEquals(0.5f, m.text(1f), 0.001f)
    }

    @Test fun cropShiftsOriginKeepsSizes() {
        val m = CanvasMap.crop(100, 50)
        assertEquals(0f, m.x(100f), 0.001f); assertEquals(150f, m.y(200f), 0.001f)
        assertEquals(480f, m.w(480f), 0.001f); assertEquals(-20f, m.dx(-20f), 0.001f)   // смещение трансформации не двигается
    }

    @Test fun cropValidationAndRatio() {
        assertTrue(CanvasMap.validCrop(1920, 1080, 0, 0, 1920, 1080))
        assertFalse(CanvasMap.validCrop(1920, 1080, 100, 0, 1920, 1080))   // вылезла вправо
        assertFalse(CanvasMap.validCrop(1920, 1080, 0, 0, 10, 10))          // меньше минимума
        assertEquals(540, CanvasMap.keepRatio(1920, 1080, 960))
    }

    // спринт 68 (аудит модуля «Документ»): точные границы рамки и клампы keepRatio
    @Test fun cropBoundaryAndKeepRatioClamp() {
        assertTrue(CanvasMap.validCrop(1920, 1080, 1856, 1016, 64, 64))    // правый/нижний край ровно по холсту, минимум 64
        assertFalse(CanvasMap.validCrop(1920, 1080, 1857, 1016, 64, 64))   // на пиксель за краем
        assertFalse(CanvasMap.validCrop(1920, 1080, 0, 1017, 64, 64))      // на пиксель ниже края
        assertFalse(CanvasMap.validCrop(1920, 1080, 0, 0, 63, 64))         // уже минимума по ширине
        assertFalse(CanvasMap.validCrop(1920, 1080, -1, 0, 64, 64))        // отрицательный левый край
        assertEquals(4096, CanvasMap.keepRatio(100, 100, 99999))           // кламп сверху MAX_SIZE
        assertEquals(64, CanvasMap.keepRatio(1920, 1080, 10))              // кламп снизу MIN_SIZE (5,6 -> 6 -> 64)
        val m = CanvasMap.crop(100, 50)
        assertEquals(-100f, m.x(0f), 0.001f)                               // точка левее рамки уходит в минус, а не в 0
        assertEquals(-50f, m.y(0f), 0.001f)
    }
}
