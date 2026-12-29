package com.vibetoon

import com.vibetoon.domain.project.SafeFiles
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CancellationException

class AtomicFileReplacementTest {
    private fun inDirectory(body: (File) -> Unit) {
        val dir = Files.createTempDirectory("vt-atomic-replace").toFile()
        try { body(dir) } finally { dir.deleteRecursively() }
    }

    private fun expectIOException(body: () -> Unit): IOException {
        try { body() } catch (failure: IOException) { return failure }
        throw AssertionError("Expected IOException")
    }

    @Test fun byteWritesRepeatedlyReplaceTheWholeTargetAndRemoveTemp() = inDirectory { dir ->
        val target = File(dir, "project.json")
        val tmp = File(dir, "project.json.tmp")
        val versions = listOf(byteArrayOf(0, 1, -1, 127), ByteArray(131073) { (it % 251).toByte() }, byteArrayOf(7))
        for (bytes in versions) {
            SafeFiles.writeAtomically(target, tmp, bytes)
            assertArrayEquals(bytes, target.readBytes())
            assertFalse(tmp.exists())
        }
        assertEquals(listOf("project.json"), dir.list()!!.toList())
    }

    @Test fun streamingWritesRepeatedlyReplaceUtf8IncludingSupplementaryCharacters() = inDirectory { dir ->
        val target = File(dir, "project.json")
        val tmp = File(dir, "project.json.tmp")
        val versions = listOf("Первый проект 🎨", "漢字 и 日本語 ".repeat(12000), "новый")
        for (text in versions) {
            SafeFiles.writeAtomicallyStreaming(target, tmp) { it.write(text) }
            assertEquals(text, target.readText(Charsets.UTF_8))
            assertArrayEquals(text.toByteArray(Charsets.UTF_8), target.readBytes())
            assertFalse(tmp.exists())
        }
    }

    @Test fun writerFailureKeepsOriginalBytesAndRemovesPartialTemp() = inDirectory { dir ->
        val target = File(dir, "project.json")
        val tmp = File(dir, "project.json.tmp")
        val old = "original complete project".toByteArray(Charsets.UTF_8)
        target.writeBytes(old)
        val failure = IOException("simulated write failure")
        val actual = expectIOException {
            SafeFiles.writeAtomicallyStreaming(target, tmp) { writer ->
                writer.write("partial".repeat(20000))
                writer.flush()
                throw failure
            }
        }
        assertSame(failure, actual)
        assertArrayEquals(old, target.readBytes())
        assertFalse(tmp.exists())
    }

    @Test fun writerCancellationKeepsOriginalAndPropagatesTheSameCancellation() = inDirectory { dir ->
        val target = File(dir, "project.json").apply { writeText("original") }
        val tmp = File(dir, "project.json.tmp")
        val cancellation = CancellationException("cancel save")
        try {
            SafeFiles.writeAtomicallyStreaming(target, tmp) { writer ->
                writer.write("unpublished".repeat(20000))
                writer.flush()
                throw cancellation
            }
            fail("Cancellation must propagate")
        } catch (actual: CancellationException) {
            assertSame(cancellation, actual)
        }
        assertEquals("original", target.readText())
        assertFalse(tmp.exists())
    }

    @Test fun writerFailureWithoutAnOriginalDoesNotPublishAPartialTarget() = inDirectory { dir ->
        val target = File(dir, "project.json")
        val tmp = File(dir, "project.json.tmp")
        expectIOException {
            SafeFiles.writeAtomicallyStreaming(target, tmp, sync = false) { writer ->
                writer.write("half a project")
                throw IOException("write interrupted")
            }
        }
        assertFalse(target.exists())
        assertFalse(tmp.exists())
    }

    @Test fun byteWriteCannotReplaceANonemptyDirectoryAndCleansTemp() = inDirectory { dir ->
        val target = File(dir, "project.json").apply { mkdirs() }
        val child = File(target, "keep.txt").apply { writeText("keep") }
        val tmp = File(dir, "project.json.tmp")
        expectIOException { SafeFiles.writeAtomically(target, tmp, "new".toByteArray()) }
        assertTrue(target.isDirectory)
        assertEquals("keep", child.readText())
        assertEquals(listOf("keep.txt"), target.list()!!.toList())
        assertFalse(tmp.exists())
    }

    @Test fun streamingWriteCannotReplaceANonemptyDirectoryAndCleansTemp() = inDirectory { dir ->
        val target = File(dir, "project.json").apply { mkdirs() }
        val child = File(target, "keep.txt").apply { writeText("keep") }
        val tmp = File(dir, "project.json.tmp")
        expectIOException {
            SafeFiles.writeAtomicallyStreaming(target, tmp) { it.write("new project") }
        }
        assertTrue(target.isDirectory)
        assertEquals("keep", child.readText())
        assertEquals(listOf("keep.txt"), target.list()!!.toList())
        assertFalse(tmp.exists())
    }

    @Test fun directReplacementPublishesNewAndExistingTargetsAndConsumesTemp() = inDirectory { dir ->
        val target = File(dir, "project.json")
        val tmp = File(dir, "project.json.tmp")
        for (text in listOf("first complete version", "second", "")) {
            tmp.writeText(text)
            SafeFiles.replaceAtomically(tmp, target)
            assertEquals(text, target.readText())
            assertFalse(tmp.exists())
        }
    }

    @Test fun directReplacementWithMissingTempPreservesExistingTarget() = inDirectory { dir ->
        val target = File(dir, "project.json").apply { writeText("original") }
        val tmp = File(dir, "missing.tmp")
        expectIOException { SafeFiles.replaceAtomically(tmp, target) }
        assertEquals("original", target.readText())
        assertFalse(tmp.exists())
    }

    @Test fun directReplacementFailurePreservesTempAndNonemptyTargetDirectory() = inDirectory { dir ->
        val target = File(dir, "project.json").apply { mkdirs() }
        val child = File(target, "keep.txt").apply { writeText("keep") }
        val tmp = File(dir, "project.json.tmp").apply { writeText("unpublished complete version") }
        expectIOException { SafeFiles.replaceAtomically(tmp, target) }
        assertTrue(target.isDirectory)
        assertEquals("keep", child.readText())
        assertEquals("unpublished complete version", tmp.readText())
    }
}
