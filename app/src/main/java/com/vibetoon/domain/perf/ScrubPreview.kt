package com.vibetoon.domain.perf

/**
 * 0.8.36: быстрый предпросмотр при ручной протяжке плейхеда (без Play).
 *
 * Причина «вязкой» протяжки на 3K-планшете: каждый шаг протяжки рисовал кадр в полном размере окна (≈ 6,8 Мп) со всеми
 * эффектами - «Отголоски кадров» (N копий поддерева с сетками), «Размытие в движении», размытие групп, - а уменьшенный
 * буфер сцены («Разрешение при Play») включался только в Play. На телефоне (≈ 2,6 Мп) тот же кадр в 2,6 раза дешевле.
 *
 * Теперь, пока палец ведёт плейхед ([ScrubSettle.active]), сцена рисуется в уменьшенный буфер (тот же путь, что Play:
 * буфер сцены растягивается на окно одним blit, только GPU), а когда палец остановился ([ScrubSettle.SETTLE_MS]) -
 * точный кадр в полном размере. Экспорт, снимки, рисование и пауза - всегда 100% (рендерер не включает уменьшение
 * при exportMode/paintActive, см. PlaybackScalePolicy.h). Данные проекта, кэши сеток и эффектов не трогаются.
 */
object ScrubPreview {
    /**
     * Масштаб буфера сцены при протяжке: 1 - без уменьшения.
     * 0.8.39: на телефоне в портрете/ландшафте при включённой кальке ([onionActive]) тоже включается облегчённый
     * буфер 0,65 - иначе каждый шаг протяжки перерисовывает сцену и полупрозрачных призраков в полном разрешении окна.
     */
    fun scale(largeScreen: Boolean, tier: DeviceTier.Tier, thermalDegraded: Boolean, onionActive: Boolean = false): Float = when {
        thermalDegraded -> 0.5f
        tier == DeviceTier.Tier.LOW -> 0.6f
        largeScreen -> 0.6f
        onionActive -> 0.65f
        else -> 1f
    }

    /**
     * Начальная ступень «Авто» Play с учётом тепла: перегрев - сразу наименьшая ступень (0,5), иначе прежняя
     * [autoStart] (большой экран 0,75, остальные 1).
     */
    fun playStart(autoStart: Float, thermalDegraded: Boolean): Float = if (thermalDegraded) 0.5f else autoStart

    /** Включать ли уменьшение: идёт протяжка, не Play, не рисование и масштаб меньше 1. */
    fun active(scrubbing: Boolean, playing: Boolean, painting: Boolean, scale: Float): Boolean = scrubbing && !playing && !painting && scale < 1f
}
