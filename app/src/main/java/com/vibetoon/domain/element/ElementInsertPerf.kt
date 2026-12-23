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

    /**
     * 0.8.34: слой PSD элемента уходит в текстуру сразу после чтения (до этого его PNG сжимался, а после вставки
     * декодировался обратно - вторая полная работа на каждый слой). Можно, когда картинка не больше предела декодера
     * [maxSide] (иначе декодер её уменьшил бы - текстура должна совпасть с той, что даст файл при следующем открытии).
     */
    fun directUpload(w: Int, h: Int, maxSide: Int): Boolean = w > 0 && h > 0 && maxOf(w, h) <= maxSide

    /**
     * 0.8.34: замеры этапов вставки (мс) для лога «VT/Element»: разбор и план, копирование файлов, чтение слоёв PSD
     * (с загрузкой в текстуры и сжатием PNG), слияние (одна запись Undo), загрузка остальных текстур.
     */
    class Timer(private val start: Long) {
        private val marks = ArrayList<Pair<String, Long>>()

        fun mark(stage: String, now: Long) { synchronized(marks) { marks += stage to now } }

        /** Длительность этапов по порядку: от предыдущей отметки (первый - от начала). */
        fun stages(): List<Pair<String, Long>> = synchronized(marks) {
            var prev = start
            marks.map { (n, t) -> (n to (t - prev).coerceAtLeast(0L)).also { prev = t } }
        }

        val totalMs: Long get() = synchronized(marks) { ((marks.lastOrNull()?.second ?: start) - start).coerceAtLeast(0L) }

        fun report(layers: Int, direct: Int): String =
            "insert element: $layers layers ($direct direct textures), ${totalMs} ms: " + stages().joinToString(", ") { "${it.first} ${it.second}" }
    }
}
