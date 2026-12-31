package com.vibetoon

import com.vibetoon.domain.perf.LiveCellThumbs
import com.vibetoon.domain.project.CelStack
import com.vibetoon.domain.project.FrameCell
import com.vibetoon.domain.project.FrameMath
import com.vibetoon.domain.project.MediaItem
import com.vibetoon.domain.project.MediaKind
import com.vibetoon.domain.project.ProjectData
import com.vibetoon.domain.project.ProjectJson
import com.vibetoon.domain.project.ProjectMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Регрессии единого финального раунда скраббинга, миниатюр по файлу/ревизии, onion и TlIcon. */
class FinalScrubRoundTest {
    private fun file(path: String): File =
        File(path).takeIf { it.exists() } ?: File("../$path").takeIf { it.exists() } ?: File("app/$path")

    private fun text(path: String) = file(path).readText()

    private val vm by lazy { text("src/main/java/com/vibetoon/ui/MainViewModel.kt") }

    private fun body(src: String, start: String, end: String = "\n    }\n"): String {
        val i = src.indexOf(start)
        assertTrue("нет: $start", i >= 0)
        val s = src.substring(i)
        return s.substring(0, s.indexOf(end).let { if (it < 0) s.length else it })
    }

    @Test fun activeFrameMathDoesNotDependOnListOrder() {
        val cells = listOf(
            FrameCell(9, "c"),
            FrameCell(0, "a"),
            FrameCell(4, "b"),
        )
        assertEquals("a", FrameMath.active(cells, 3)!!.file)
        assertEquals("b", FrameMath.active(cells, 5)!!.file)
        assertEquals("c", FrameMath.active(cells, 100)!!.file)
        val duplicates = listOf(FrameCell(4, "b1"), FrameCell(0, "a"), FrameCell(4, "b2"))
        assertEquals("b2", FrameMath.active(duplicates, 4)!!.file)
        assertEquals(listOf(0, 4, 9), FrameMath.sorted(cells).map { it.start })
    }

    @Test fun liveThumbRevisionGateRejectsOtherRevision() {
        val thumbs = LiveCellThumbs<String>()
        thumbs.put("assets/a.png", "rev1", revision = 1)
        assertEquals("rev1", thumbs.get("assets/a.png", revision = 1))
        assertNull(thumbs.get("assets/a.png", revision = 2))
        thumbs.put("assets/a.png", "rev2", revision = 2)
        assertEquals("rev2", thumbs.get("assets/a.png", revision = 2))
        thumbs.diskChanged("assets/a.png", shownNow = false)
        assertNull(thumbs.get("assets/a.png", revision = 2))
    }

    @Test fun legacyFrameAnimationProjectKeepsOldFormatWithoutCelLayers() {
        val cells = listOf(FrameCell(0, "assets/a.png"), FrameCell(4, "assets/b.png"))
        val media = MediaItem(100001, MediaKind.IMAGE, "Кадры", "assets/m1.png", cells = cells)
        val json = ProjectJson.encode(ProjectData(ProjectMeta("p", "n", 100, 100), media = listOf(media)))
        // Старые покадровые проекты не получают служебных ключей слоёв при сохранении без правок стека.
        assertFalse(json.contains("\"ls\""))
        assertFalse(json.contains("\"cls\""))
        val back = ProjectJson.decode(json).getOrThrow().media.single()
        assertEquals(cells, back.cells)
        assertTrue(back.celLayers.isEmpty())
        assertTrue(back.cells.all { CelStack.isLegacy(it) })
        assertEquals(listOf("assets/b.png"), CelStack.effective(back.cells[1]).map { it.file })
    }

    @Test fun scrubFastPathAndGenerationDecodeAreWired() {
        val push = body(vm, "    private fun pushScene() {", "\n    private fun refreshPanelsAfterPlay()")
        assertTrue(push.contains("val scrubFast = _scrubbing.value && !_playing.value"))
        assertTrue(push.contains("if (!_playing.value && !scrubFast)"))
        assertTrue(push.contains("refreshCameraOverlay()"))
        val setFrame = body(vm, "    fun setFrame(frame: Int) {")
        assertTrue(setFrame.contains("cellCache.bumpLoadGeneration()"))
        assertTrue(setFrame.contains("if (!(_scrubbing.value && !_playing.value)) updateTextFx(f)"))
        assertTrue(setFrame.contains("recordFrameMetrics"))
        val apply = body(vm, "    private fun applyScrubFrame(frame: Int) {")
        assertTrue(apply.contains("scrubVisual.markApplied(_frame.value, SystemClock.uptimeMillis(), costMs)"))
        val cache = text("src/main/java/com/vibetoon/data/CellFrameCache.kt")
        val loadCurrent = body(cache, "    fun loadCurrent(file: File, generation: Long): Frame? {")
        assertTrue(loadCurrent.indexOf("generation != loadGeneration.get()") < loadCurrent.indexOf("importer.decodeImage"))
        assertTrue(loadCurrent.contains("bmp.recycle()"))
    }

