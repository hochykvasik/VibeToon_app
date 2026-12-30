package com.vibetoon

import com.vibetoon.domain.input.StrokeStabilizer
import org.junit.Assert.*
import org.junit.Test

class StrokeStabilizerTest {
    @Test fun offIsImmediateAndCancelStopsOutput() {
        val s=StrokeStabilizer(); val o=FloatArray(2)
        s.beginPoint(2f,3f); assertTrue(s.point(8f,9f,o)); assertEquals(8f,o[0],0f); assertEquals(9f,o[1],0f)
        s.cancel(); assertFalse(s.point(1f,1f,o)); assertEquals(0,s.finishPoint(o))
    }
    @Test fun beginHasNoDelayAndStrengthIsClamped() {
        val s=StrokeStabilizer(); s.mode=StrokeStabilizer.Mode.EMA; s.strength=4f; s.warmup=4
        assertEquals(.92f,s.strength,.0001f); val o=FloatArray(2); s.beginPoint(0f,0f); s.point(10f,0f,o)
        assertTrue(o[0] > 0f && o[0] < 10f)
    }
    @Test fun finishTapersAtMostFourAndNoAllocationsRequired() {
        val s=StrokeStabilizer(); s.mode=StrokeStabilizer.Mode.EMA; s.strength=.8f
        val o=FloatArray(2); s.beginPoint(0f,0f); repeat(3){s.point(10f,0f,o)}
        assertTrue(s.finishPoint(o) <= 4); assertFalse(s.isActive())
    }
}
