package com.vibetoon.domain.perf

/**
 * 0.8.4: «живые» миниатюры рисунков покадрового слоя и слоёв-рисунков на таймлайне.
 *
 * Причина ошибки «нарисованный кадр / новый слой не виден на таймлайне до перезапуска»: плитки рисунков на дорожке
 * ([com.vibetoon.data.FrameThumbs]) декодируются из PNG на диске, а рисунок пишется в PNG только при сохранении
 * (автосохранение, выход из проекта). Пока файл не записан, плитка нового или только что нарисованного кадра
 * показывала пустой белый квадрат или прежнюю версию - после перезапуска (файл уже на диске) всё появлялось.
 * Миниатюра слоя в строке имени тоже могла «застрять»: строка просит её у GL до 40 раз; если за это время слой был
 * пуст (новый слой без текстуры), попытки кончались, а последующий штрих не менял состояние (миниатюры и так не было) -
 * строка больше не просила её до перезапуска.
 *
 * Стало: после каждого штриха (и Undo/Redo рисунка) GL-миниатюра слоя заказывается сразу и запоминается здесь по
 * файлу ПОКАЗАННОГО рисунка - плитка этого рисунка берёт её раньше дисковой. Когда файл перезаписан с диска другим
 * путём (Undo чужого рисунка, вставка), живая миниатюра сбрасывается - плитка снова читает диск. Размер ограничен
 * ([cap], самые давние вытесняются), поэтому длинная покадровка не копит память. Без Android: T - тип картинки.
 */
class LiveCellThumbs<T : Any>(private val cap: Int = DEFAULT_CAP) {
    private val map = object : LinkedHashMap<String, T>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, T>?): Boolean = size > cap
    }
    /** Ревизия файла для миниатюр, положенных через [put] с версией; без версии запись строгому чтению недоступна. */
    private val revisions = HashMap<String, Int>()

    /** Свежая миниатюра рисунка [file] (абсолютный путь), снятая с текстуры слоя. */
    @Synchronized fun put(file: String, img: T) {
        map[file] = img
        revisions.remove(file)
    }

    /** Миниатюра файла [file] именно ревизии [revision] (для плитоки по файлу+ревизии). */
    @Synchronized fun put(file: String, img: T, revision: Int) {
        map[file] = img
        revisions[file] = revision
    }

    @Synchronized fun get(file: String): T? = map[file]

    /** Миниатюра только если она снята с той же ревизии файла; иначе null (не показываем чужую версию). */
    @Synchronized fun get(file: String, revision: Int): T? =
        if (revisions[file] == revision) map[file] else null

    /**
     * Файл [file] перезаписан на диске. [shownNow] - этот файл сейчас в текстуре слоя (его и записали из текстуры) -
     * живая миниатюра совпадает с диском и остаётся (без мигания старой версии); иначе сбрасывается.
     */
    @Synchronized fun diskChanged(file: String, shownNow: Boolean) {
        if (!shownNow) {
            map.remove(file)
            revisions.remove(file)
        }
    }

    @Synchronized fun remove(file: String) {
        map.remove(file)
        revisions.remove(file)
    }

    @Synchronized fun clear() {
        map.clear()
        revisions.clear()
    }

    @get:Synchronized val size: Int get() = map.size

    /** Что показать на плитке: живая миниатюра важнее дисковой. */
    fun pick(live: T?, disk: T?): T? = live ?: disk

    companion object {
        /** 48×48×4 байта ≈ 9 КБ: 256 рисунков - около 2,3 МБ в худшем случае. */
        const val DEFAULT_CAP = 256

        /**
         * Строка таймлайна снова просит миниатюру слоя, если с прошлой просьбы содержимое менялось ([epoch] вырос), даже
         * если прежние попытки кончились: ключ эффекта строки - (id, миниатюра, эпоха).
         */
        fun shouldRetry(lastEpoch: Int, epoch: Int, hasThumb: Boolean): Boolean = !hasThumb && epoch != lastEpoch
    }
}
