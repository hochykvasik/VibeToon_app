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
}
