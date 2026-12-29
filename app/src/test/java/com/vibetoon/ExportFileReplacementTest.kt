package com.vibetoon

import com.vibetoon.domain.export.ExportFiles
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class ExportFileReplacementTest {
    @Test fun missingTemporaryExportCannotDeleteTheOriginalTarget() {
        val dir = Files.createTempDirectory("vt-export-missing").toFile()
        try {
            val target = File(dir, "video.mp4").apply { writeText("original complete video") }
            val tmp = File(dir, "video.mp4.audio.tmp")
            try {
                ExportFiles.replace(tmp, target)
                fail("Missing temporary export must fail")
            } catch (_: IOException) { }
            assertTrue(target.isFile)
            assertEquals("original complete video", target.readText())
            assertFalse(tmp.exists())
        } finally { dir.deleteRecursively() }
    }

    @Test fun nonemptyTargetDirectoryAndTemporaryExportSurviveAReplacementFailure() {
        val dir = Files.createTempDirectory("vt-export-directory").toFile()
        try {
            val target = File(dir, "video.mp4").apply { mkdirs() }
            val child = File(target, "keep.txt").apply { writeText("original child") }
            val tmp = File(dir, "video.mp4.audio.tmp").apply { writeText("new complete video") }
            try {
                ExportFiles.replace(tmp, target)
                fail("A nonempty directory cannot be replaced by an export file")
            } catch (_: IOException) { }
            assertTrue(target.isDirectory)
            assertEquals("original child", child.readText())
            assertEquals(listOf("keep.txt"), target.list()!!.toList())
            assertTrue(tmp.isFile)
            assertEquals("new complete video", tmp.readText())
        } finally { dir.deleteRecursively() }
    }
}
