package com.vibetoon.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.vibetoon.domain.project.SafeFiles
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID

/** Проверяет готовый PNG и публикует его без удаления прежнего рисунка при отказе записи. */
object RasterPngFiles {
    fun write(pixels: IntArray, width: Int, height: Int, target: File) {
        require(width > 0 && height > 0 && pixels.size.toLong() == width.toLong() * height)
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        try {
            publish(bitmap, target)
        } finally {
            bitmap.recycle()
        }
    }

    /** Сохраняет байты текстуры без округления при переводе в прямой цвет и обратно. */
    fun writeRgba(pixels: ByteArray, offset: Int, width: Int, height: Int, target: File) {
        val pixelCount = width.toLong() * height
        require(width > 0 && height > 0 && offset >= 0 && pixelCount <= Int.MAX_VALUE / 4 &&
            offset.toLong() + pixelCount * 4 <= pixels.size)
        val byteCount = (pixelCount * 4).toInt()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            bitmap.isPremultiplied = true
            bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(pixels, offset, byteCount))
            publish(bitmap, target)
        } finally {
            bitmap.recycle()
        }
    }

    private fun publish(bitmap: Bitmap, target: File) {
        val temp = File(target.parentFile, target.name + "." + UUID.randomUUID() + ".tmp")
        try {
            temp.outputStream().use { stream ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "PNG encoding failed" }
                stream.fd.sync()
            }
            val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(temp.absolutePath, info)
            check(info.outWidth == bitmap.width && info.outHeight == bitmap.height && info.outMimeType == "image/png") { "PNG verification failed" }
            SafeFiles.replaceAtomically(temp, target)
        } finally {
            temp.delete()
        }
    }
}
