package com.vibetoon

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * P1 экспорта: цели readback-снимка одного размера живут между кадрами (без пересоздания FBO на каждом кадре),
 * recordable-конфиг контекста редактора, чётные размеры видео. Проверка текста (JVM без GL и NDK).
 */
class P1ExportCacheWiringTest {
    private fun src(path: String): String = (File(path).takeIf { it.isFile } ?: File("app/$path")).readText()
    private val renderer by lazy { src("src/main/cpp/render/Renderer.cpp") }
    private val header by lazy { src("src/main/cpp/render/Renderer.h") }
    private val view by lazy { src("src/main/java/com/vibetoon/render/VtGLSurfaceView.kt") }
    private val exporter by lazy { src("src/main/java/com/vibetoon/render/VideoExporter.kt") }

    /** Тело функции C++ верхнего уровня: от сигнатуры до закрывающей скобки в первом столбце. */
    private fun cppBody(start: String): String {
        val i = renderer.indexOf(start)
        assertTrue("нет $start", i >= 0)
        return renderer.substring(i, renderer.indexOf("\n}\n", i).also { assertTrue(it > i) })
    }

    @Test fun captureReusesReadbackAndSnapshotTargets() {
        val cap = cppBody("bool Renderer::captureFrame(")
        assertTrue(cap.contains("ensureReadTarget(w, h)"))
        assertFalse("цель readback не пересоздаётся на каждом кадре", cap.contains("glGenTextures(1, &tex)") || cap.contains("glGenFramebuffers(1, &fbo)"))
        assertFalse("цели снимка не освобождаются безусловно в конце кадра", cap.contains("releaseTargets();"))
        assertTrue(cap.contains("if (snapW_ != w || snapH_ != h) releaseSnapCache();"))
        assertTrue(cap.contains("fboPool_ = std::move(snapPool_)"))
        assertTrue(cap.contains("snapPool_ = std::move(fboPool_)"))
        assertTrue(cap.contains("snapshotActive_ = true;") && cap.contains("snapshotActive_ = false;"))
        // кэш редактора и эффекты возвращаются как прежде
        assertTrue(cap.contains("fboPool_ = std::move(editorPool);"))
    }

    @Test fun exportAndViewportKeepSnapshotTargetsInsideCapture() {
        val begin = cppBody("void Renderer::beginExport(")
        // экспорт: пул редактора откладывается (stash), а не удаляется; смена размера экспорта цели не трогает
        assertTrue(begin.contains("if (!snapshotActive_) stashEditorTargets(width, height);"))
        assertFalse(begin.contains("\n    releaseTargets();"))
        val viewport = cppBody("void Renderer::setViewport(")
        assertTrue(viewport.contains("if (!snapshotActive_ && !exportSizing_) releaseTargets();"))
    }

    @Test fun endOfExportFreesSnapshotCacheAndReleaseFreesAll() {
        val end = cppBody("void Renderer::endExport() {")
        assertTrue(end.indexOf("releaseSnapCache()") in 0 until end.indexOf("if (!exportMode_) return;"))
        assertTrue(cppBody("void Renderer::release() {").contains("releaseSnapCache();"))
        // потеря контекста: id прошлого контекста не удаляются, только сбрасываются
        assertTrue(renderer.contains("snapPool_.clear(); snapCreated_ = 0; snapBackdropTex_ = snapBackdropFbo_ = 0;"))
    }

    @Test fun readbackHelpersReleaseBeforeRecreate() {
        val ensure = cppBody("bool Renderer::ensureReadTarget(")
        assertTrue(ensure.contains("if (readTex_ && readFbo_ && readW_ == w && readH_ == h) return true;"))
        assertTrue(ensure.contains("releaseReadTarget();"))
        assertTrue(ensure.contains("if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) { releaseReadTarget(); return false; }"))
        assertTrue(header.contains("bool snapshotActive_ = false;"))
        assertTrue(header.contains("GLuint readTex_ = 0, readFbo_ = 0;"))
    }

    @Test fun editorContextIsRecordableAndChosenBeforeRenderer() {
        assertTrue(view.contains("setEGLConfigChooser(ExportConfigChooser())"))
        assertTrue(view.indexOf("setEGLConfigChooser(") < view.indexOf("setRenderer(vtRenderer)"))
        assertTrue(view.contains("EGL_RECORDABLE_ANDROID = 0x3142"))
        assertTrue(view.contains("RGB565") && view.contains("recordable"))
    }

    @Test fun exportSizeValidationAllowsEvenSides() {
        assertTrue(exporter.contains("spec.width % 2 != 0 || spec.height % 2 != 0"))
        assertFalse(exporter.contains("% 16"))
        assertTrue(exporter.contains("logEncoder(\"surface\", c, format, spec)") && exporter.contains("logEncoder(\"yuv\", c, format, spec)"))
    }
}
