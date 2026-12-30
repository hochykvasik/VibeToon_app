package com.vibetoon

import com.vibetoon.domain.anim.LiquifyPrefetch
import com.vibetoon.domain.anim.LiquifySource.Key
import org.junit.Assert.*
import org.junit.Test

class LiquifyPrefetchTest {
    private val cache = LiquifyPrefetch()
    private val layer = Key(53, "assets/liq_53.png", 0)
    private val pixels = LiquifyPrefetch.Pixels(2, 1, intArrayOf(-1, 0))

    @Test fun firstStrokeCanTakePrefetchedPixelsExactlyOnce() {
        val read = cache.begin(layer)!!
        assertNull(cache.take(layer))
        assertNull(cache.begin(layer))
        cache.complete(read, pixels)
        assertNull(cache.begin(layer))
        assertSame(pixels, cache.take(layer))
        assertNull(cache.take(layer))
    }

    @Test fun onlyTheSameLayerDrawingAndGenerationMayConsumePixels() {
        cache.complete(cache.begin(layer)!!, pixels)
        assertNull(cache.take(layer.copy(layer = 54)))
        assertNull(cache.take(layer.copy(file = "other.png")))
        assertNull(cache.take(layer.copy(gen = 1)))
        assertSame(pixels, cache.take(layer))
    }

    @Test fun switchingLayersRejectsLateReads() {
        val old = cache.begin(layer)!!
        val other = Key(54, "assets/liq_54.png", 0)
        cache.complete(cache.begin(other)!!, pixels)
        cache.complete(old, null)
        assertSame(pixels, cache.take(other))
    }

    @Test fun reopeningTheSameProjectRejectsReadsFromThePreviousSession() {
        val old = cache.begin(layer)!!
        cache.clear()
        val fresh = cache.begin(layer)!!
        cache.complete(old, pixels)
        assertNull(cache.take(layer))
        cache.complete(fresh, pixels)
        cache.clear()
        assertNull(cache.take(layer))
    }

    @Test fun failedReadAllowsAnotherAttempt() {
        cache.complete(cache.begin(layer)!!, null)
        cache.complete(cache.begin(layer)!!, pixels)
        assertSame(pixels, cache.take(layer))
    }
}
