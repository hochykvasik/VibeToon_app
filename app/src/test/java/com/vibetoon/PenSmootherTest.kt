package com.vibetoon

import com.vibetoon.domain.input.PenSmoother
import org.junit.Assert.*
import org.junit.Test

class PenSmootherTest {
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
