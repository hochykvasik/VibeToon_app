package com.vibetoon.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.vibetoon.domain.project.CelLayer
import com.vibetoon.domain.project.CelStack
import java.io.File

object CelBitmap {
    // At most two full bitmaps plus three scanlines. The original files stay available to Undo.
    fun merge(layers: List<CelLayer>, dest: File, file: (String) -> File) {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file(layers.first().file).path, options)
        val w = options.outWidth
        val h = options.outHeight
        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val src = IntArray(w)
            val dst = IntArray(w)
            for (layer in layers) {
                val bitmap = requireNotNull(BitmapFactory.decodeFile(file(layer.file).path))
                try {
                    require(bitmap.width == w && bitmap.height == h)
                    for (y in 0 until h) {
                        bitmap.getPixels(src, 0, w, 0, y, w, 1)
                        result.getPixels(dst, 0, w, 0, y, w, 1)
                        for (x in dst.indices) {
                            val alpha = if (layer.clip) (dst[x] ushr 24) / 255f else 1f
                            dst[x] = CelStack.blendPixel(dst[x], src[x], layer.blend, layer.opacity * alpha)
                        }
                        result.setPixels(dst, 0, w, 0, y, w, 1)
                    }
                } finally { bitmap.recycle() }
            }
            dest.outputStream().use { check(result.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { result.recycle() }
    }
}
