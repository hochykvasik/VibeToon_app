package com.vibetoon

import com.vibetoon.domain.perf.ScrubCoalescer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Финальный раунд: адаптивная очередь скрабба вместо выбрасывания кадров окном 16 мс. */
class ScrubCoalescerTest {

    @Test fun adjacentFrameAppliesImmediately() {
        val c = ScrubCoalescer()
        c.offer(1, currentFrame = 0)
        assertEquals(1, c.pollNext(currentFrame = 0))
        c.markApplied(1, 0L, costMs = 4f)
        assertFalse(c.hasPending())
    }

    @Test fun shortPathPlaysEveryFrameWhileStepIsCheap() {
        val c = ScrubCoalescer()
        c.offer(3, currentFrame = 0)
        assertEquals(1, c.pollNext(currentFrame = 0))
        c.markApplied(1, 8L, costMs = 3f)
        assertEquals(2, c.pollNext(currentFrame = 1))
        c.markApplied(2, 16L, costMs = 3f)
        assertEquals(3, c.pollNext(currentFrame = 2))
        c.markApplied(3, 24L, costMs = 3f)
        assertFalse(c.hasPending())
        assertNull(c.pollNext(currentFrame = 3))
    }

    @Test fun expensiveStepStillPlaysEveryIntermediateFrame() {
        val c = ScrubCoalescer()
        c.offer(3, currentFrame = 0)
        assertEquals(1, c.pollNext(currentFrame = 0))
        c.markApplied(1, 8L, costMs = 60f)
        // Дорогой холодный шаг НЕ выбрасывает середину короткого пути: кадры идут по одному.
        // (Пропуск по стоимости оставлял на устройстве при быстром 1↔6 только концы жеста.)
        assertEquals(2, c.pollNext(currentFrame = 1))
        c.markApplied(2, 16L, costMs = 60f)
        assertEquals(3, c.pollNext(currentFrame = 2))
        c.markApplied(3, 24L, costMs = 60f)
        assertFalse(c.hasPending())
    }

    @Test fun expensiveBackwardPathStillPlaysEveryFrame() {
        val c = ScrubCoalescer()
        c.offer(7, currentFrame = 10)
        assertEquals(9, c.pollNext(currentFrame = 10))
        c.markApplied(9, 8L, costMs = 90f)
        assertEquals(8, c.pollNext(currentFrame = 9))
        c.markApplied(8, 16L, costMs = 90f)
        assertEquals(7, c.pollNext(currentFrame = 8))
        c.markApplied(7, 24L, costMs = 90f)
        assertFalse(c.hasPending())
    }

    @Test fun longJumpAppliesNewestTargetImmediately() {
        val c = ScrubCoalescer()
        c.offer(100, currentFrame = 0)
        assertEquals(100, c.pollNext(currentFrame = 0))
        c.markApplied(100, 0L, costMs = 2f)
        assertFalse(c.hasPending())
    }

    @Test fun newestOfferReplacesOldPath() {
        val c = ScrubCoalescer()
        c.offer(2, currentFrame = 0)
        assertEquals(1, c.pollNext(currentFrame = 0))
        c.markApplied(1, 8L, costMs = 2f)
        c.offer(5, currentFrame = 1)
        assertEquals(5, c.newest())
        assertEquals(2, c.pollNext(currentFrame = 1))
        c.markApplied(2, 16L, costMs = 2f)
        assertEquals(3, c.pollNext(currentFrame = 2))
    }

    @Test fun backwardPathPlaysInReverse() {
        val c = ScrubCoalescer()
        c.offer(7, currentFrame = 10)
        assertEquals(9, c.pollNext(currentFrame = 10))
        c.markApplied(9, 8L, costMs = 2f)
        assertEquals(8, c.pollNext(currentFrame = 9))
        c.markApplied(8, 16L, costMs = 2f)
        assertEquals(7, c.pollNext(currentFrame = 8))
    }

    @Test fun returningToCurrentClearsQueueAndSettleTakesNewest() {
        val c = ScrubCoalescer()
        c.offer(4, currentFrame = 0)
        assertTrue(c.hasPending())
        c.offer(0, currentFrame = 0)
        assertFalse(c.hasPending())
        assertNull(c.takePending(currentFrame = 0))

        c.offer(9, currentFrame = 0)
        assertEquals(9, c.takePending(currentFrame = 0))
        assertFalse(c.hasPending())
        assertNull(c.takePending(currentFrame = 9))
    }

    @Test fun resetClearsQueueAndMeasuredCost() {
        val c = ScrubCoalescer()
        c.offer(3, currentFrame = 0)
        c.pollNext(currentFrame = 0)
        c.markApplied(1, 0L, costMs = 40f)
        c.reset()
        assertFalse(c.hasPending())
        assertEquals(0f, c.lastStepCostMs(), 0f)
        c.offer(2, currentFrame = 0)
        assertEquals(1, c.pollNext(currentFrame = 0))
    }
}
