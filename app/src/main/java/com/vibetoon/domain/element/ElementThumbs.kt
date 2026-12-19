package com.vibetoon.domain.element

/**
 * 0.8.33: миниатюры элементов во вкладке «Элементы» библиотеки ассетов (в редакторе): превью элемента (thumbnail.png /
 * preview.png пакета) уменьшается при декоде до размера карточки и кэшируется по ключу «id + время файла» - при прокрутке
 * списка файл заново не читается и память не выделяется. Заглушка - только если файла превью действительно нет и
 * дорисовать его не удалось.
 */
object ElementThumbs {
    /** Сторона карточки, px (до неё уменьшается превью). */
    const val TARGET_PX = 160
    /** Сколько миниатюр держать в кэше. */
    const val CACHE = 64

    /** inSampleSize для декода картинки [w]x[h] под сторону [target]: степень двойки, длинная сторона не меньше target. */
    fun sampleFor(w: Int, h: Int, target: Int = TARGET_PX): Int {
        var s = 1
        val side = maxOf(w, h)
        if (side <= 0 || target <= 0) return 1
        while (side / (s * 2) >= target) s *= 2
        return s
    }

    /** Ключ кэша: элемент и время файла превью (дорисованное превью - новый ключ). */
    fun key(id: String, stamp: Long): String = "$id:$stamp"

    enum class Show { IMAGE, LOADING, PLACEHOLDER }

    /** Что показать в карточке: картинку, «загрузка» (файл есть, декод идёт) или заглушку (файла нет). */
    fun show(hasBitmap: Boolean, fileExists: Boolean, generating: Boolean): Show = when {
        hasBitmap -> Show.IMAGE
        fileExists || generating -> Show.LOADING
        else -> Show.PLACEHOLDER
    }
}
