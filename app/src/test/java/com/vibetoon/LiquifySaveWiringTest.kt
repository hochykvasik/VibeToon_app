package com.vibetoon

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class LiquifySaveWiringTest {
    private val vm by lazy {
        listOf(File("src/main/java/com/vibetoon/ui/MainViewModel.kt"),
            File("app/src/main/java/com/vibetoon/ui/MainViewModel.kt"))
            .first { it.exists() }.readText().replace("\r\n", "\n")
    }

    private fun body(start: String): String {
        val index = vm.indexOf(start)
        assertTrue("Missing method $start", index >= 0)
        val tail = vm.substring(index)
        val end = tail.indexOf("\n    }\n")
        assertTrue("Missing method end $start", end >= 0)
        return tail.substring(0, end)
    }

    private fun before(source: String, first: String, second: String) {
        val a = source.indexOf(first)
        val b = source.indexOf(second)
        assertTrue("Expected $first before $second", a >= 0 && b >= 0 && a < b)
    }

    @Test fun fallbackCapturesAnOwnedSnapshotBeforeClearingDirtyAndSchedulesNormalSaving() {
        val save = body("private fun liqSave(")
        assertTrue(save.contains("LiquifySaveQueue.Target(pid, liqLayer, file.absolutePath)"))
        before(save, "liquifySaves.enqueue(", "liqDirty = false")
        assertTrue(save.contains("if (schedule) markDirty()"))
        for (forbidden in listOf("viewModelScope.launch", "withContext(", ".outputStream(", ".compress(", "writeLayerPng("))
            assertFalse(forbidden, save.contains(forbidden))
    }

    @Test fun failedSnapshotCapturePreservesTheWorkingBufferAndPreventsANewStroke() {
        assertTrue(body("private fun liqPrepare(").contains("if (!liqRelease()) return false"))
        assertTrue(body("private fun liquifyDown(").contains("if (liqDirty && !liqSave()) return false"))
        val save = body("private fun liqSave(")
        before(save, "return false", "liqDirty = false")
        assertTrue(save.contains("catch (t: OutOfMemoryError)"))
    }

    @Test fun cpuSnapshotsAreFlushedBeforeGpuPaintAndBeforeProjectMetadata() {
        val flush = body("private suspend fun flushPaintSaves(")
        before(flush, "liqSave(schedule = false)", "flushLiquifySaves(pid)")
        before(flush, "flushLiquifySaves(pid)", "PaintFlush.run(paintDirty")
        before(flush, "flushLiquifySaves(pid)", "val view = RenderHost.view")
        assertTrue(flush.contains("return result.ok && !pending"))
        val save = body("private suspend fun saveNow(")
        assertTrue(save.contains("rasterTransactionGate.run"))
        assertTrue(save.contains("PaintSaveBarrier.save("))
        before(save, "flushPaintSaves()", "projects.save(data)")
    }

    @Test fun retryAndResumeKeepCpuAndGpuSaveWorkReachable() {
        val retry = body("private fun onPaintSaveResult(")
        assertTrue(retry.contains("lastPaintFailureTransient || liqDirty || hasPendingLiquifySaves()"))
        assertTrue(retry.contains("PaintSaveRetry.delayMs(paintSaveFailures)"))
        assertTrue(retry.contains("saveNow()"))
        val resume = body("fun onAppResumed(")
        assertTrue(resume.contains("paintDirty.isNotEmpty() || liqDirty || hasPendingLiquifySaves()"))
        assertTrue(resume.contains("markDirty()"))
        val flush = body("private suspend fun flushPaintSaves(")
        assertTrue(flush.contains("hasPendingLiquifySaves()"))
    }

    @Test fun gpuPersistencePassesPremultipliedBytesDirectlyToThePngWriter() {
        val write = body("private fun writeLayerPng(bytes:")
        assertTrue(write.contains("RasterPngFiles.writeRgba(bytes, 8, w, h, file)"))
        assertFalse(write.contains("ExportPixels.argbFromRgba("))
        val capture = body("private fun liqPrefetch(")
        assertTrue(capture.contains("ExportPixels.argbFromRgbaForBitmap(bytes, 8, w * h)"))
    }

    @Test fun gpuPublicationAcknowledgesOnlySnapshotsCoveredBeforeReadingItsPixels() {
        val write = body("private suspend fun writePaintedLayer(")
        before(write, "val covered = liquifySaves.pending(pid)", "val bytes =")
        assertTrue(write.contains("it.target.layerId == id && it.target.file == file.absolutePath"))
        before(write, "writeLayerPng(bytes, destination)", "covered.forEach { liquifySaves.acknowledge(it) }")
        before(write, "if (error != null)", "covered.forEach { liquifySaves.acknowledge(it) }")
        assertFalse(write.substringAfter("val bytes =").contains("liquifySaves.pending("))
        assertTrue(write.contains("withContext(kotlinx.coroutines.NonCancellable)"))
    }

    @Test fun newRasterVersionsRemapPendingSnapshotsAndTheActiveBufferAfterPublication() {
        val remap = body("private fun remapLiquifyFile(")
        assertTrue(remap.contains("liquifySaves.remap(pid, id, from.absolutePath, to.absolutePath)"))
        assertTrue(remap.contains("liqFile = to"))
        assertTrue(remap.contains("liqKey = liqKey?.copy(file = to.absolutePath)"))
        for (method in listOf("private suspend fun writeLiquifySnapshot(", "private suspend fun writePaintedLayer(")) {
            val write = body(method)
            assertTrue(method, write.contains("RasterVersionPolicy.isVersionPath(original.file)"))
            assertTrue(method, write.contains("val destination = if (newPath != null) projects.fileOf(pid, newPath) else file"))
            before(write, "writeLayerPng(", "remapLiquifyFile(pid, id, file, destination)")
            before(write, "media[index] = media[index].copy(file = newPath)", "remapLiquifyFile(pid, id, file, destination)")
        }
    }

    @Test fun resetAndDiscardClearPendingSnapshotsWithTheOldWorkingBuffer() {
        for (method in listOf("private fun resetEditor(", "fun discardAndClose(")) {
            val reset = body(method)
            assertTrue(method, reset.contains("paintDirty.clear()"))
            assertTrue(method, reset.contains("liquifySaves.clear()"))
            assertTrue(method, reset.contains("liqDropBuffer()"))
        }
        assertTrue(body("fun discardAndClose(").contains("rasterTransactionGate.run"))
    }

    @Test fun glRestoreCanUsePendingPixelsWithoutAcknowledgingADiskWrite() {
        val restore = body("private suspend fun restorePendingLiquifyTextures(")
        assertTrue(restore.contains("liquifySaves.pending(pid)"))
        assertTrue(restore.contains("snapshot.copyPixels()"))
        assertTrue(restore.contains("liquifySaves.latest(snapshot.target)?.revision != snapshot.revision"))
        assertTrue(restore.contains("RenderNative.uploadBitmapIfCurrent("))
        assertFalse(restore.contains("acknowledge("))
        assertFalse(restore.contains("liquifySaves.clear("))
        val schedule = body("private fun scheduleGlRestore(")
        assertTrue(schedule.contains("rasterTransactionGate.run"))
        before(schedule, "restoreMediaTextures(pid)", "restorePsdTextures(pid)")
        before(schedule, "restorePsdTextures(pid)", "restorePendingLiquifyTextures(pid)")
        val psd = body("private suspend fun restorePsdTextures(")
        before(psd, "PsdNative.loadTexture(", "restorePsdEdit(pid, id, edit)")
    }

    @Test fun droppingTheWorkingBufferClearsTheActiveGesture() {
        val drop = body("private fun liqClearWorkingBuffer(")
        assertTrue(drop.contains("liqLast = null"))
        assertTrue(drop.contains("if (grab == LIQ_GRAB) grab = 0"))
        assertTrue(drop.contains("liqDirty = false"))
    }

    @Test fun normalCloseFinishesLiquifyBeforeSavingAndHistoryWaitsForCapture() {
        val close = body("fun closeProject(")
        before(close, "closeLiquifyStroke()", "saveBeforeClose(id)")
        val barrier = body("private suspend fun saveBeforeClose(")
        before(barrier, "pendingHistoryEntries.get()", "saveNow()")
        before(barrier, "saveNow()", "paintDirty.isEmpty()")
        assertTrue(vm.contains("liqLast != null || liqDirty"))
    }

    @Test fun closeAndDiscardSerializeResetWithSavingAndRejectTheOldSession() {
        val save = body("private suspend fun saveNow(")
        assertTrue(save.contains("expectedProject: String? = projectId, expectedToken: Int = openToken"))
        before(save, "if (discardingProject || projectId != expectedProject || openToken != expectedToken)", "PaintSaveBarrier.save(")
        val finish = body("private suspend fun finishClose(")
        assertTrue(finish.contains("rasterTransactionGate.run"))
        before(finish, "resetEditor()", "openToken++")
        before(finish, "openToken++", "done()")
        val close = body("fun closeProject(")
        before(close, "paintRetryJob?.cancel()", "saveBeforeClose(id)")
        val discard = body("fun discardAndClose(")
        before(discard, "discardingProject = true", "viewModelScope.launch")
        assertTrue(body("private fun resetEditor(").contains("discardingProject = false"))
        val result = body("private fun onPaintSaveResult(")
        before(result, "paintRetryJob?.cancel(); paintRetryJob = null", "paintSaveFailures = 0")
    }

    @Test fun preparingLiquifyUsesPendingPixelsBeforeTheOldFileAndHistoryDropsTheOldBuffer() {
        val prepare = body("private fun liqPrepare(")
        before(prepare, "liquifySaves.latest(", "importer.decodeImage(tg.file)")
        assertTrue(prepare.contains("pending != null && !liquifyTextureNewer(pending)"))
        assertTrue(prepare.contains("px = pending.copyPixels()"))
        val afterHistory = body("private fun liqAfterHistory(")
        assertTrue(afterHistory.contains("liqDropBuffer()"))
        assertFalse(afterHistory.contains("liqSave("))
        val flush = body("private suspend fun flushLiquifySaves(")
        assertTrue(flush.contains("!liquifyTextureNewer(it)"))
        assertTrue(flush.contains("write = ::writeLiquifySnapshot"))
    }
}
