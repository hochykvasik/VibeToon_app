package com.vibetoon

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * P1 экспорт: пул FBO редактора откладывается на время экспорта, пул экспорта нужного размера переиспользуется,
 * setViewport во время смены размера экспорта не освобождает эти цели, потеря контекста очищает списки без glDelete.
 * Поведение GL проверяется на устройстве; здесь - проводка вызовов в исходнике.
 */
class Release0901ExportPoolTest {

    private fun file(p: String): File = listOf(File(p), File("app/$p")).first { it.exists() }
    private fun cpp(p: String) = file("src/main/cpp/$p").readText()

    @Test fun beginExportStashesEditorPoolAndSizesWithoutRelease() {
        val c = cpp("render/Renderer.cpp")
        val begin = c.substringAfter("void Renderer::beginExport(").substringBefore("int Renderer::captureToTexture(")
        assertTrue("пул редактора откладывается", begin.contains("if (!snapshotActive_) stashEditorTargets(width, height);"))
        assertTrue("setViewport в экспорте не освобождает цели", begin.contains("exportSizing_ = true;") && begin.contains("exportSizing_ = false;"))
        assertTrue("прямой releaseTargets на входе убран", !begin.contains("releaseTargets()"))
    }

    @Test fun endExportKeepsExportPoolAndRestoresEditorBeforeViewportChange() {
        val c = cpp("render/Renderer.cpp")
        val end = c.substringAfter("void Renderer::endExport() {").substringBefore("void Renderer::setCanvas(")
        val store = end.indexOf("storeExportTargets();")
        val vp = end.indexOf("setViewport(savedW_, savedH_);")
        assertTrue(store > 0 && vp > store)
        assertTrue(end.substring(0, store + "storeExportTargets();".length).contains("if (!snapshotActive_) storeExportTargets();"))
        assertTrue(end.substring(vp - 60, vp + 40).contains("exportSizing_ = true;"))
    }

    @Test fun setViewportSkipsReleaseOnlyForExportSizing() {
        val c = cpp("render/Renderer.cpp")
        val vp = c.substringAfter("void Renderer::setViewport(").substringBefore("LOGI(\"viewport")
        assertTrue(vp.contains("if (!snapshotActive_ && !exportSizing_) releaseTargets();"))
    }

    @Test fun stashAndStoreHelpersKeepGroupsAndNeverDeleteLostHandles() {
        val c = cpp("render/Renderer.cpp")
        val stash = c.substringAfter("void Renderer::stashEditorTargets(").substringBefore("void Renderer::storeExportTargets()")
        assertTrue("группы редактора сбрасываются", stash.contains("dropGroupCache();"))
        assertTrue("пул нужного размера переиспользуется", stash.contains("if (expW_ == w && expH_ == h)"))
        val store = c.substringAfter("void Renderer::storeExportTargets()").substringBefore("void Renderer::releaseExportCache()")
        assertTrue("кэш групп экспорта не переиспользуется", store.contains("dropGroupCache();"))
        val lost = c.substringAfter("snapPool_.clear(); snapCreated_ = 0;").substringBefore("// рисование: id объектов")
        assertTrue(lost.contains("edPool_.clear();") && lost.contains("expPool_.clear();"))
        assertTrue("при потере контекста glDelete не вызывается", !lost.contains("glDelete"))
        assertTrue("releaseTargets освобождает кэш экспорта", c.substringAfter("void Renderer::releaseTargets()").substringBefore("void Renderer::releaseReadTarget()").contains("releaseExportCache();"))
    }

    @Test fun headerDeclaresTheNewPoolState() {
        val h = file("src/main/cpp/render/Renderer.h").readText()
        for (name in listOf("edPool_", "edCreated_", "edBackdropTex_", "edBackdropFbo_", "edStashed_", "expPool_", "expCreated_",
            "expBackdropTex_", "expBackdropFbo_", "expW_", "expH_", "exportSizing_", "stashEditorTargets(", "storeExportTargets(", "releaseExportCache("))
            assertTrue(name, h.contains(name))
    }
}
