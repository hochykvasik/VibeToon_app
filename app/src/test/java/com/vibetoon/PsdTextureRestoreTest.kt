package com.vibetoon

import com.vibetoon.domain.project.MEDIA_ID_BASE
import com.vibetoon.domain.render.PsdTextureRestore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PsdTextureRestoreTest {
    @Test fun keepsOnlyPsdLayersInSceneOrderWithoutDuplicates() {
        val scene = intArrayOf(5, MEDIA_ID_BASE + 1, 7, 5, MEDIA_ID_BASE, 0, -1)
        assertArrayEquals(intArrayOf(5, 7, 0), PsdTextureRestore.ids(scene, MEDIA_ID_BASE))
    }

    @Test fun emptyWhenSceneHasOnlyMedia() {
        assertArrayEquals(IntArray(0), PsdTextureRestore.ids(intArrayOf(MEDIA_ID_BASE + 3), MEDIA_ID_BASE))
    }

    /** Пересоздание GL-контекста: PSD-слои перезагружаются вместе с медиа, а не остаются без текстур. */
    @Test fun glRestoreReloadsPsdTexturesAfterMedia() {
        val src = File("src/main/java/com/vibetoon/ui/MainViewModel.kt").readText()
        val start = src.indexOf("private fun scheduleGlRestore()")
        val end = src.indexOf("pushEvictable()", start)
        assertTrue("scheduleGlRestore not found", start >= 0 && end > start)
        val body = src.substring(start, end)
        val media = body.indexOf("restoreMediaTextures(pid)")
        val psd = body.indexOf("restorePsdTextures(pid)")
        assertTrue("PSD restore missing in scheduleGlRestore", psd > media && media >= 0)
    }
}
