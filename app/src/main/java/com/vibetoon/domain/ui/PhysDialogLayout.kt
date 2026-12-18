package com.vibetoon.domain.ui

/**
 * 0.8.27: раскладка окна «Физика» поверх [CurveEditorLayout] для телефона в портрете и ландшафте. Высоты не складываются
 * сверх окна (раньше в портрете 0.8·график + таймлайн + настройки выходили за окно и обрезали настройки):
 *  - узкое окно (STACK): мини-холст - доля графика, но так, чтобы под ним остались таймлайн и не меньше
 *    [MIN_SETTINGS_DP] настроек; настройки занимают весь остаток высоты;
 *  - широкое (SIDE): мини-холст - остаток колонки после таймлайна, настройки - вся высота справа.
 * Схема входа («Проба пальцем») - крупнее на большом мини-холсте, но не больше половины его меньшей стороны.
 */
object PhysDialogLayout {
    /** Высота таймлайна окна: строка кнопок 40 dp + до 3 строк ключей по 18 dp. */
    const val TIMELINE_DP = 94f
    const val MIN_SETTINGS_DP = 150f
    const val MIN_CANVAS_DP = 110f

    /** Высота мини-холста в узком окне высотой [heightDp] при высоте графика плана [graphDp]. */
    fun stackCanvas(graphDp: Float, heightDp: Float): Float {
        val h = if (heightDp.isFinite() && heightDp > 0f) heightDp else 480f
        val g = if (graphDp.isFinite() && graphDp > 0f) graphDp else CurveEditorLayout.MIN_GRAPH_DP
        return minOf(g * 0.8f, h - TIMELINE_DP - MIN_SETTINGS_DP).coerceAtLeast(MIN_CANVAS_DP)
    }

    // ---- 0.8.29: высота мини-холста ручкой под ним (узкое окно, портрет телефона)

    /** Высота полоски-ручки под мини-холстом (зона касания), dp. */
    const val HANDLE_DP = 16f
    /** Меньшая высота мини-холста, которую можно выбрать ручкой, dp. */
    const val USER_MIN_CANVAS_DP = 72f
    /** Сколько настроек остаётся под таймлайном, когда мини-холст растянут до предела, dp. */
    const val USER_MIN_SETTINGS_DP = 64f
    /** Высота «как раньше» (ручку не тянули или вернули двойным тапом). */
    const val AUTO = 0f

    /** Предел высоты мини-холста ручкой в окне высотой [heightDp]. */
    fun userMax(heightDp: Float): Float {
        val h = if (heightDp.isFinite() && heightDp > 0f) heightDp else 480f
        return (h - TIMELINE_DP - HANDLE_DP - USER_MIN_SETTINGS_DP).coerceAtLeast(USER_MIN_CANVAS_DP)
    }

    /** Высота мини-холста в узком окне: выбранная ручкой ([userDp] > 0, в пределах) или [stackCanvas]. */
    fun canvasHeight(userDp: Float, graphDp: Float, heightDp: Float): Float =
        if (!(userDp > 0f) || !userDp.isFinite()) stackCanvas(graphDp, heightDp) else userDp.coerceIn(USER_MIN_CANVAS_DP, userMax(heightDp))

    /** Высота во время протяжки ручки на [dyDp] от [startDp]. */
    fun dragCanvas(startDp: Float, dyDp: Float, heightDp: Float): Float {
        val s = if (startDp.isFinite()) startDp else USER_MIN_CANVAS_DP
        val d = if (dyDp.isFinite()) dyDp else 0f
        return (s + d).coerceIn(USER_MIN_CANVAS_DP, userMax(heightDp))
    }

    /** Сторона схемы входа на мини-холсте [wDp]×[hDp]. */
    fun chainDp(wDp: Float, hDp: Float): Float = (minOf(wDp, hDp) * 0.45f).coerceIn(96f, 200f).coerceAtMost(maxOf(96f, minOf(wDp, hDp) - 16f))
}
