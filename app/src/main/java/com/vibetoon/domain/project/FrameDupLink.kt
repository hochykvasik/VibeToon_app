package com.vibetoon.domain.project

/**
 * 0.8.32: связь дублей кадров с исходником (меню кадров, «Связывать дубли с исходником»). Связанный дубль - та же
 * запись рисунка (как повтор цикла [FrameCycle]): правка кистью видна в обоих. Несвязанный (по умолчанию) - копия файла:
 * правки независимы. Трансформация слоя двигает все его кадры в обоих случаях; только кадр под плейхедом меняет
 * «Трансформировать только этот кадр».
 */
object FrameDupLink {
    const val PREF = "frame_dup_linked"
    const val DEFAULT = false

    /** Файл рисунка дубля: связанный - файл исходника [src], иначе новый файл assets/[newName]. */
    fun file(src: String, newName: String?, linked: Boolean): String = if (linked || newName == null) src else "assets/$newName"

    /** Рисунки слоя, связанные с рисунком [start] (тот же файл), кроме него самого. */
    fun linkedWith(cells: List<FrameCell>, start: Int): List<Int> {
        val f = cells.firstOrNull { it.start == start }?.file ?: return emptyList()
        return cells.filter { it.file == f && it.start != start }.map { it.start }
    }
}
