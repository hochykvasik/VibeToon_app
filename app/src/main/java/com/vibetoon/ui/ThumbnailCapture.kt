package com.vibetoon.ui

import android.graphics.Bitmap
import android.util.Log
import com.vibetoon.domain.element.ElementPreview
import com.vibetoon.domain.export.ExportPixels
import com.vibetoon.domain.project.SafeFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File

/** Миниатюра строится по размеру холста. Поворот экрана и раскладка панелей на неё не влияют. */
object ThumbnailCapture {
    private const val TIMEOUT_MS = 1500L

    suspend fun capture(
        canvasW: Int, canvasH: Int, out: File,
        render: suspend (width: Int, height: Int) -> Pair<ByteArray, Int>?
    ): Boolean {
        if (canvasW <= 0 || canvasH <= 0) return false
        val (w, h) = ElementPreview.size(canvasW, canvasH)
        try {
            // Если поверхность пересоздаётся или не хватает текстур, оставляем прошлую миниатюру.
            val (rgba, missing) = withTimeoutOrNull(TIMEOUT_MS) { render(w, h) } ?: return false
            if (missing != 0 || rgba.size != w * h * 4) return false
            return withContext(Dispatchers.IO) {
                val pixels = ExportPixels.argbFromGl(rgba, w, h)
                val thumb = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
                val png = ByteArrayOutputStream()
                try {
                    if (!thumb.compress(Bitmap.CompressFormat.PNG, 100, png)) return@withContext false
                } finally {
                    thumb.recycle()
                }
                SafeFiles.writeAtomically(out, File(out.parentFile, out.name + ".tmp"), png.toByteArray(), sync = false)
                true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("VT/Project", "Thumbnail unavailable", e)
            return false
        }
    }
}
