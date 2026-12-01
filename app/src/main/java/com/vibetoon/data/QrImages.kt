package com.vibetoon.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.vibetoon.domain.qr.QrCode

/**
 * 0.4.0: QR-коды кистей - картинка из матрицы [QrCode] и чтение QR с фото или скриншота (ZXing core, без камеры
 * и разрешений: снимок делает системная камера, файл выбирает пользователь).
 */
object QrImages {
    /** Тихая зона по стандарту - 4 модуля со всех сторон. */
    const val QUIET = 4
    /** Самая длинная сторона картинки при чтении: QR версии 40 (177 модулей) остаётся читаемым, память - умеренная. */
    private const val READ_SIDES = 2400

    /** Картинка QR: белый фон, чёрные модули, целый масштаб (каждый модуль - квадрат [px] x [px]). */
    fun render(q: QrCode, targetPx: Int = 1080): Bitmap {
        val modules = q.size + 2 * QUIET
        val px = (targetPx / modules).coerceAtLeast(2)
        val side = modules * px
        val pixels = IntArray(side * side) { -0x1 }
        for (y in 0 until q.size) for (x in 0 until q.size) {
            if (!q.get(x, y)) continue
            val ox = (x + QUIET) * px; val oy = (y + QUIET) * px
            for (dy in 0 until px) java.util.Arrays.fill(pixels, (oy + dy) * side + ox, (oy + dy) * side + ox + px, -0x1000000)
        }
        return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
    }

    /** Текст QR на картинке или null (кода нет / не читается). Пробует оба бинаризатора и инверсию (светлый QR на тёмном). */
    fun decode(bmp: Bitmap): String? {
        val w = bmp.width; val h = bmp.height
        if (w <= 0 || h <= 0) return null
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        return decodePixels(w, h, px)
    }

    fun decodePixels(w: Int, h: Int, argb: IntArray): String? {
        val src: LuminanceSource = RGBLuminanceSource(w, h, argb)
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.CHARACTER_SET to "UTF-8"
        )
        for (s in listOf(src, src.invert())) {
            for (bin in listOf(HybridBinarizer(s), GlobalHistogramBinarizer(s))) {
                try { return QRCodeReader().decode(BinaryBitmap(bin), hints).text } catch (_: Exception) { }
            }
        }
        return null
    }

    /** QR с картинки по [uri] (фото камеры, скриншот): сначала крупно, затем уменьшенной (мелкий шум мешает меньше). */
    fun decodeUri(ctx: Context, uri: Uri): String? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        if (longest <= 0) return null
        for (limit in listOf(READ_SIDES, READ_SIDES / 2)) {
            var sample = 1
            while (longest / (sample * 2) >= limit) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
            val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: continue
            try { decode(bmp)?.let { return it } } finally { bmp.recycle() }
        }
        return null
    }
}
