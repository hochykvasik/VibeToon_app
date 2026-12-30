package com.vibetoon.domain.raster

/** РџРѕРґРіРѕС‚РѕРІРєР° СЂР°СЃС€РёСЂРµРЅРЅРѕРіРѕ Р±СѓС„РµСЂР° Р±РµР· РёР·РјРµРЅРµРЅРёСЏ СЃР»РѕСЏ РёР»Рё GL. RGBA premultiplied, СЃС‚СЂРѕРєРё СЃРІРµСЂС…Сѓ РІРЅРёР·. */
object ExpandedSelectionMove {
    const val MAX_PIXELS = 4_194_304
    const val EXPANDED_MAX_PIXELS = 16_777_216
    // РћР±С‹С‡РЅР°СЏ Р·Р°РіСЂСѓР·РєР° PNG СѓРјРµРЅСЊС€Р°РµС‚ СЃС‚РѕСЂРѕРЅСѓ Р±РѕР»СЊС€Рµ 2048: РЅРµР»СЊР·СЏ РїРѕРґРіРѕС‚РѕРІРёС‚СЊ СЃРЅРёРјРѕРє,
    // РєРѕС‚РѕСЂС‹Р№ РїРѕС‚РµСЂСЏРµС‚ СЂР°Р·СЂРµС€РµРЅРёРµ РїРѕСЃР»Рµ РїРѕРІС‚РѕСЂРЅРѕРіРѕ РѕС‚РєСЂС‹С‚РёСЏ РїСЂРѕРµРєС‚Р°.
    const val MAX_SIDE = 2048
    const val EXPANDED_MAX_SIDE = 4096

    // Р’РµСЂС…РЅСЏСЏ РіСЂР°РЅРёС†Р° РѕС†РµРЅРєРё СЂР°Р±РѕС‡РёС… РјР°СЃСЃРёРІРѕРІ; СЂРµР°Р»СЊРЅР°СЏ РґРѕСЃС‚СѓРїРЅР°СЏ РїР°РјСЏС‚СЊ РїСЂРѕРІРµСЂСЏРµС‚СЃСЏ РІС‹Р·С‹РІР°СЋС‰РёРј.
    const val DEFAULT_CPU_BUDGET = 128L * 1024 * 1024
    private const val CPU_RESERVE = 8L * 1024 * 1024
    data class Plan(val width: Int, val height: Int, val left: Int, val top: Int, val estimatedCpuBytes: Long)

    /** РќРµ РІС‹РґРµР»СЏРµС‚ РїРёРєСЃРµР»СЊРЅС‹Рµ Р±СѓС„РµСЂС‹. Р‘СЋРґР¶РµС‚ вЂ” РґРѕСЃС‚СѓРїРЅС‹Р№ Р·Р°РїР°СЃ CPU, РЅРµ СЂР°Р·РјРµСЂ РІСЃРµР№ РєСѓС‡Рё. */
    fun plan(width: Int, height: Int, selection: ByteArray, dx: Int, dy: Int, cpuBudgetBytes: Long = DEFAULT_CPU_BUDGET): Plan? =
        planInternal(width, height, selection, dx, dy, cpuBudgetBytes, MAX_SIDE, MAX_PIXELS.toLong())

    /** Expanded path used by the editor when the source texture is allowed to grow to 4096 px / 16 Mp. */
    fun planExpanded(width: Int, height: Int, selection: ByteArray, dx: Int, dy: Int, cpuBudgetBytes: Long = DEFAULT_CPU_BUDGET): Plan? =
        planInternal(width, height, selection, dx, dy, cpuBudgetBytes, EXPANDED_MAX_SIDE, EXPANDED_MAX_PIXELS.toLong())

