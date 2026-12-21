package com.vibetoon.domain.perf

/**
 * 0.8.36: память результатов по ключу (слой, кадр) с вытеснением давно не использованных записей (LRU).
 *
 * Для решений пинов (ARAP) слоёв с сеткой: раньше живой слой хранил одно решение (последний кадр), а копии «Отголосков
 * кадров» - свою таблицу, которая очищалась ЦЕЛИКОМ при переполнении (96 записей: 9 сеток × копии - каждые 2-3 кадра).
 * При протяжке туда-обратно и при Play с отголосками одни и те же (слой, кадр) решались заново. Теперь одна таблица для
 * живого слоя и копий: копия «Отголоска» кадра f−k берёт решение, посчитанное, когда плейхед был на f−k. Запись
 * проверяется вызывающим по всем входам (сетка, пины, смещения, масштаб) - устаревшая не используется.
 *
 * Не потокобезопасна (главный поток). Без выделений на попадание.
 */
class FrameLru<V : Any>(val capacity: Int) {
    init { require(capacity > 0) }
    private val map = object : LinkedHashMap<Long, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, V>?): Boolean = size > capacity
    }
    var hits = 0L; private set
    var misses = 0L; private set

    fun get(layer: Int, frame: Int): V? = map[key(layer, frame)].also { if (it != null) hits++ else misses++ }
    fun put(layer: Int, frame: Int, v: V) { map[key(layer, frame)] = v }
    /** Слой изменился (новая сетка, пины удалены): его записи больше не нужны. */
    fun dropLayer(layer: Int) { map.keys.removeAll { (it ushr 32).toInt() == layer } }
    fun clear() { map.clear() }
    val size: Int get() = map.size

    companion object {
        fun key(layer: Int, frame: Int): Long = (layer.toLong() shl 32) or (frame.toLong() and 0xffffffffL)
    }
}
