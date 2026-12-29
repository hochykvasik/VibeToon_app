package com.vibetoon

import com.vibetoon.domain.perf.ScrubRequestCoalescer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScrubRequestCoalescerTest {
    @Test fun emitsNewestRequestOnlyAfterInterval() {
        val c = ScrubRequestCoalescer(45)
        assertEquals(1, c.offer(1, 0))
        assertNull(c.offer(2, 20))
        assertEquals(3, c.offer(3, 45))
        assertNull(c.offer(3, 90))
    }

    @Test fun resetAllowsImmediateRequest() {
        val c = ScrubRequestCoalescer(45)
        c.offer(1, 100)
        c.reset()
        assertEquals(9, c.offer(9, 101))
    }
}
