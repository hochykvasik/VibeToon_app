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

    @Test fun scrubbingBackAndForthDoesNotPublishStaleCell() {
        // Живой сценарий бага «кадр 2 пустой на холсте»: загрузка рисунка кадра A завершается,
        // когда плейхед уже на B. Публиковать показанным A нельзя - нужен повторный updateCells на B.
        val cells = listOf(
            com.vibetoon.domain.project.FrameCell(0, "f1.png"),
            com.vibetoon.domain.project.FrameCell(1, "f2.png"),
            com.vibetoon.domain.project.FrameCell(2, "f3.png"),
        )
        assertTrue(com.vibetoon.domain.project.CellSync.publishable("f1.png", com.vibetoon.domain.project.FrameMath.shownFile(cells, 0, "m.png", null)))
        assertTrue(!com.vibetoon.domain.project.CellSync.publishable("f1.png", com.vibetoon.domain.project.FrameMath.shownFile(cells, 1, "m.png", null)))
        // и обратно: вернулись на A тем же путём, публикация снова разрешена
        assertTrue(com.vibetoon.domain.project.CellSync.publishable("f1.png", com.vibetoon.domain.project.FrameMath.shownFile(cells, 0, "m.png", null)))
    }

    @Test fun newBlankFrameDoesNotInheritCelLayers() {
        // «+ Кадр»: новый чистый рисунок рождается без cel-слоёв предыдущего - воскрешать нечего.
        val cells = listOf(
            com.vibetoon.domain.project.FrameCell(0, "assets/m_c1.png", 1,
                listOf(com.vibetoon.domain.project.CelLayer(1, "assets/cel_old.png"))),
            com.vibetoon.domain.project.FrameCell(1, "assets/m_c2.png", 1,
                listOf(com.vibetoon.domain.project.CelLayer(1, "assets/cel_old2.png"))),
        )
        val edit = com.vibetoon.domain.project.FrameRipple.insertAfter(cells, 1, "assets/m_c3.png", 1, 5, 1000)!!
        val fresh = edit.cells.first { it.start == edit.target }
        assertEquals("assets/m_c3.png", fresh.file)
        assertTrue("новый рисунок чист от cel-слоёв прошлого кадра", fresh.layers.isEmpty())
        // Существующие рисунки свои слои сохранили - и только свои файлы.
        assertEquals("assets/cel_old.png", edit.cells.first { it.file == "assets/m_c1.png" }.layers.single().file)
    }

    @Test fun fillAllLayersOrderIsNearestToTargetFirst() {
        assertEquals(listOf(12, 13, 11), FillReference.orderedRefs(listOf(10, 11, 12, 13, 14), 12, 3))
        assertEquals(listOf(10, 11), FillReference.orderedRefs(listOf(10, 11), 99, 5))
    }
}
