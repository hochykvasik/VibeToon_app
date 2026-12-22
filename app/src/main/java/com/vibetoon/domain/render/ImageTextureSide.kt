package com.vibetoon.domain.render

/**
 * 0.8.38: предел длинной стороны текстуры картинки-слоя.
 *
 * Было: любая картинка декодировалась не больше 2048 px (гарантированный минимум GL_MAX_TEXTURE_SIZE в ES 3.0), а затем
 * растягивалась на холст (`ProjectMath.fitInside`). На холсте больше 2048 (2560×1600, 2560×1440, 4K) картинка 2K
 * сначала уменьшалась, а потом увеличивалась обратно - мыло и «лесенка».
 *
 * Стало: если GPU держит текстуры от 4096 и устройство не «малой памяти», предел - длинная сторона холста в пределах
 * [BASE]..[HIGH]: картинка до размера холста не уменьшается, больше холста - уменьшается только до размера холста
 * (больше пикселей на экране всё равно не попадёт). Слабые устройства и неизвестный предел GPU - как раньше, [BASE].
 * Покадровые рисунки, Liquify, PSD - без изменений (у них свои размеры).
 */
object ImageTextureSide {
    const val BASE = 2048
    const val HIGH = 4096

    /** [maxTex] - GL_MAX_TEXTURE_SIZE (0 - ещё не известен), [lowRam] - ActivityManager.isLowRamDevice. */
    fun forImage(maxTex: Int, lowRam: Boolean, canvasW: Int, canvasH: Int): Int {
        if (lowRam || maxTex < HIGH) return BASE
        return maxOf(canvasW, canvasH).coerceIn(BASE, HIGH)
    }

    /**
     * 0.8.39: предел текстуры картинки при экспорте в [exportW]×[exportH] — не меньше размера кадра экспорта (до [HIGH]),
     * чтобы экспорт 1440p/4K с холста 1080p не растягивал картинку 2K/4K, декодированную под 2048 px редактора.
     */
    fun forExport(maxTex: Int, lowRam: Boolean, canvasW: Int, canvasH: Int, exportW: Int, exportH: Int): Int =
        forImage(maxTex, lowRam, maxOf(canvasW, exportW), maxOf(canvasH, exportH))

    /** 0.8.39: размер буфера формы символа с учётом кадра экспорта (2× суперсемплинг до 8192 px). */
    fun symbolExportDims(canvasW: Int, canvasH: Int, exportW: Int = 0, exportH: Int = 0): Pair<Int, Int> {
        val tw = maxOf(1, canvasW, exportW)
        val th = maxOf(1, canvasH, exportH)
        val k = minOf(2f, 8192f / maxOf(tw, th))
        return maxOf(1, (tw * k).toInt()) to maxOf(1, (th * k).toInt())
    }
}
