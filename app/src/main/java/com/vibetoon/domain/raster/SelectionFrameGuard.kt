package com.vibetoon.domain.raster

/**
 * 0.8.33: выделение на покадровом слое не берёт пиксели чужого кадра. После перелистывания (в том числе с последнего
 * кадра на первый по кругу) текстура слоя ещё какое-то время держит прошлый рисунок, пока не загрузится рисунок нового
 * кадра; рамка трансформации и фрагмент выделения оставались от прошлого рисунка - выделение «цепляло» часть последнего
 * кадра.
 */
object SelectionFrameGuard {
    /** Рамку трансформации выделения снять при смене кадра: на слое выделения сменился показанный рисунок. */
    fun dropOnFrameChange(hasBox: Boolean, fileBefore: String?, fileAfter: String?): Boolean = hasBox && fileBefore != fileAfter

    enum class Grab { OK, EMPTY_FRAME, LOADING }

    /**
     * Можно ли начать выделение/перенос: обычный слой ([hasCells] = false) - всегда; покадровый - когда на кадре есть
     * рисунок [visibleFile], текстура уже показывает его ([shownFile]) и подмена закончилась ([busy] = false).
     */
    fun grab(hasCells: Boolean, visibleFile: String?, shownFile: String?, busy: Boolean): Grab = when {
        !hasCells -> Grab.OK
        visibleFile == null -> Grab.EMPTY_FRAME
        visibleFile != shownFile || busy -> Grab.LOADING
        else -> Grab.OK
    }
}
