package com.vibetoon.domain.ui

import kotlin.math.abs

/**
 * 0.8.33: ползунки «батарейкой» для размера и непрозрачности кисти: заливка по значению, оттенок заливки меняется с
 * значением, цвет подписи подбирается по яркости заливки (контраст). Только вид: значения, шаги и пределы ползунков те же.
 */
object BatterySlider {
    enum class Kind { SIZE, OPACITY }

    /** Оттенок заливки (градусы HSV) при доле [t] 0..1: размер - от бирюзового к оранжевому, непрозрачность - от голубого к синему. */
    fun hue(kind: Kind, t: Float): Float {
        val k = if (t.isFinite()) t.coerceIn(0f, 1f) else 0f
        return when (kind) {
            Kind.SIZE -> 175f + (25f - 175f) * k
            Kind.OPACITY -> 200f + (235f - 200f) * k
        }
    }

    /** Насыщенность и яркость заливки (HSV): ярче к большим значениям, но не кислотно. */
    fun saturation(t: Float): Float = 0.45f + 0.35f * (if (t.isFinite()) t.coerceIn(0f, 1f) else 0f)
    fun value(t: Float): Float = 0.95f - 0.25f * (if (t.isFinite()) t.coerceIn(0f, 1f) else 0f)

    /** ARGB заливки по HSV. */
    fun fillArgb(kind: Kind, t: Float): Int = hsv(hue(kind, t), saturation(t), value(t))

    /** Относительная яркость sRGB (WCAG) цвета [argb]. */
    fun luminance(argb: Int): Float {
        fun ch(c: Int): Float { val v = c / 255f; return if (v <= 0.03928f) v / 12.92f else Math.pow(((v + 0.055f) / 1.055f).toDouble(), 2.4).toFloat() }
        return 0.2126f * ch((argb shr 16) and 0xFF) + 0.7152f * ch((argb shr 8) and 0xFF) + 0.0722f * ch(argb and 0xFF)
    }

    /** Подпись на заливке: тёмная или светлая - у какой контраст выше. */
    fun textOn(argb: Int): Int {
        val l = luminance(argb)
        // 0.8.35: контраст тёмной подписи - с её настоящей яркостью (#111111), а не с чёрным: на средних акцентах темы
        // выбиралась тёмная подпись там, где белая контрастнее
        val dark = (l + 0.05f) / (luminance(0xFF111111.toInt()) + 0.05f)
        val light = (1f + 0.05f) / (l + 0.05f)
        return if (dark >= light) 0xFF111111.toInt() else 0xFFFFFFFF.toInt()
    }

    // ---- 0.8.35: заливка - цвет акцента интерфейса, выбранный пользователем («Внешний вид» -> акцент), без своих оттенков.
    // В 0.8.33-0.8.34 заливка шла по своей шкале оттенков (бирюзовый -> оранжевый, голубой -> синий) и не совпадала с
    // темой. Значение показывает только плотность заливки; подпись остаётся контрастной (см. тест контраста).

    /** Непрозрачность акцента в поле-«батарейке» строки кисти (подпись onSurface поверх заливки) при доле [t]. */
    const val ACCENT_ALPHA_MIN = 0.28f
    const val ACCENT_ALPHA_MAX = 0.45f
    fun accentAlpha(t: Float): Float = ACCENT_ALPHA_MIN + (ACCENT_ALPHA_MAX - ACCENT_ALPHA_MIN) * (if (t.isFinite()) t.coerceIn(0f, 1f) else 0f)

    /** Заливка ползунка-«батарейки» (окно «Рисование без панелей»): акцент [accent] поверх дорожки [track], плотнее к большим значениям. */
    fun accentFill(accent: Int, track: Int, t: Float): Int =
        Glass.composite(accent, 0.55f + 0.4f * (if (t.isFinite()) t.coerceIn(0f, 1f) else 0f), track)

    /** Доля заливки по значению [v] в пределах [min]..[max]. */
    fun fraction(v: Float, min: Float, max: Float): Float {
        val span = max - min
        if (!v.isFinite() || !span.isFinite() || abs(span) < 1e-6f) return 0f
        return ((v - min) / span).coerceIn(0f, 1f)
    }

    fun hsv(h: Float, s: Float, v: Float): Int {
        val hh = ((h % 360f) + 360f) % 360f / 60f
        val c = v * s
        val x = c * (1f - abs(hh % 2f - 1f))
        val m = v - c
        val (r, g, b) = when (hh.toInt()) {
            0 -> Triple(c, x, 0f); 1 -> Triple(x, c, 0f); 2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c); 4 -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
        }
        fun b8(f: Float) = ((f + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (b8(r) shl 16) or (b8(g) shl 8) or b8(b)
    }
}
