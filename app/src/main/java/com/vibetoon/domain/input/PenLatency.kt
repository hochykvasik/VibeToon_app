package com.vibetoon.domain.input

/**
 * 0.8.35: диагностика задержки пера за штрих (журнал «VT/Pen» при отпускании). Для разбора жалоб «быстрый штрих кистью
 * из каталога отстаёт, рвётся»: сколько событий пришло, сколько точек (с историческими), сколько штампов ушло в GL,
 * средняя и наибольшая задержка от времени события (MotionEvent) до его обработки в ViewModel и сколько событий
 * обработано позже одного кадра 60 Гц. Это измерение на устройстве, а не исправление: числа нужны, чтобы отличить
 * задержку ввода (главный поток занят) от нехватки штампов (шаг кисти, разброс) и от медленного GL.
 *
 * Чистый Kotlin без Android (время передаёт вызывающий), без выделений памяти на событие; не потокобезопасен (главный поток).
 */
class PenLatency {
    companion object {
        /** Кадр 60 Гц, мс: событие, обработанное позже, - «опоздавшее». */
        const val LATE_MS = 16L
    }

    var events = 0; private set
    var points = 0; private set
    var dabs = 0L; private set
    var maxMs = 0L; private set
    var late = 0; private set
    private var sumMs = 0L

    fun reset() { events = 0; points = 0; dabs = 0L; maxMs = 0L; late = 0; sumMs = 0L }

    /** Событие пера с временем [eventMs] обработано в момент [nowMs]; в нём [count] точек (исторические + текущая). */
    fun event(eventMs: Long, nowMs: Long, count: Int) {
        if (eventMs < 0 || nowMs < 0) return
        val d = (nowMs - eventMs).coerceAtLeast(0L)
        events++
        points += count.coerceAtLeast(0)
        sumMs += d
        if (d > maxMs) maxMs = d
        if (d > LATE_MS) late++
    }

    /** В GL ушло [n] штампов. */
    fun dabs(n: Int) { if (n > 0) dabs += n }

    val avgMs: Float get() = if (events == 0) 0f else sumMs.toFloat() / events

    /** Строка журнала за штрих или null (событий не было). */
    fun summary(): String? = if (events == 0) null else
        "stroke: events=$events points=$points dabs=$dabs latency avg=${"%.1f".format(java.util.Locale.US, avgMs)}ms max=${maxMs}ms late(>${LATE_MS}ms)=$late"
}
