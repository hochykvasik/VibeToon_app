package com.vibetoon

import com.vibetoon.domain.anim.LiquifyHistory
import com.vibetoon.domain.export.ExportPixels
import com.vibetoon.domain.raster.IRect
import org.junit.Assert.*
import org.junit.Test

class LiquifyPixelRoundTripTest {
    @Test fun textureCapturePreservesEveryValidPremultipliedChannel() {
        val width = 256
        val height = 256
        val pixels = ByteArray(width * height * 4)
        for (alpha in 0..255) for (channel in 0..255) {
            val offset = (alpha * width + channel) * 4
            pixels[offset] = minOf(channel, alpha).toByte()
            pixels[offset + 1] = minOf(255 - channel, alpha).toByte()
            pixels[offset + 2] = (alpha / 2).toByte()
            pixels[offset + 3] = alpha.toByte()
        }
        val captured = ExportPixels.argbFromRgbaForBitmap(pixels, 0, width * height)
        val restored = LiquifyHistory.premulRgba(captured, width, IRect(0, 0, width, height))
        assertArrayEquals(pixels, restored)
    }

    @Test fun captureUsesOnlyTheRequestedPixels() {
        val bytes = byteArrayOf(99, 98, 19, 75, 94, 131.toByte(), 97, 96)
        val argb = ExportPixels.argbFromRgbaForBitmap(bytes, 2, 1)
        assertEquals(1, argb.size)
        assertArrayEquals(bytes.copyOfRange(2, 6), LiquifyHistory.premulRgba(argb, 1, IRect(0, 0, 1, 1)))
        assertEquals(0, ExportPixels.argbFromRgbaForBitmap(bytes, bytes.size, 0).size)
    }

    @Test fun captureRejectsInvalidRangesBeforeAllocation() {
        for ((offset, count) in listOf(-1 to 1, 0 to -1, 1 to 1, Int.MAX_VALUE to Int.MAX_VALUE)) {
            try {
                ExportPixels.argbFromRgbaForBitmap(ByteArray(4), offset, count)
                fail("Accepted invalid range $offset, $count")
            } catch (_: IllegalArgumentException) {
                // The renderer cannot supply a partial pixel range.
            }
        }
    }

    @Test fun legacyExportConversionKeepsItsExistingRounding() {
        val pixels = byteArrayOf(19, 75, 94, 131.toByte())
        val legacy = ExportPixels.argbFromRgba(pixels, 0, 1)
        val bitmap = ExportPixels.argbFromRgbaForBitmap(pixels, 0, 1)
        assertEquals(36, legacy[0] ushr 16 and 255)
        assertEquals(37, bitmap[0] ushr 16 and 255)
        assertEquals(19, LiquifyHistory.mul(bitmap[0] ushr 16 and 255, 131))
        assertEquals(18, LiquifyHistory.mul(legacy[0] ushr 16 and 255, 131))
    }
}
