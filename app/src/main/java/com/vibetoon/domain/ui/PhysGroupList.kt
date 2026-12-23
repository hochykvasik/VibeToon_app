package com.vibetoon.domain.ui

import com.vibetoon.domain.anim.PhysGroup
import com.vibetoon.domain.anim.PhysMath

/**
 * 0.8.30 (Бета): выбор группы в окне «Физика» при многих группах.
 *  - До [CHIPS_MAX] групп - строка чипов (как раньше) и кнопка списка рядом.
 *  - Больше - вместо длинной горизонтальной строки кнопка с именем активной группы и счётчиком: она открывает список
 *    групп с вертикальной прокруткой (активная подсвечена, список открывается прокрученным к ней, касание - выбор).
 *  - Долгое нажатие на группу (чип или строка списка) - меню «Переименовать» / «Удалить».
 * Чистые функции - проверяются тестами без Compose.
 */
object PhysGroupList {
    /** Чипов в строке не больше: дальше - кнопка списка. */
    const val CHIPS_MAX = 6
    /** Высота строки списка, dp (имя + строка связки). */
    const val ROW_DP = 52f
    /** Список не ниже трёх строк и не выше доли экрана [SCREEN_SHARE]. */
    const val MIN_ROWS = 3
    const val SCREEN_SHARE = 0.6f

    /** Строка чипов или кнопка списка. */
    fun showChips(count: Int): Boolean = count <= CHIPS_MAX

    /** Кнопка списка рядом с чипами - когда есть из чего выбирать. */
    fun showListButton(count: Int): Boolean = count >= 2

    /** Счётчик на кнопке: «номер активной / всего» (без активной - всего / предел). */
    fun counter(groups: List<PhysGroup>, activeId: Int): String {
        val i = groups.indexOfFirst { it.id == activeId }
        return if (i < 0) "${groups.size} / ${PhysMath.MAX_GROUPS}" else "${i + 1} / ${groups.size}"
    }

    /** Высота списка, dp: все строки, но не выше [SCREEN_SHARE] экрана [screenDp] (и не ниже [MIN_ROWS] строк). */
    fun listHeightDp(count: Int, screenDp: Float): Float {
        val all = count.coerceAtLeast(1) * ROW_DP
        val cap = maxOf(MIN_ROWS * ROW_DP, (if (screenDp.isFinite() && screenDp > 0f) screenDp else 640f) * SCREEN_SHARE)
        return minOf(all, cap)
    }

    /** Видимых строк в списке высотой [heightDp]. */
    fun visibleRows(heightDp: Float): Int = (heightDp / ROW_DP).toInt().coerceAtLeast(1)

    /**
     * Первая видимая строка, чтобы активная [index] была посередине (у краёв списка - край). Список открывается так:
     * активную группу из 20+ не нужно искать прокруткой.
     */
    fun firstVisible(index: Int, count: Int, visible: Int): Int {
        if (count <= 0 || index < 0) return 0
        val v = visible.coerceAtLeast(1)
        return (index - v / 2).coerceIn(0, (count - v).coerceAtLeast(0))
    }

    /** Строка связки под именем в списке: число звеньев и выходов, отметка «выкл.». */
    fun details(g: PhysGroup): Details = Details(g.segs.size, g.outs.size, g.enabled, g.breathing)

    data class Details(val segs: Int, val outs: Int, val enabled: Boolean, val breathing: Boolean)
}
