package com.vibetoon.domain.input

/**
 * 0.8.33: рамку трансформации выделения двигают и пальцем, и пером. После касания пером палец не рисует («Пальцем не
 * рисовать после пера», как в Krita) - но раньше эта защита гасила палец и на рамке выделения: подвинуть или повернуть
 * выделенное пальцем было нельзя. Теперь палец на рамке (ручки, внутри, ножка поворота) проходит; ладонь у прижатого
 * пера и касание крупным пятном по-прежнему гасятся.
 */
object TransformTouch {
    /**
     * Гасить касание пальца у растрового инструмента: [palmNearPen] - перо прижато рядом, [autoBlocked] - палец после
     * пера не рисует, [palmInGesture] - пятно касания ладони, [onTransformTarget] - касание попало в рамку выделения.
     */
    fun fingerBlocked(palmNearPen: Boolean, autoBlocked: Boolean, palmInGesture: Boolean, onTransformTarget: Boolean): Boolean =
        palmNearPen || palmInGesture || (autoBlocked && !onTransformTarget)
}
