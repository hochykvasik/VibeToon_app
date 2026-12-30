package com.vibetoon.domain.anim

/** GL готовит пиксели для одного мазка. Запоздавший ответ не должен заменить новый, даже при повторном открытии слоя. */
internal class LiquifyPrefetch {
    class Request(val key: LiquifySource.Key)
    class Pixels(val width: Int, val height: Int, val argb: IntArray)

    private var current: Request? = null
    private var ready: Pixels? = null

    @Synchronized
    fun begin(key: LiquifySource.Key): Request? {
        if (current?.key == key) return null
        ready = null
        return Request(key).also { current = it }
    }

    @Synchronized
    fun complete(request: Request, pixels: Pixels?) {
        if (current !== request) return
        if (pixels == null) current = null
        ready = pixels
    }

    /** Передаёт массив рабочему буферу. После этого мазок может менять его на месте. */
    @Synchronized
    fun take(key: LiquifySource.Key): Pixels? {
        if (current?.key != key) return null
        val pixels = ready ?: return null
        clear()
        return pixels
    }

    @Synchronized
    fun clear() {
        current = null
        ready = null
    }
}
