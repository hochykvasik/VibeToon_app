package com.vibetoon.domain.input

/**
 * 0.8.32: задержка линии пера. Compose по умолчанию копит события касания до кадра экрана (буферизованная доставка):
 * точки пера 120-240 Гц приходят пачкой раз в кадр, штрих отстаёт от пера на кадр и больше. В начале касания пером
 * холст просит у системы небуферизованную доставку (View.requestUnbufferedDispatch) - точки приходят сразу, штампы
 * уходят в рендер в том же кадре. Пальцы и мышь не меняются (жесты холста - как были). Сглаживание, стабилизатор и
 * нажим не трогаются - качество линии то же.
 */
object StylusLatency {
    /** Значения android.view.MotionEvent (здесь без Android - проверяется unit-тестами). */
    const val ACTION_DOWN = 0
    const val ACTION_POINTER_DOWN = 5
    const val TOOL_TYPE_STYLUS = 2
    const val TOOL_TYPE_ERASER = 4

    /** Просить небуферизованную доставку: начало касания ([actionMasked] DOWN / POINTER_DOWN) пером или ластиком пера. */
    fun wantsUnbuffered(actionMasked: Int, toolType: Int): Boolean =
        (actionMasked == ACTION_DOWN || actionMasked == ACTION_POINTER_DOWN) && (toolType == TOOL_TYPE_STYLUS || toolType == TOOL_TYPE_ERASER)
}
