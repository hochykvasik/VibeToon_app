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

    // ---- 0.8.36: нижнее окно (слои, свойства, эффекты, трансформации) в портрете - высота за хват, как у таймлайна.
    // Три ступени (свёрнуто / половина / развёрнуто); отпускание - к ближайшей ступени; быстрый свайп вниз закрывает окно
    // (как раньше закрывал тап мимо). Тап по холсту над окном больше не закрывает его: он выбирает объект на холсте,
    // а окно показывает выбранный слой (развязка «закрыть по тапу снаружи» и выбора на холсте).

    /** Ступени высоты окна - доля высоты области редактора. */
    const val SHEET_COLLAPSED = 0.30f
    /** 0.9.1: средняя ступень ~50% - таймлайн под листом виден; боковая панель (PANEL_FRACTION) не меняется. */
    const val SHEET_HALF = 0.50f
    const val SHEET_EXPANDED = 0.86f
    /** Скорость свайпа вниз (dp/с), с которой отпускание закрывает окно. */
    const val SHEET_FLING_CLOSE_DP_S = 1600f

    data class SheetSettle(val fraction: Float, val close: Boolean)

    /**
     * Отступ сверху нижнего окна высотой [fraction] (не ниже [MIN_PANEL_DP] на высоком экране, не выше верхней панели).
     * [bottomInsetDp] - высота таймлайна под окном: доля считается от ДОСТУПНОЙ высоты (область минус таймлайн),
     * иначе при поднятом таймлайне свёрнутое окно целиком уезжало под него (панель «застревала» под таймлайном).
     */
    fun sheetTopDp(areaH: Float, fraction: Float, bottomInsetDp: Float = 0f): Float {
        val h = if (areaH.isFinite()) max(0f, areaH) else 0f
        val inset = if (bottomInsetDp.isFinite()) max(0f, bottomInsetDp) else 0f
        val avail = max(0f, h - inset)
        val f = if (fraction.isFinite()) fraction.coerceIn(SHEET_COLLAPSED, SHEET_EXPANDED) else SHEET_HALF
        val panel = max(avail * f, kotlin.math.min(MIN_PANEL_DP, avail * SHEET_HALF))
        return (avail - panel).coerceIn(TOP_BAR_DP, max(TOP_BAR_DP, avail))
    }

    /** Протяжка хвата на [dyDp] (вниз - положительно): новая доля без ступеней (палец ведёт окно точно). */
    fun sheetDrag(fraction: Float, dyDp: Float, areaH: Float): Float {
        if (!(areaH > 0f) || !dyDp.isFinite()) return fraction
        return (fraction - dyDp / areaH).coerceIn(SHEET_COLLAPSED * 0.6f, SHEET_EXPANDED)
    }

    /** Отпускание хвата: быстрый свайп вниз или протяжка ниже свёрнутой ступени - закрыть; иначе ближайшая ступень. */
    fun sheetSettle(fraction: Float, velocityDpS: Float): SheetSettle {
        if (velocityDpS.isFinite() && velocityDpS >= SHEET_FLING_CLOSE_DP_S) return SheetSettle(SHEET_COLLAPSED, true)
        if (fraction < SHEET_COLLAPSED * 0.8f) return SheetSettle(SHEET_COLLAPSED, true)
        val steps = floatArrayOf(SHEET_COLLAPSED, SHEET_HALF, SHEET_EXPANDED)
        // быстрый свайп вверх - следующая ступень вверх
        if (velocityDpS.isFinite() && velocityDpS <= -SHEET_FLING_CLOSE_DP_S) return SheetSettle(steps.firstOrNull { it > fraction + 0.01f } ?: SHEET_EXPANDED, false)
        return SheetSettle(steps.minByOrNull { kotlin.math.abs(it - fraction) } ?: SHEET_HALF, false)
    }
}
