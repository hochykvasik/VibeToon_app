package com.vibetoon.domain.input

/** В одном жесте пикер допускается только для неподвижного одиночного указателя. */
object LongPressPicker {
    fun cancelled(pointerStillDown: Boolean, pressedCount: Int, consumed: Boolean, distance: Float, slop: Float): Boolean =
        !pointerStillDown || pressedCount != 1 || consumed || !distance.isFinite() || distance > slop

    /**
     * 0.8.17: какие инструменты пускают пипетку удержанием. Кисть и ластик - да (точка под неподвижным пальцем
     * отменяется, так пипетка работает и в режиме полного рисования); тянется направляющая линейки - нет; растровые
     * инструменты (лассо, выделение, заливка) - нет: у них удержание занято своим жестом.
     */
    /**
     * 0.8.33: какой указатель берёт пипетку удержанием. Палец - всегда; перо - только с настройкой «Пипетка удержанием
     * и пером»: иначе медленная линия или пауза пера посреди штриха отменяли точку и брали цвет.
     */
    fun pointerAllows(isPen: Boolean, stylusAllowed: Boolean): Boolean = !isPen || stylusAllowed

    fun toolAllows(paintTool: Boolean, draggingGuide: Boolean, rasterTool: Boolean): Boolean =
        !rasterTool && !(paintTool && draggingGuide)
}
