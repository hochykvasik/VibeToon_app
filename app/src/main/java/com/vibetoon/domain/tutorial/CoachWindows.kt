package com.vibetoon.domain.tutorial

/**
 * 0.8.38: в каком окне рисуется подсветка цели урока. Полноэкранные окна-диалоги (конструктор кистей, окно «Физика»,
 * окно графика) - отдельные окна поверх редактора со своими координатами: цели внутри них подсвечивает слой урока самого
 * окна (`CoachOverlay(dialog = true)`), а слой редактора их не рисует.
 *
 * Причина бага: проверка была только для конструктора кистей (`studio:`) и графика (`curve:`). Цели окна «Физика»
 * (`phys:`) слой окна отбрасывал как «не свои», а слой редактора рисовал их под окном - в уроке физики кнопки окна не
 * подсвечивались ни в портрете, ни в альбомной ориентации.
 */
object CoachWindows {
    const val PHYS_PREFIX = "phys:"

    /** Цель внутри окна «Физика» 2D-контроллеров. */
    fun inPhysWindow(id: String): Boolean = id.startsWith(PHYS_PREFIX)

    /** Цель внутри окна-диалога (кроме окна графика - у него своя проверка [CurveCoach.inDialog]). */
    fun inDialogWindow(id: String): Boolean = com.vibetoon.domain.ui.StudioLayout.inStudio(id) || inPhysWindow(id)

    /** Цели в окне 2D-контроллера (кнопка «2D-контроллер β» - не в окне, она на панели сетки). */
    val PAD_WINDOW: Set<String> = setOf("pad:menu", "pad:physics", "pad:area", "pad:addkey", "pad:keyframe")

    /** Цели в теле окна 2D-контроллера: у свёрнутого в шапку окна их нет. */
    val PAD_BODY: Set<String> = setOf("pad:area", "pad:addkey", "pad:keyframe")

    /** Шаг про окно 2D-контроллера: урок открывает окно (как окно графика и конструктор кистей). */
    fun needsPadWindow(targets: List<String>?): Boolean = targets?.any { it in PAD_WINDOW } == true

    /** Шаг про площадку и кнопки внизу окна: свёрнутое окно урок разворачивает, спрятанное у края - возвращает. */
    fun needsPadBody(targets: List<String>?): Boolean = targets?.any { it in PAD_BODY } == true

    /** Шаг про окно «Физика»: урок открывает окно (нужен хотя бы один 2D-контроллер). */
    fun needsPhysWindow(targets: List<String>?): Boolean = targets?.any { it.startsWith(PHYS_PREFIX) } == true

    /** Раздел окна «Физика» под шаг или null (шаг не про раздел - раздел выбирает пользователь). */
    fun physTabFor(targets: List<String>?): Int? {
        for (t in targets.orEmpty()) when (t) {
            "phys:seg" -> return com.vibetoon.domain.anim.PhysIo.TAB_SEG
            "phys:in" -> return com.vibetoon.domain.anim.PhysIo.TAB_IN
            "phys:out" -> return com.vibetoon.domain.anim.PhysIo.TAB_OUT
            "phys:breath" -> return com.vibetoon.domain.anim.PhysIo.TAB_BREATH
        }
        return null
    }
}
