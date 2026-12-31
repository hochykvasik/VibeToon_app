package com.vibetoon

import com.vibetoon.domain.perf.ScrubCoalescer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Этап 2: коалесценция визуального скраббинга - новейший кадр вместо промежуточных за окно 16 мс. */
class ScrubCoalescerTest {

    @Test fun firstFrameAppliesImmediately() {
        val c = ScrubCoalescer()
        assertFalse(c.shouldDefer(5, 1_000L, currentFrame = 0))
        c.markApplied(5, 1_000L)
    }

    @Test fun rapidStepsDeferAndKeepOnlyNewestPending() {
        val c = ScrubCoalescer()
        assertFalse(c.shouldDefer(1, 0L, currentFrame = 0))
        c.markApplied(1, 0L)
        assertTrue(c.shouldDefer(2, 4L, currentFrame = 1))
        assertTrue(c.shouldDefer(3, 9L, currentFrame = 1))
        assertTrue(c.hasPending())
        assertEquals(3, c.takePending(currentFrame = 1))
        assertNull(c.takePending(currentFrame = 1))
    }

    @Test fun afterIntervalAppliesNewestAndDropsPending() {
        val c = ScrubCoalescer()
        c.shouldDefer(1, 0L, currentFrame = 0); c.markApplied(1, 0L)
        assertTrue(c.shouldDefer(2, 8L, currentFrame = 1))
        // Окно истекло: новейший кадр применяется сразу, старые pending не нужны.
        assertFalse(c.shouldDefer(9, 16L, currentFrame = 1))
        assertNull(c.takePending(currentFrame = 1))
        c.markApplied(9, 16L)
        assertTrue(c.shouldDefer(10, 20L, currentFrame = 9))
    }

    @Test fun backAndForthShakeCoalescesWithinWindow() {
        val c = ScrubCoalescer()
        c.shouldDefer(10, 100L, currentFrame = 9); c.markApplied(10, 100L)
        assertTrue(c.shouldDefer(11, 104L, currentFrame = 10))
        assertTrue(c.shouldDefer(9, 108L, currentFrame = 10))
        assertFalse(c.shouldDefer(10, 112L, currentFrame = 10)) // равен текущему - не откладывается
        assertFalse(c.hasPending())
    }

    @Test fun resetAllowsImmediateApplyAndClearsPending() {
        val c = ScrubCoalescer()
        c.shouldDefer(1, 0L, currentFrame = 0); c.markApplied(1, 0L)
        assertTrue(c.shouldDefer(2, 5L, currentFrame = 1))
        c.reset()
        assertFalse(c.hasPending())
        assertFalse(c.shouldDefer(7, 6L, currentFrame = 1))
    }

    @Test fun pendingEqualToCurrentIsNotReturned() {
        val c = ScrubCoalescer()
        c.shouldDefer(1, 0L, currentFrame = 0); c.markApplied(1, 0L)
        assertTrue(c.shouldDefer(2, 5L, currentFrame = 1))
        assertNull(c.takePending(currentFrame = 2))
    }
}
