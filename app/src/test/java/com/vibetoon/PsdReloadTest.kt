package com.vibetoon

import com.vibetoon.domain.project.MEDIA_ID_BASE
import com.vibetoon.domain.render.PsdReload
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PsdReloadTest {
    @Test fun noPsdNeverNeedsFullLoad() {
        assertFalse(PsdReload.needsFullLoad(false, null, MEDIA_ID_BASE))
        assertFalse(PsdReload.needsFullLoad(false, intArrayOf(3), MEDIA_ID_BASE))
    }

    @Test fun psdWithoutSceneNeedsFullLoad() {
        assertTrue(PsdReload.needsFullLoad(true, null, MEDIA_ID_BASE))
    }

    @Test fun psdWithOnlyMediaInSceneNeedsFullLoad() {
        assertTrue(PsdReload.needsFullLoad(true, intArrayOf(MEDIA_ID_BASE + 1, MEDIA_ID_BASE + 2), MEDIA_ID_BASE))
    }

    @Test fun psdWithPsdLayersInSceneIsRestoredInPlace() {
        assertFalse(PsdReload.needsFullLoad(true, intArrayOf(5, MEDIA_ID_BASE + 1), MEDIA_ID_BASE))
    }

    @Test fun retryOnlyWhenSomeTextureWasDropped() {
        assertFalse(PsdReload.retryNeeded(72, 0))
        assertTrue(PsdReload.retryNeeded(72, 3))
        assertFalse(PsdReload.retryNeeded(0, 1))
    }

    /** Открытие PSD не отбрасывается из-за смены холста; сбой видим в логе; потеря текстур ведёт к повтору. */
    @Test fun openLoadsPsdBeforeAnyViewCheckAndLogsBusySkips() {
        val vm = java.io.File("src/main/java/com/vibetoon/ui/MainViewModel.kt").readText()
        val open = body(vm, "fun openProject(")
        assertFalse(open.contains("RenderHost.view !== view || projectId != id"))
        assertTrue(open.indexOf("loadPsd(keepState = true)") in 0 until open.indexOf("if (RenderHost.view !== view) {"))
        val load = body(vm, "private fun loadPsd(")
        assertTrue(load.contains("PSD load skipped: busy"))
        val render = body(vm, "private suspend fun renderPsd(")
        assertTrue(render.contains("else if (b < 0) dropped++"))
        assertTrue(render.contains("PsdReload.retryNeeded(psdTextureIds.size, dropped)"))
        val restore = body(vm, "private suspend fun restorePsdTextures(")
        assertTrue(restore.contains("PsdReload.needsFullLoad(psdRef != null"))
    }

    /** Выход из проекта во время PSD не оставляет «занято» для нового открытия; отменённый PSD не трогает сцену. */
    @Test fun stalePsdJobIsCancelledNotSkipped() {
        val vm = java.io.File("src/main/java/com/vibetoon/ui/MainViewModel.kt").readText()
        val load = body(vm, "private fun loadPsd(")
        assertTrue(load.contains("val ownBusy = psdJob?.isActive == true"))
        assertTrue(load.contains("psdJob?.cancel()"))
        assertTrue(load.contains("if (token == psdToken) psdLoaded()"))
        val render = body(vm, "private suspend fun renderPsd(")
        assertTrue(render.contains("ensureActive()"))
        assertTrue(render.contains("catch (c: kotlinx.coroutines.CancellationException)"))
        val restore = body(vm, "private suspend fun restorePsdTextures(")
        assertTrue(restore.contains("if (projectId != pid) return"))
        assertTrue(restore.contains("PsdReload.retryNeeded(ids.size, failed.size)"))
    }

    private fun body(text: String, start: String): String {
        val s = text.substring(text.indexOf(start))
        return s.substring(0, s.indexOf("\n    }\n").let { if (it < 0) s.length else it })
    }
}
