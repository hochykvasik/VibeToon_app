package com.vibetoon.domain.input

/**
 * 0.8.35: время точек штриха для динамики скорости кисти. Раньше каждая точка (и исторические точки события пера,
 * пришедшие пачкой) получала одно и то же время обработки - `SystemClock.uptimeMillis()` в момент вызова: скорость
 * между точками пачки была неизвестна и обновлялась ступенькой раз в событие. Теперь точки пачки получают время,
 * равномерно распределённое между прошлым событием и текущим (исторические точки MotionEvent идут с частотой
 * дискретизации пера - почти равномерно), последняя точка - ровно время события.
 *
 * Если событий не было (палец без пачки, служебные пути) или точек пришло больше, чем объявлено (стабилизатор досылает
 * хвост), - время текущего события или переданное «сейчас»; время никогда не идёт назад. Чистый Kotlin, без выделений.
 */
class PenClock {
    private var prevMs = -1L
    private var eventMs = -1L
    private var count = 0
    private var index = 0
    private var lastOut = -1L

    /** Новое событие пера со временем [eventTimeMs] и [points] точками (исторические + текущая). */
    fun event(eventTimeMs: Long, points: Int) {
        if (eventTimeMs < 0) return
        prevMs = if (eventMs >= 0 && eventMs <= eventTimeMs) eventMs else eventTimeMs
        eventMs = eventTimeMs
        count = points.coerceAtLeast(1)
        index = 0
    }

    /** Время следующей точки штриха; [nowMs] - запасное время, если событий пера не было. */
    fun next(nowMs: Long): Long {
        val t = if (eventMs < 0) nowMs
        else if (index >= count) eventMs
        else prevMs + (eventMs - prevMs) * (index + 1) / count
        index++
        val out = if (lastOut >= 0 && t < lastOut) lastOut else t
        lastOut = out
        return out
    }

    /** Конец штриха: следующее касание начинает с чистого листа. */
    fun reset() { prevMs = -1L; eventMs = -1L; count = 0; index = 0; lastOut = -1L }
}
