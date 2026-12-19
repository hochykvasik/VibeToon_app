package com.vibetoon.domain.ui

/**
 * 0.8.33: круглая кнопка «Сбросить трансформацию» (кружок с крестиком) у низа холста. Раньше сброс был только в конце
 * прокручиваемой строки инструментов таймлайна - его было не найти. Открыта рамка трансформации выделения с правками -
 * кнопка возвращает рамку в исходное положение (фрагмент на месте, рамка открыта); иначе - сброс трансформации
 * выделенного слоя (как прежняя кнопка).
 */
object QuickReset {
    enum class Target { NONE, SELECTION_BOX, LAYER }

    fun target(selBoxOpen: Boolean, selBoxIdentity: Boolean, layerSelected: Boolean, playing: Boolean, fullscreen: Boolean): Target = when {
        playing || fullscreen -> Target.NONE
        selBoxOpen && !selBoxIdentity -> Target.SELECTION_BOX
        selBoxOpen -> Target.NONE
        layerSelected -> Target.LAYER
        else -> Target.NONE
    }

    /** Размер кнопки и отступ от низа области холста, dp (над строкой состояния). */
    const val SIZE_DP = 40f
    const val BOTTOM_DP = 36f
}
