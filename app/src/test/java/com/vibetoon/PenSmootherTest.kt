package com.vibetoon

import com.vibetoon.domain.input.PenSmoother
import org.junit.Assert.*
import org.junit.Test

class PenSmootherTest {
    @Test fun strongerLevelReducesAlternatingJitter() {
        fun amplitude(level: Int): Float {
            val p = PenSmoother()
            p.begin(0f, 0f, level)
            repeat(60) { p.move(it.toFloat(), if (it % 2 == 0) 10f else -10f) }
            return kotlin.math.abs(p.y)
        }
        assertEquals(10f, amplitude(0), 0f)
        assertTrue(amplitude(10) < amplitude(5) / 2)
    }

    @Test fun offStartStrengthReleaseAndCancel() {
        val filter = PenSmoother()
        filter.begin(4f, 5f, 0)
        filter.move(14f, 15f)
        assertEquals(14f, filter.x, 0f)
        assertFalse(filter.finish())
        filter.begin(4f, 5f, 10)
        assertEquals(4f, filter.x, 0f)
        filter.move(14f, 15f)
        assertEquals(6.5f, filter.x, .001f)
        assertTrue(filter.finish())
        assertEquals(15f, filter.y, 0f)
        filter.begin(0f, 0f, 5)
        filter.move(7f, 9f)
        filter.cancel()
        assertFalse(filter.finish())
    }
}
