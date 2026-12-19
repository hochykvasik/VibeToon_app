package com.vibetoon.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.util.Log
import com.vibetoon.domain.element.ElementPreview
import com.vibetoon.domain.model.Affine2D
import com.vibetoon.domain.project.MediaKind
import com.vibetoon.domain.project.ProjectData
import com.vibetoon.domain.project.ProjectMath
import com.vibetoon.domain.render.SceneBuilder
import com.vibetoon.nativebridge.PsdNative
import java.io.File

/**
 * 0.8.32: превью элемента без редактора - пиксели слоёв по плану [ElementPreview.plan] (группы, порядок, видимость,
 * прозрачность, режимы наложения, трансформации кадра 0, PSD-источник). Вызывать на IO. Пишет PNG атомарно (через .tmp).
 */
object ElementPreviewRenderer {
    private const val MAX_TEX = 1024

    fun render(dir: File, data: ProjectData, out: File): Boolean {
        var doc = 0L
        var canvasBmp: Bitmap? = null
        try {
            val psdRef = data.psd
            val psdFile = psdRef?.file?.takeIf { it.isNotEmpty() }?.let { File(dir, it) }?.takeIf { it.isFile } ?: File(dir, "assets/source.psd")
            val psdLayers = if (psdRef != null && psdFile.isFile) runCatching { PsdNative.parseLayers(psdFile.absolutePath).toList() }.getOrNull() else null
            val fit = if (psdRef != null) ProjectMath.fit(psdRef.width, psdRef.height, data.meta.width, data.meta.height) else Affine2D.IDENTITY
            val plan = ElementPreview.plan(data, psdLayers, fit)
            val bmp = Bitmap.createBitmap(plan.width, plan.height, Bitmap.Config.ARGB_8888)
            canvasBmp = bmp
            val canvas = Canvas(bmp)
            if (plan.background != 0L) canvas.drawColor(plan.background.toInt())
            val media = data.media.associateBy { it.id }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val matrix = Matrix()
            var drawn = 0
            for (d in plan.draws) {
                val item = media[d.id]
                val src: Bitmap? = if (item != null) {
                    if (item.kind != MediaKind.IMAGE) null
                    else {
                        val rel = item.cells.firstOrNull { it.start <= 0 }?.file ?: item.cells.firstOrNull()?.file ?: item.file
                        decodeFile(File(dir, rel))
                    }
                } else if (psdLayers != null) {
                    if (doc == 0L) doc = runCatching { PsdNative.openDocument(psdFile.absolutePath) }.getOrDefault(0L)
                    if (doc == 0L) null else psdBitmap(doc, d.id)
                } else null
                if (src == null) continue
                try {
                    val m = d.m
                    // единичный квадрат -> превью; текстура w×h -> единичный квадрат
                    matrix.setValues(floatArrayOf(m.a / src.width, m.c / src.height, m.tx, m.b / src.width, m.d / src.height, m.ty, 0f, 0f, 1f))
                    paint.alpha = (d.opacity * 255f + 0.5f).toInt().coerceIn(0, 255)
                    paint.xfermode = mode(d.blend)?.let { PorterDuffXfermode(it) }
                    canvas.drawBitmap(src, matrix, paint)
                    drawn++
                } finally { src.recycle() }
            }
            val tmp = File(out.parentFile, out.name + ".tmp")
            out.parentFile?.mkdirs()
            tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
            if (!tmp.renameTo(out)) { out.delete(); if (!tmp.renameTo(out)) { tmp.delete(); return false } }
            Log.i("VT/Element", "preview ${plan.width}x${plan.height}, layers $drawn -> ${out.name}")
            return true
        } catch (t: Throwable) {
            Log.w("VT/Element", "preview failed: ${t.message}")
            return false
        } finally {
            if (doc != 0L) runCatching { PsdNative.closeDocument(doc) }
            canvasBmp?.recycle()
        }
    }

    /** Режим наложения сцены -> PorterDuff (null - обычное наложение). */
    private fun mode(blend: Int): PorterDuff.Mode? = when (blend) {
        SceneBuilder.BLEND_MULTIPLY -> PorterDuff.Mode.MULTIPLY
        SceneBuilder.BLEND_SCREEN -> PorterDuff.Mode.SCREEN
        SceneBuilder.BLEND_OVERLAY -> PorterDuff.Mode.OVERLAY
        SceneBuilder.BLEND_DARKEN -> PorterDuff.Mode.DARKEN
        SceneBuilder.BLEND_LIGHTEN -> PorterDuff.Mode.LIGHTEN
        SceneBuilder.BLEND_ADD -> PorterDuff.Mode.ADD
        else -> null
    }

    private fun decodeFile(f: File): Bitmap? {
        if (!f.isFile) return null
        return runCatching {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.absolutePath, o)
            var s = 1
            while (o.outWidth / (s * 2) >= MAX_TEX || o.outHeight / (s * 2) >= MAX_TEX) s *= 2
            BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = s })
        }.getOrNull()
    }

    private fun psdBitmap(doc: Long, id: Int): Bitmap? = runCatching {
        val px = PsdNative.decodePixels(doc, id, 1f, MAX_TEX) ?: return null
        if (px.size < 3 || px[0] <= 0 || px[1] <= 0 || px.size < 2 + px[0] * px[1]) return null
        Bitmap.createBitmap(px, 2, px[0], px[0], px[1], Bitmap.Config.ARGB_8888)
    }.getOrNull()
}