    private fun planInternal(width: Int, height: Int, selection: ByteArray, dx: Int, dy: Int, cpuBudgetBytes: Long,
                             maxSide: Int, maxPixels: Long): Plan? {
        val pixels = width.toLong() * height.toLong()
        if (width <= 0 || height <= 0 || pixels > maxPixels || pixels > selection.size.toLong() ||
            (dx == 0 && dy == 0) || cpuBudgetBytes < 0) return null
        val b = RasterMath.bounds(selection, width, height) ?: return null
        val left = minOf(0L, b.x.toLong() + dx)
        val top = minOf(0L, b.y.toLong() + dy)
        val right = maxOf(width.toLong(), b.x.toLong() + b.w + dx)
        val bottom = maxOf(height.toLong(), b.y.toLong() + b.h + dy)
        val w = right - left; val h = bottom - top
        if (w <= 0 || h <= 0 || w > maxSide || h > maxSide || w * h > maxPixels) return null
        // Р”Рѕ/РїРѕСЃР»Рµ, РјР°СЃРєРё, РѕР±Р»Р°СЃС‚СЊ РїР°С‚С‡Р°, РІСЂРµРјРµРЅРЅР°СЏ РєРѕРїРёСЏ JNI Рё Р·Р°РїР°СЃ РЅР° РІСЃРїРѕРјРѕРіР°С‚РµР»СЊРЅС‹Рµ РѕР±СЉРµРєС‚С‹.
        val estimated = pixels * 9L + w * h * 22L + CPU_RESERVE
        if (estimated > cpuBudgetBytes) return null
        return Plan(w.toInt(), h.toInt(), left.toInt(), top.toInt(), estimated)
    }

    data class Result(
        val width: Int, val height: Int, val left: Int, val top: Int,
        val before: ByteArray, val after: ByteArray, val mask: ByteArray
    )

    /** null РѕР·РЅР°С‡Р°РµС‚ РЅРµРїРѕРґРґРµСЂР¶РёРІР°РµРјС‹Рµ СЂР°Р·РјРµСЂС‹, РЅРµРІРµСЂРЅС‹Рµ РґР°РЅРЅС‹Рµ, РїСѓСЃС‚РѕРµ РІС‹РґРµР»РµРЅРёРµ РёР»Рё РЅСѓР»РµРІРѕР№ СЃРґРІРёРі. */
    fun prepare(rgba: ByteArray, offset: Int, width: Int, height: Int, selection: ByteArray, dx: Int, dy: Int, cpuBudgetBytes: Long = DEFAULT_CPU_BUDGET): Result? =
        prepareInternal(rgba, offset, width, height, selection, dx, dy, cpuBudgetBytes, expanded = false)

    /** Expanded editor path. The legacy prepare contract intentionally keeps the 2048/4 Mp guard. */
    fun prepareExpanded(rgba: ByteArray, offset: Int, width: Int, height: Int, selection: ByteArray, dx: Int, dy: Int, cpuBudgetBytes: Long = DEFAULT_CPU_BUDGET): Result? =
        prepareInternal(rgba, offset, width, height, selection, dx, dy, cpuBudgetBytes, expanded = true)

    private fun prepareInternal(rgba: ByteArray, offset: Int, width: Int, height: Int, selection: ByteArray, dx: Int, dy: Int,
                                cpuBudgetBytes: Long, expanded: Boolean): Result? {
        val pixels = width.toLong() * height.toLong()
        val maxPixels = if (expanded) EXPANDED_MAX_PIXELS else MAX_PIXELS
        if (width <= 0 || height <= 0 || pixels > maxPixels || offset < 0 ||
            pixels > selection.size.toLong() || offset.toLong() + pixels * 4 > rgba.size.toLong() ||
            (dx == 0 && dy == 0)) return null
        val plan = (if (expanded) planExpanded(width, height, selection, dx, dy, cpuBudgetBytes)
        else plan(width, height, selection, dx, dy, cpuBudgetBytes)) ?: return null
        val nw = plan.width; val nh = plan.height
        val ox = -plan.left; val oy = -plan.top
        val padded = ByteArray(nw * nh * 4)
        val oldMask = ByteArray(nw * nh)
        for (y in 0 until height) {
            System.arraycopy(rgba, offset + y * width * 4, padded, ((y + oy) * nw + ox) * 4, width * 4)
            System.arraycopy(selection, y * width, oldMask, (y + oy) * nw + ox, width)
        }
        val moved = RasterMath.moveResult(padded, 0, nw, nh, oldMask, dx, dy) ?: return null
        val after = padded.copyOf()
        for (y in 0 until moved.rect.h) {
            System.arraycopy(moved.after, y * moved.rect.w * 4, after,
                ((moved.rect.y + y) * nw + moved.rect.x) * 4, moved.rect.w * 4)
        }
        val shifted = ByteArray(nw * nh)
        for (y in 0 until height) for (x in 0 until width) {
            if (selection[y * width + x].toInt() != 0) shifted[(y + oy + dy) * nw + x + ox + dx] = 1
        }
        return Result(nw, nh, plan.left, plan.top, rgba.copyOfRange(offset, offset + pixels.toInt() * 4), after, shifted)
    }
}