    @Test fun rightStripUsesExactFileRevisionThumbs() {
        val tab = text("src/main/java/com/vibetoon/ui/shell/CelLayersTab.kt")
        assertTrue(tab.contains("vm.celFileRevision(row.file)"))
        assertTrue(tab.contains("vm.celFileThumbExact(row.file)"))
        assertFalse(tab.contains("vm.thumbs["))
        assertFalse(tab.contains("vm.celThumbId"))
        assertFalse(tab.contains("vm.requestThumb"))
        val exact = body(vm, "    fun celFileThumbExact(file: String): androidx.compose.ui.graphics.ImageBitmap? {")
        assertTrue(exact.contains("liveCellThumbs.get(path.absolutePath, revision)"))
        assertTrue(exact.contains("frameThumbs.getExact(path, true)"))
        val disk = text("src/main/java/com/vibetoon/data/FrameThumbs.kt")
        val getExact = body(disk, "    fun getExact(file: File, decode: Boolean): ImageBitmap? {")
        assertFalse(getExact.contains("latestKey"))
        assertFalse(getExact.contains("store.show"))
        val thumbId = body(vm, "    fun celThumbId(owner: Int, layer: CelLayer): Int =", "\n\n    private val celRenderFiles")
        assertTrue(thumbId.contains("CelRender.id(owner, layer.id)"))
        assertFalse(thumbId.contains("celTexture"))
        val request = body(vm, "    fun requestThumb(id: Int) {")
        assertTrue(request.indexOf("scheduleScrubSettle()") in 0 until request.indexOf("view.layerThumb"))
    }

    @Test fun uiNoLongerPollsThumbsInBackgroundLoops() {
        for (path in listOf(
            "src/main/java/com/vibetoon/ui/shell/EditorShell.kt",
            "src/main/java/com/vibetoon/ui/shell/CleanLayersPanel.kt",
            "src/main/java/com/vibetoon/ui/timeline/TimelinePanel.kt",
            "src/main/java/com/vibetoon/ui/shell/CelLayersTab.kt",
        )) {
            assertFalse(path, text(path).contains("while (vm.thumbs"))
        }
    }

    @Test fun onionPlaceholderTweenDeferAndRelevantLoadsAreWired() {
        val refresh = body(vm, "    private fun refreshOnion() {")
        assertTrue(refresh.contains("val scrubActive"))
        assertTrue(refresh.contains("scrubActive || tweenStampNow()"))
        assertTrue(refresh.contains("fun relevantNow(g: Ghost)"))
        assertTrue(refresh.contains("ghostPlaceholders[g.id] = g.file"))
        assertTrue(refresh.contains("cellCache.loadCurrent(file, loadGen)"))
        assertFalse(refresh.contains("onionJob?.cancel()"))
        val aliases = body(vm, "    private fun onionGhostAliases(): List<IntArray> {")
        assertTrue(aliases.contains("ghostPlaceholders[g.id] == g.file"))
        val build = body(vm, "    private fun buildEditorSceneRaw(")
        assertTrue(build.contains("if (!(_scrubbing.value && !_playing.value)) updateTweenGhosts()"))
    }

    @Test fun tlIconActiveStateUsesFilledContainer() {
        val tl = text("src/main/java/com/vibetoon/ui/timeline/TimelinePanel.kt")
        val icon = body(tl, "private fun TlIcon(", "\n/** 0.8.4: тонкий разделитель")
        assertTrue(icon.contains("MaterialTheme.colorScheme.primaryContainer"))
        assertTrue(icon.contains("MaterialTheme.colorScheme.onPrimaryContainer"))
        assertFalse(icon.contains("if (active) MaterialTheme.colorScheme.primary"))
    }

    @Test fun appIdentityAndVersionStayUnchanged() {
        val gradle = file("app/build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 121"))
        assertTrue(gradle.contains("versionName = \"0.9.0\""))
        assertTrue(gradle.contains("applicationId = \"com.vibetoon\""))
    }
}
