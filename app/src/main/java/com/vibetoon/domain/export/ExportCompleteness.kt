package com.vibetoon.domain.export

/**
 * 0.8.34: полнота кадров экспорта MP4 при нехватке памяти GPU. 0.8.35: те же правила у MOV (альфа), GIF и
 * PNG-последовательности - кадр снимается заново, пока вытесненные текстуры не догрузятся (MainViewModel.captureExportFrame).
 *
 * Было: кадр экспорта перерисовывался, пока в очереди были загрузки текстур, и уходил в кодек, даже если у видимого
 * слоя текстуры не оказалось (вытеснена при нехватке видеопамяти, загрузка отклонена бюджетом). Рендерер считал такие
 * слои ([FrameStats.missing], 6-е число frameStats), но экспорт это число не читал: слой, маска или эффект молча
 * пропадали из файла, а итог экспорта говорил только об отказах загрузки за всё время.
 *
 * Стало: после отрисовки кадра читается число видимых слоёв без текстуры. Если оно > 0, ViewModel просит догрузить
 * вытесненные текстуры, а кадр рисуется заново, пока текстуры не придут, но не дольше [frameWaitMs] на кадр и
 * [totalWaitMs] на весь экспорт (экспорт не зависает навсегда). После кадра, который так и не дождался, следующие ждут
 * только [SHORT_WAIT_MS] (текстура, скорее всего, не придёт) - пока очередной кадр снова не станет полным.
 * Не дождались - кадр записывается как есть, а в итог
 * экспорта идёт явная строка: сколько кадров неполные, с какого кадра и сколько слоёв не хватило ([note]).
 * Пауза/отмена прерывают ожидание как обычно.
 *
 * Чистая логика без Android и GL: unit-тесты (Release0834Test). Не потокобезопасен: вызывать из GL-потока.
 */
class ExportCompleteness(val frameWaitMs: Long = FRAME_WAIT_MS, val totalWaitMs: Long = TOTAL_WAIT_MS) {
    enum class Decision {
        /** Все видимые слои на месте - кадр в кодек. */
        ACCEPT,
        /** Не хватает текстур - догрузить и нарисовать кадр снова. */
        RETRY,
        /** Ждать больше нельзя - кадр в кодек неполным (учтён в [note]). */
        ACCEPT_INCOMPLETE
    }

    private var frame = -1
    private var since = 0L
    private var waitedTotal = 0L
    private var shortWait = false

    /** Кадров, записанных с недостающими слоями. */
    var incompleteFrames = 0
        private set
    /** Первый неполный кадр (-1 - не было). */
    var firstIncomplete = -1
        private set
    /** Наибольшее число недостающих слоёв в одном кадре. */
    var maxMissing = 0
        private set
    /** Кадров, которые пришлось перерисовать, пока догружались текстуры (и в итоге записаны полными или нет). */
    var retriedFrames = 0
        private set

    /** Итог отрисовки кадра [index]: [missing] видимых слоёв без текстуры, [nowMs] - монотонное время. */
    fun onFrame(index: Int, missing: Int, nowMs: Long): Decision {
        if (missing <= 0) {
            if (frame == index) { finishWait(nowMs); shortWait = false }
            frame = -1
            return Decision.ACCEPT
        }
        if (frame != index) {
            frame = index
            since = nowMs
            retriedFrames++
        }
        val waited = (nowMs - since).coerceAtLeast(0L)
        val limit = if (shortWait) minOf(SHORT_WAIT_MS, frameWaitMs) else frameWaitMs
        if (waited < limit && waitedTotal + waited < totalWaitMs) return Decision.RETRY
        finishWait(nowMs)
        frame = -1
        shortWait = true
        incompleteFrames++
        if (firstIncomplete < 0) firstIncomplete = index
        if (missing > maxMissing) maxMissing = missing
        return Decision.ACCEPT_INCOMPLETE
    }

    private fun finishWait(nowMs: Long) {
        waitedTotal += (nowMs - since).coerceAtLeast(0L)
    }

    /** Сколько всего экспорт ждал догрузки текстур, мс. */
    val waitedMs: Long get() = waitedTotal

    /** Строка в итог экспорта или null (все кадры полные). Кадры - с 1, как в окне экспорта. */
    fun note(): String? = if (incompleteFrames <= 0) null else
        "Не хватило памяти GPU: в {} кадрах (с кадра {}) не показаны до {} слоёв. Скройте лишние слои или уменьшите разрешение и повторите экспорт"
            .replaceFirst("{}", "$incompleteFrames").replaceFirst("{}", "${firstIncomplete + 1}").replaceFirst("{}", "$maxMissing")

    companion object {
        const val FRAME_WAIT_MS = 3_000L
        const val TOTAL_WAIT_MS = 30_000L
        const val SHORT_WAIT_MS = 250L
        /** Пауза между повторами кадра: GL-поток отдаёт время загрузкам. */
        const val RETRY_SLEEP_MS = 12L
        /**
         * 0.8.35: пауза между повторными снимками кадра GIF/PNG/MOV (снимок сам дорисовывает очередь загрузок до ~1.5 с,
         * пауза даёт ViewModel поставить вытесненные текстуры в очередь).
         */
        const val CAPTURE_RETRY_MS = 40L
        /** 0.8.35: форматы, у которых кадры проверяются на полноту (MP4 - в GL-потоке, остальные - через снимок). */
        val CHECKED_FORMATS: List<String> = listOf("MP4", "MOV", "GIF", "PNG")
        /** Индекс числа «видимых слоёв без текстуры» в RenderNative.frameStats. */
        const val STATS_MISSING = 5

        /** Число недостающих слоёв из frameStats (нет данных - 0). */
        fun missingOf(stats: IntArray?): Int = stats?.getOrNull(STATS_MISSING)?.coerceAtLeast(0) ?: 0
    }
}
