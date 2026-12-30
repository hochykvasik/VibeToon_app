package com.vibetoon

import com.vibetoon.domain.perf.FrameThumbStore
import com.vibetoon.domain.project.OnionPlayback
import com.vibetoon.domain.raster.FillReference
import com.vibetoon.domain.render.PlaySceneCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Регрессии быстрого скраббинга/Play покадровки: ключи миниатюр без stat с UI-потока, инвалидация
 * предсобранных сцен Play, защита кальки от дублей с активным стеком и порядок образцов Fill.
 */
class CelScrubRegressionTest {

    @Test fun thumbStatIsNotServedFromRememberedStateAfterInvalidateWithinTtl() {
        val store = FrameThumbStore<String>(1_000_000L, { 16L })
        var stats = 0
        val stat: (String) -> LongArray? = { stats++; longArrayOf(10L, 100L) }
        val key = store.keyOf("assets/a.png", 1_000L, stat)!!
        assertEquals(1, stats)
        val gen = store.begin(key)!!
        assertTrue(store.finish(key, gen, "img", key))
        // finish вынуждает свежий stat при следующем запросе
        assertEquals(key, store.keyOf("assets/a.png", 2_000L, stat))
        assertEquals(2, stats)
        // В пределах TTL ключ отдаётся из памяти - без stat.
        assertEquals(key, store.cachedKey("assets/a.png", 2_500L))
        // Перезапись файла в пределах TTL: invalidate сбрасывает запомненный stat...
        store.invalidate("assets/a.png")
        assertNull(store.cachedKey("assets/a.png", 2_600L))
        // ...но прежняя миниатюра остаётся доступной для показа, пока новая не декодирована.
        assertEquals(key, store.latestKey("assets/a.png"))
    }

    @Test fun playSceneCacheClearDropsPrebuiltScenes() {
        val cache = PlaySceneCache<String>(1_000L) { it.length.toLong() }
        cache.put(3, "scene")
        assertEquals("scene", cache.get(3))
        cache.clear()
        assertNull(cache.get(3))
        assertEquals(0, cache.size)
    }

    @Test fun onionDuplicateCheckCoversActiveCelStackFiles() {
        assertTrue(OnionPlayback.duplicatesOwner("assets/n.png", "assets/own.png", "assets/cur.png", "assets/other.png", "assets/n.png"))
        assertTrue(!OnionPlayback.duplicatesOwner("assets/n.png", "assets/own.png", "assets/cur.png", "assets/other.png"))
    }

    @Test fun fillAllLayersOrderIsNearestToTargetFirst() {
        assertEquals(listOf(12, 13, 11), FillReference.orderedRefs(listOf(10, 11, 12, 13, 14), 12, 3))
        assertEquals(listOf(10, 11), FillReference.orderedRefs(listOf(10, 11), 99, 5))
    }
}
