package com.vibetoon.domain.ui

/**
 * 0.8.33: «матовое стекло» за всплывающими окнами. На Android 12+ (API 31) окно диалога размывает то, что под ним
 * (размытие делает система при компоновке окон - холст и панели не пересчитываются на каждый штрих пера), и само окно
 * получает полупрозрачную заливку темы. Текст и значки лежат в самом окне - поверх размытия, резкие. Ниже Android 12
 * или при выключенном системой размытии (энергосбережение, настройка «Размытие окон») - прежнее затемнение и плотная
 * заливка. Рамки у краёв холста, Warp и Liquify не затрагиваются: это не окна-диалоги.
 */
object Glass {
    const val MIN_API = 31
    /** Радиус размытия за окном, px экрана: по умолчанию и пределы ползунка. */
    const val DEF_RADIUS = 48
    const val MIN_RADIUS = 8
    const val MAX_RADIUS = 120
    /**
     * Непрозрачность заливки окна поверх размытия и без него. 0.8.35: 0.82 -> 0.92 - стекло плотнее и спокойнее (живой
     * холст и панели под окном меньше «мерцают» сквозь заливку), текст читается на любом фоне (см. [worstContrast]).
     */
    const val GLASS_ALPHA = 0.92f
    const val SOLID_ALPHA = 1f
    /** Затемнение за окном: со стеклом слабее (размытие уже отделяет окно), без стекла - как раньше. 0.8.35: 0.18 -> 0.28. */
    const val GLASS_DIM = 0.28f
    const val SOLID_DIM = 0.32f
    const val PREF_ON = "glass_on"
    const val PREF_RADIUS = "glass_radius"

    data class Spec(val blurRadius: Int, val fillAlpha: Float, val dim: Float) {
        val blurred: Boolean get() = blurRadius > 0
    }

    /** Что делать окну: включено ли стекло ([on]), версия Android и разрешает ли система размытие окон. */
    fun spec(on: Boolean, sdk: Int, crossWindowBlur: Boolean, radius: Int = DEF_RADIUS): Spec =
        if (on && sdk >= MIN_API && crossWindowBlur) Spec(radius.coerceIn(MIN_RADIUS, MAX_RADIUS), GLASS_ALPHA, GLASS_DIM)
        else Spec(0, SOLID_ALPHA, SOLID_DIM)

    /** Параметры окна менять только при изменении (без записи атрибутов окна на каждой перекомпоновке). */
    fun needsApply(appliedRadius: Int, appliedDim: Float, s: Spec): Boolean = appliedRadius != s.blurRadius || appliedDim != s.dim

    // ---- 0.8.35: контраст текста на стекле
    //
    // Причина чёрного текста на тёмном стекле (0.8.33-0.8.34): заливка окна - colorScheme.surface.copy(alpha). Material 3
    // Surface подбирает цвет содержимого через contentColorFor(color): для цвета, которого НЕТ в схеме (surface с другой
    // альфой - уже другой цвет), он возвращает LocalContentColor снаружи. Корень приложения - Box без Surface, значение по
    // умолчанию LocalContentColor - Color.Black. Итог: Text и значки без явного цвета в «Настройках», «Графике» («Узел»,
    // ключи) и других окнах на AdaptiveDialog в тёмной теме - чёрные на тёмном стекле. До 0.8.33 заливка была ровно
    // surface, и contentColorFor отдавал onSurface. Исправление: окно задаёт contentColor = onSurface явно, корень
    // приложения задаёт LocalContentColor = onBackground (страховка для остальных окон).
    //
    // Размытие окна (API 31+, FLAG_BLUR_BEHIND) делает система при компоновке ОКОН: оно касается только всплывающих окон
    // интерфейса. Рендер холста и экспорт (MP4/MOV/GIF/PNG) идут через GL-рендерер и не знают о стекле: альфа, маски и
    // состояние слоёв в файле те же при любом значении настройки (проверяется тестом: render/ и экспорт не читают Glass).

    /** Наименьший контраст основного текста (WCAG AA) и подписей/выключенных элементов. */
    const val MIN_TEXT_CONTRAST = 4.5f
    const val MIN_HINT_CONTRAST = 3f
    /** Доля непрозрачности текста выключенного элемента (Material 3: 0.38) и подписей (onSurfaceVariant - без альфы). */
    const val DISABLED_ALPHA = 0.38f

    /** Цвет [fg] с непрозрачностью [alpha] поверх непрозрачного [bg] (sRGB, как компонует окно). */
    fun composite(fg: Int, alpha: Float, bg: Int): Int {
        val a = if (alpha.isFinite()) alpha.coerceIn(0f, 1f) else 1f
        fun ch(sh: Int): Int { val f = (fg shr sh) and 0xFF; val b = (bg shr sh) and 0xFF; return Math.round(f * a + b * (1f - a)).coerceIn(0, 255) }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** Относительная яркость sRGB (WCAG 2.x). */
    fun luminance(argb: Int): Float {
        fun ch(c: Int): Double { val v = c / 255.0; return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4) }
        return (0.2126 * ch((argb shr 16) and 0xFF) + 0.7152 * ch((argb shr 8) and 0xFF) + 0.0722 * ch(argb and 0xFF)).toFloat()
    }

    /** Контраст двух непрозрачных цветов (1..21). */
    fun contrast(a: Int, b: Int): Float {
        val la = luminance(a); val lb = luminance(b)
        return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
    }

    /**
     * Худший контраст текста [text] (с непрозрачностью [textAlpha]) на заливке окна [fill] с непрозрачностью [fillAlpha]:
     * под стеклом может оказаться что угодно - считаются оба крайних фона (чёрный и белый холст).
     */
    fun worstContrast(text: Int, fill: Int, fillAlpha: Float, textAlpha: Float = 1f): Float {
        var worst = Float.MAX_VALUE
        for (back in intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt())) {
            val bg = composite(fill, fillAlpha, back)
            worst = minOf(worst, contrast(composite(text, textAlpha, bg), bg))
        }
        return worst
    }
}
