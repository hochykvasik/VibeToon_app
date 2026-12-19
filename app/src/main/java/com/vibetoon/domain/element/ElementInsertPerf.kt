package com.vibetoon.domain.element

import com.vibetoon.domain.project.MediaItem
import com.vibetoon.domain.project.MediaKind

/**
 * 0.8.33: скорость вставки тяжёлого элемента (60+ слоёв). Сжатие PNG слоёв PSD и декод картинок для текстур идут
 * параллельно на [workers] потоках; одновременно в памяти - не больше [workers] картинок.
 */
object ElementInsertPerf {
    /** Потоков на сжатие/декод: ядер минус одно (главному потоку), от 1 до 3 (память телефона). */
    fun workers(cores: Int): Int = (cores - 1).coerceIn(1, 3)

    /**
     * Слой можно загрузить в текстуру параллельно: обычная картинка из файла. Текст (рисуется на месте), видео (кадр
     * через декодер), векторный слой, камера, группа, символ и служебные слои - по одному, как раньше.
     */
    fun parallelUpload(m: MediaItem): Boolean =
        m.kind == MediaKind.IMAGE && !m.isText && !m.isRig && !(m.vector && m.vectors.isNotEmpty()) && m.file.isNotEmpty()
}
