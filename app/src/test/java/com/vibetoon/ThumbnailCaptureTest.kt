package com.vibetoon

import com.vibetoon.ui.ThumbnailCapture
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ThumbnailCaptureTest {
    @Test fun renderUsesCanvasAspectRegardlessOfDisplay() = runBlocking {
        for ((canvas, expected) in listOf(
            (1920 to 1080) to (480 to 270),
            (1080 to 1920) to (270 to 480),
            (320 to 320) to (320 to 320)
        )) {
            var requested: Pair<Int, Int>? = null
            ThumbnailCapture.capture(canvas.first, canvas.second, File("unused")) { w, h ->
                requested = w to h
                null
            }
            assertEquals(expected, requested)
        }
    }

    @Test fun lostSurfaceMissingLayerOrTruncatedFrameKeepsPreviousPreview() = runBlocking {
        val out = File.createTempFile("vt-thumb-", ".png")
        try {
            out.writeText("old preview")
            for (result in listOf(null, ByteArray(16) to 1, ByteArray(12) to 0)) {
                assertFalse(ThumbnailCapture.capture(2, 2, out) { _, _ -> result })
                assertEquals("old preview", out.readText())
            }
        } finally {
            out.delete()
        }
    }
}
