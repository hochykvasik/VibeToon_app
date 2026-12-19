package com.vibetoon.domain.ui

import kotlin.math.max

/**
 * 0.8.33: раскладка телефона в портрете.
 *  - Правая панель (слои, эффекты, трансформации, настройки трансформации, клип, коррекция) выезжает не с самого верха,
 *    а в нижней части экрана: верх холста остаётся виден.
 *  - Строка инструментов под холстом и таймлайн независимы: у каждого своя кнопка свернуть/развернуть и свой хват высоты.
 *  - В узком портрете подписи под значками инструментов прячутся (только значки); «Отменить» / «Повторить» остаются.
 */
object PortraitPanels {
    /** Доля высоты области редактора под правую панель в портрете. */
    const val PANEL_FRACTION = 0.62f
    const val MIN_PANEL_DP = 300f
    /** Верхняя панель редактора: панель в ландшафте начинается под ней (как раньше). */
    const val TOP_BAR_DP = 48f

    /** Отступ сверху выезжающей правой панели телефона, dp. */
    fun sidePanelTopDp(areaH: Float, portrait: Boolean): Float {
        val h = if (areaH.isFinite()) max(0f, areaH) else 0f
        if (!portrait) return TOP_BAR_DP
        val panel = max(h * PANEL_FRACTION, MIN_PANEL_DP)
        return (h - panel).coerceIn(TOP_BAR_DP, max(TOP_BAR_DP, h))
    }

    /** Ширина портрета, ниже которой у кнопок инструментов только значки (подпись - в описании для TalkBack). */
    const val ICONS_ONLY_BELOW_DP = 420f
    fun iconsOnly(widthDp: Float, portrait: Boolean): Boolean = portrait && widthDp.isFinite() && widthDp < ICONS_ONLY_BELOW_DP

    // ---- строка инструментов под холстом: своя высота и своё сворачивание (независимо от таймлайна)

    /** Высота одного ряда инструментов, dp (см. [EditorLayout.TOOL_STRIP_DP]). */
    const val ROW_DP = EditorLayout.TOOL_STRIP_DP
    /** Хват над строкой инструментов, dp. */
    const val GRIP_DP = 14f
    const val MAX_ROWS = 2

    /** Рядов инструментов при высоте [heightDp] (0 - по умолчанию, один ряд); 0 рядов - строка свёрнута. */
    fun stripRows(open: Boolean, heightDp: Float): Int = when {
        !open -> 0
        !heightDp.isFinite() || heightDp <= 0f -> 1
        heightDp >= ROW_DP * 1.5f -> MAX_ROWS
        else -> 1
    }

    /** Новая высота строки после протяжки хвата на [dyDp] (вверх - отрицательное): от одного до [MAX_ROWS] рядов. */
    fun dragStrip(heightDp: Float, dyDp: Float): Float {
        val cur = if (heightDp.isFinite() && heightDp > 0f) heightDp else ROW_DP
        val d = if (dyDp.isFinite()) dyDp else 0f
        return (cur - d).coerceIn(ROW_DP, ROW_DP * MAX_ROWS)
    }

    /** Отпускание хвата: высота встаёт ровно на целое число рядов. */
    fun settleStrip(heightDp: Float): Float = ROW_DP * stripRows(true, heightDp)

    /** Кнопки по рядам: [n] кнопок в [rows] рядов, первые ряды полнее. */
    fun splitRows(n: Int, rows: Int): List<IntRange> {
        if (n <= 0) return emptyList()
        val r = rows.coerceIn(1, MAX_ROWS)
        val per = (n + r - 1) / r
        return (0 until r).map { i -> (i * per) until minOf(n, (i + 1) * per) }.filter { !it.isEmpty() }
    }

    // ---- три состояния панели слоёв на телефоне

    /** Скрыта -> компактная (миниатюры, мультивыбор и перенос) -> полная (группировка, слияние, свойства). */
    enum class LayersStage { HIDDEN, COMPACT, FULL }

    fun next(s: LayersStage): LayersStage = when (s) {
        LayersStage.HIDDEN -> LayersStage.COMPACT
        LayersStage.COMPACT -> LayersStage.FULL
        LayersStage.FULL -> LayersStage.HIDDEN
    }

    /** Ширина компактной панели (столбец миниатюр), dp. */
    const val COMPACT_DP = 96f

    fun decodeStage(text: String?): LayersStage = LayersStage.values().firstOrNull { it.name == text } ?: LayersStage.HIDDEN
}
