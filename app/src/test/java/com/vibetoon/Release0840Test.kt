package com.vibetoon

import com.vibetoon.domain.anim.PhysMath
import com.vibetoon.domain.anim.SymbolMeshAlpha
import com.vibetoon.domain.input.TiltMath
import com.vibetoon.domain.project.OnionPlayback
import com.vibetoon.domain.render.PlaybackProxy
import com.vibetoon.domain.render.SymbolResolution
import com.vibetoon.domain.render.TextureMemoryReport
import com.vibetoon.domain.ui.XyPadMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 0.8.40: камера, X–Y, символы, таймлайн планшета, кости, групповые FX, перо/физика, .vtelem, калька, память GPU. */
class Release0840Test {
    private fun src(path: String) = File("src/main/java/com/vibetoon/$path").readText()
    private val vm by lazy { src("ui/MainViewModel.kt") }

    private fun body(text: String, start: String): String {
        val i = text.indexOf(start)
        assertTrue("нет $start", i >= 0)
        var depth = 0; var j = text.indexOf('{', i)
        val from = j
        while (j < text.length) {
            if (text[j] == '{') depth++ else if (text[j] == '}') { depth--; if (depth == 0) break }
            j++
        }
        return text.substring(from, j + 1)
    }

    // ---- §1 камера: выключенная/скрытая камера не двигает сцену ----

    @Test fun disabledCameraIsHardGated() {
        val now = body(vm, "private fun cameraIdNow(")
        for (s in listOf("hiddenByEye(cam)", "visibleAt(f) == false", "SceneCanvas.visibleIn(", "opacity <= 0f"))
            assertTrue("cameraIdNow: $s", now.contains(s))
        assertTrue(src("domain/render/SceneBuilder.kt").contains("fun cameraActive(roots: List<Node>, cameraId: Int, transforms: Map<Int, LayerTransform>): Boolean"))
    }

    // ---- §2 X–Y ----

    @Test fun linkedXyFieldsMoveTogether() {
        assertEquals(15f to 25f, XyPadMath.applyLinkedField(10f, 20f, 15f, editingX = true, linked = true))
        assertEquals(15f to 20f, XyPadMath.applyLinkedField(10f, 20f, 15f, editingX = true, linked = false))
        assertEquals(7f to 17f, XyPadMath.applyLinkedField(10f, 20f, 17f, editingX = false, linked = true))
        assertEquals(10f to 20f, XyPadMath.applyLinkedField(10f, 20f, Float.NaN, editingX = true, linked = true))
        val x = XyPadMath.constrainDelta(5f, 3f, linked = false, mode = XyPadMath.AxisMode.X_ONLY)
        assertEquals(0f, x.second, 0f)
        val y = XyPadMath.constrainDelta(5f, 3f, linked = false, mode = XyPadMath.AxisMode.Y_ONLY)
        assertEquals(0f, y.first, 0f)
        assertTrue(vm.contains("fun toggleLinkedXY()") && vm.contains("fun onXyPadDrag(dx: Float, dy: Float, strokeId: Int)"))
    }

    // ---- §3 разрешение символа ----

    @Test fun symbolCaptureKeepsSourceResolution() {
        val (w, h) = SymbolResolution.captureDims(1920, 1080, maxMemberSide = 4096, maxTextureSize = 8192)
        assertTrue(maxOf(w, h) >= 3840)
        assertTrue(maxOf(w, h) <= 8192)
        val (dw, dh) = SymbolResolution.captureDims(1920, 1080, draft = true, playFormFactor = 0.5f)
        assertEquals(PlaybackProxy.formDims(1920, 1080, 0.5f), dw to dh)
        assertTrue(SymbolResolution.formMaxBytes(8192, lowRam = true) < SymbolResolution.formMaxBytes(8192, lowRam = false))
    }

    // ---- §6 тяжёлые групповые эффекты на большом экране ----

    @Test fun heavyGroupFxStartsPlayLower() {
        assertEquals(1f, PlaybackProxy.autoStart(1280, 800), 0f)
        assertEquals(0.75f, PlaybackProxy.autoStart(3200, 2136), 0f)
        assertEquals(PlaybackProxy.MIN_SCALE, PlaybackProxy.autoStart(3200, 2136, heavyGroupFx = true), 0f)
        assertTrue(vm.contains("FxBudget.heavyGroupIn(fxOn(), grpIds)"))
    }

    // ---- §7 перо и физика ----

    @Test fun flatPenAngleSkipsLinkedAndWideSplatter() {
        assertTrue(TiltMath.allowsAngle(linked = false, trajectoryRotation = false, scattered = false))
        assertFalse(TiltMath.allowsAngle(linked = true, trajectoryRotation = false, scattered = false))
        assertFalse(TiltMath.allowsAngle(linked = false, trajectoryRotation = true, scattered = false))
        assertFalse(TiltMath.allowsAngle(linked = false, trajectoryRotation = false, scattered = true))
        val brush = src("domain/paint/BrushMath.kt")
        assertTrue(brush.contains("scattered = !BrushExtras.isPlain(ext) && ext.jitterVertical >= 1f"))
    }

    @Test fun physicsLagSaturatesSmoothly() {
        val lim = PhysMath.LAG_MAX
        assertEquals(0.5f, PhysMath.softLag(0.5f), 0f)   // обычные движения не меняются
        var prev = 0f
        for (i in 1..200) {
            val v = PhysMath.softLag(i * 0.1f)
            assertTrue(v >= prev && v <= lim)
            prev = v
        }
        assertEquals(-PhysMath.softLag(3.9f), PhysMath.softLag(-3.9f), 1e-6f)
        assertEquals(0f, PhysMath.softLag(Float.NaN), 0f)
    }

