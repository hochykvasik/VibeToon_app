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
    /** Непрозрачность заливки окна поверх размытия и без него. */
    const val GLASS_ALPHA = 0.82f
    const val SOLID_ALPHA = 1f
    /** Затемнение за окном: со стеклом слабее (размытие уже отделяет окно), без стекла - как раньше. */
    const val GLASS_DIM = 0.18f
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
}
