package com.vibetoon

import android.util.Log

/**
 * 0.9.0: отладочные строки редактора и экспорта (теги VT/Pad, VT/Persp, VT/Export) выключены в релизе.
 * Предупреждения и ошибки ([Log.w], [Log.e]) пишутся всегда. Включить для отладки - [DEBUG] = true.
 */
object VtLog {
    const val DEBUG = false

    fun i(tag: String, msg: String) {
        if (DEBUG) Log.i(tag, msg)
    }
}