    // ---- §8A вставка элемента ----

    @Test fun elementInsertExtendsDurationAndMarkers() {
        val ins = src("domain/element/ElementInsert.kt")
        assertTrue(ins.contains("val duration = maxOf(dst.meta.durationFrames, src.meta.durationFrames).coerceAtLeast(1)"))
        assertTrue(ins.contains("markers = (dst.markers + f.markers).distinct().sorted()"))
        val fn = body(vm, "fun insertElement(")
        assertTrue(fn.contains("meta = merged.meta"))
        assertTrue(fn.contains("settings = _animation.value.settings.copy(durationFrames = merged.meta.durationFrames)"))
        assertTrue(fn.contains("markers = merged.markers, markerNames = merged.markerNames"))
        assertTrue(Regex("checkpoint\\(").findAll(fn).count() <= 1)
    }

    // ---- §8B сетка символа: все позы + запас контура ----

    @Test fun symbolMeshAlphaUnionsAllPosesWithDilation() {
        val ow = 32; val oh = 32
        val left = SymbolMeshAlpha.Pose(null, 0, 0, floatArrayOf(0.1f, 0.1f, 0.3f, 0.3f))
        val right = SymbolMeshAlpha.Pose(null, 0, 0, floatArrayOf(0.6f, 0.6f, 0.3f, 0.3f))
        val a = assertNotNullArr(SymbolMeshAlpha.embedMany(listOf(left, right), ow, oh))
        fun at(m: ByteArray, x: Int, y: Int) = m[y * ow + x].toInt() and 0xFF
        assertEquals(255, at(a, 6, 6)); assertEquals(255, at(a, 24, 24)); assertEquals(0, at(a, 16, 16))
        val d = assertNotNullArr(SymbolMeshAlpha.embedMany(listOf(left, right), ow, oh, dilatePx = 3))
        val solid = { m: ByteArray -> m.count { it.toInt() != 0 } }
        assertTrue(solid(d) > solid(a))
        val meshAlpha = body(vm, "private fun meshAlpha(")
        assertFalse("позы не фильтруются по crop", meshAlpha.contains("it.first.crop == cropOn"))
        assertTrue(meshAlpha.contains("dilatePx = dilatePx"))
        assertTrue(vm.substringAfter("private fun meshApplies(").substringBefore("\n\n").contains("if (isSymbolInstance(id)) true else"))
    }

    private fun assertNotNullArr(b: ByteArray?): ByteArray { assertNotNull(b); return b!! }

    // ---- §8C дублирование: скининг считается деформером, диалог - AdaptiveDialog ----

    @Test fun duplicateDialogCountsSkinAndIsAdaptive() {
        assertTrue(body(vm, "fun duplicateLayerInfo(").contains("id in skinLayers"))
        val dlg = src("ui/timeline/TimingDialogs.kt")
        val start = dlg.indexOf("fun DuplicateAnimationDialog(")
        assertTrue(start >= 0)
        val d = dlg.substring(start, minOf(dlg.length, start + 5000))
        assertTrue(d.contains("com.vibetoon.ui.shell.AdaptiveDialog("))
        assertTrue(d.contains("vm.setPendingDuplicateOptions(") && d.contains("vm.answerDuplicate(null)"))
    }

    // ---- §8D калька при скрабе ----

    @Test fun onionGhostNeverDuplicatesOwner() {
        assertTrue(OnionPlayback.duplicatesOwner("a.png", "a.png", "b.png"))
        assertTrue(OnionPlayback.duplicatesOwner("b.png", "a.png", "b.png"))
        assertFalse(OnionPlayback.duplicatesOwner("c.png", "a.png", "b.png"))
        assertFalse(OnionPlayback.duplicatesOwner("", "", null))
        val al = body(vm, "private fun onionGhostAliases()")
        assertTrue(al.contains("OnionPlayback.duplicatesOwner(g.file, cellShown[m.id], activeFile, *stackFiles)"))
        val end = body(vm, "private fun endScrubPreview()")
        assertFalse("без сброса ghostShown - без мигания", end.contains("ghostShown.remove(id)"))
        assertTrue(end.contains("onionUpgradeIds = half"))
    }

    // ---- §8E память GPU ----

    @Test fun gpuTextureMemoryReport() {
        val mib = 1024L * 1024L
        val s = TextureMemoryReport.Snapshot(usedBytes = 300 * mib, budgetBytes = 600 * mib, ceilingBytes = 900 * mib, maxTextureSize = 8192)
        val t = TextureMemoryReport.format(s)
        assertTrue(t, t.startsWith("300 / 600 МБ (50%"))
        assertTrue(t, t.contains("потолок 900 МБ") && t.contains("макс. 8192 px"))
        assertTrue(src("ui/shell/SettingsDialog.kt").contains("GpuTextureMemoryRow(vm)"))
        assertTrue(src("render/VtGLSurfaceView.kt").contains("pollTextureEvents(forceMemSync = more || RenderMetrics.enabled)"))
    }

    @Test fun versionIs0840() {
        val gradle = File("build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 120"))
        assertTrue(gradle.contains("versionName = \"0.8.40\""))
    }
}
