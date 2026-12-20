package com.vibetoon.domain.ui

/**
 * 0.8.35: окно «Кисти» (каталог: разделы слева, карточки с превью мазка справа).
 *
 * Причина «растянутых» мазков в карточках: превью мазка рисуется в картинку [PREVIEW_W_PX]×[PREVIEW_H_PX] (4:1), а
 * карточка показывала его на всю свою ширину при высоте 40 dp с ContentScale.FillBounds. В окне шириной до 440 dp
 * карточка ~300×40 dp (7.5:1) - мазок растягивался по горизонтали почти вдвое (штамп-кружок становился овалом).
 * Теперь окно уже ([PANEL_MAX_DP]), колонка разделов уже ([SECTIONS_DP]), а превью - в своих пропорциях
 * ([PREVIEW_ASPECT], без растяжения). Каталог, группы, «.vtbrush», QR и конструктор не меняются.
 */
object BrushMenuSpec {
    const val PANEL_MAX_DP = 360
    const val PANEL_MIN_DP = 280
    /** Отступ окна от краёв экрана (с двух сторон вместе), dp. */
    const val SCREEN_MARGIN_DP = 16
    const val SECTIONS_DP = 104
    /** Размер картинки превью мазка (requestBrushPreviews) и её пропорции - карточка показывает её без растяжения. */
    const val PREVIEW_W_PX = 256
    const val PREVIEW_H_PX = 64
    const val PREVIEW_ASPECT = PREVIEW_W_PX.toFloat() / PREVIEW_H_PX

    /** Ширина окна при ширине экрана [screenWidthDp]: не шире [PANEL_MAX_DP] и экрана, не уже [PANEL_MIN_DP]. */
    fun panelWidth(screenWidthDp: Int): Int = minOf(PANEL_MAX_DP, screenWidthDp - SCREEN_MARGIN_DP).coerceAtLeast(PANEL_MIN_DP)

    /** Растяжение превью по горизонтали, если показать его в рамке [boxW]×[boxH] с заполнением (1 - без искажения). */
    fun stretch(boxW: Float, boxH: Float): Float =
        if (!(boxW > 0f) || !(boxH > 0f)) 1f else (boxW / boxH) / PREVIEW_ASPECT
}
