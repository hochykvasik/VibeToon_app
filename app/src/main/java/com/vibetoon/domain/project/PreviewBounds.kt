package com.vibetoon.domain.project

import kotlin.math.abs

/** Some PixelCopy previews include the editor surround. Only trim a complete frame
 * in the renderer's clear colour when the inner rectangle matches the project. */
internal data class PreviewBounds(val x: Int, val y: Int, val width: Int, val height: Int) {
    companion object {
        fun detect(pixels: IntArray, width: Int, height: Int, canvasW: Int, canvasH: Int): PreviewBounds? {
            if (canvasW <= 0 || canvasH <= 0 || width < 4 || height < 4 || pixels.size != width * height) return null
            var left = width
            var top = height
            var right = -1
            var bottom = -1
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val argb = pixels[y * width + x]
                    // Renderer.cpp clears the area around the canvas to (0.2, 0.2, 0.22).
                    if (argb ushr 24 == 255 && (argb ushr 16 and 255) == 51 &&
                        (argb ushr 8 and 255) == 51 && (argb and 255) in 55..57) continue
                    if (x == 0 || y == 0 || x == width - 1 || y == height - 1) return null
                    left = minOf(left, x)
                    right = maxOf(right, x)
                    top = minOf(top, y)
                    bottom = y
                }
            }
            val w = right - left + 1
            val h = bottom - top + 1
            if (w < width / 4 || h < height / 4) return null
            val ratio = canvasW.toDouble() / canvasH
            if (abs(w - h * ratio) > 2 * maxOf(1.0, ratio)) return null
            return PreviewBounds(left, top, w, h)
        }
    }
}
