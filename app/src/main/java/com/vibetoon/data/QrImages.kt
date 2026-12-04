package com.vibetoon.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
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

    /** Текст QR на картинке или null (кода нет / не читается). */
    fun decode(bmp: Bitmap): String? {
        val w = bmp.width; val h = bmp.height
        if (w <= 0 || h <= 0) return null
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        return decodePixels(w, h, px)
    }

    /** 0.5.7: QR по ARGB-пикселям - [QrDecoder] (чистый JVM, проверяется тестами вместе с ZXing). */
    fun decodePixels(w: Int, h: Int, argb: IntArray): String? = QrDecoder.decodePixels(w, h, argb)

    /** Итог чтения картинки: [text] - строка QR (null - кода нет); [opened] = false - файл не открылся как картинка. */
    class UriRead(val text: String?, val opened: Boolean)

    /** QR с картинки по [uri] (фото камеры, скриншот, PNG из чата): сначала крупно, затем уменьшенной. */
    fun decodeUri(ctx: Context, uri: Uri): String? = readUri(ctx, uri).text

    fun readUri(ctx: Context, uri: Uri): UriRead {
        // 0.5.7: размеры - отдельным проходом. Раньше результат decodeStream с inJustDecodeBounds (он ВСЕГДА null:
        // картинка не создаётся, заполняются только размеры) проверялся на null - и чтение заканчивалось, не
        // начавшись: «QR-код не найден» на любой картинке и любом снимке
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } }
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        var opened = false
        if (longest > 0) {
            // уменьшенные копии строит QrPrep.candidates - здесь одно чтение не крупнее READ_SIDES
            var sample = 1
            while (longest / (sample * 2) >= READ_SIDES) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
            val bmp = runCatching { ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } }.getOrNull()
            if (bmp != null) {
                opened = true
                try { decode(bmp)?.let { return UriRead(it, true) } } finally { bmp.recycle() }
            }
        }
        // форматы, которые BitmapFactory не открыл (HEIF/AVIF и др.), - через ImageDecoder в программную память
        if (!opened && android.os.Build.VERSION.SDK_INT >= 28) {
            val bmp = runCatching {
                android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
                    d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                    val l = maxOf(info.size.width, info.size.height)
                    if (l > READ_SIDES) d.setTargetSampleSize((l + READ_SIDES - 1) / READ_SIDES)
                }
            }.getOrNull()
            if (bmp != null) {
                opened = true
                try { decode(bmp)?.let { return UriRead(it, true) } } finally { bmp.recycle() }
            }
        }
        return UriRead(null, opened)
    }
}
