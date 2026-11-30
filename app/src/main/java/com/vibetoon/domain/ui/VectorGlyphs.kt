package com.vibetoon.domain.ui

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 0.3.3: векторные значки без эмодзи - геометрия отдельно от Compose (проверяется unit-тестами, рисуется
 * ImageVector-ом и Canvas-ом).
 *
 * - [onionSkin]: «Калька» - три листа стопкой, верхний с загнутым уголком, средний заштрихован (полупрозрачный
 *   соседний кадр), у нижнего - разрыв с точкой (кадр «за» текущим). Раньше у кальки была иконка «Слои», и её
 *   путали с панелью слоёв.
 * - [fxStar]: ключ эффекта на таймлайне - четырёхлучевая звезда-искра вместо ромба обычного ключа.
 */
object VectorGlyphs {
    /** Сторона области значка (как у Material Icons). */
    const val VIEWPORT = 24f

    private fun quad(x0: Float, y0: Float, cx: Float, cy: Float, x1: Float, y1: Float, n: Int = 8): FloatArray {
        val out = FloatArray((n + 1) * 2)
        for (i in 0..n) {
            val t = i.toFloat() / n
            val a = (1 - t) * (1 - t); val b = 2 * (1 - t) * t; val c = t * t
            out[i * 2] = a * x0 + b * cx + c * x1
            out[i * 2 + 1] = a * y0 + b * cy + c * y1
        }
        return out
    }

    /** Ломаные значка «Калька» (x0, y0, x1, y1, ...) в области [VIEWPORT] x [VIEWPORT]; одна точка - «точка» значка. */
    val onionSkin: List<FloatArray> = listOf(
        // верхний лист (целиком)
        floatArrayOf(0.8f, 7.3f, 14.9f, 3.0f, 23.2f, 7.3f, 9.1f, 11.5f, 0.8f, 7.3f),
        // загнутый уголок верхнего листа
        quad(6.8f, 10.4f, 9.6f, 9.6f, 10.2f, 7.4f) + quad(10.2f, 7.4f, 10.9f, 9.3f, 13.2f, 10.8f).copyOfRange(2, 18),
        // средний лист: видимая нижняя часть
        floatArrayOf(4.2f, 10.8f, 0.8f, 11.9f, 9.1f, 16.1f, 23.2f, 11.9f, 19.7f, 10.1f),
        // штриховка среднего листа (полупрозрачный соседний кадр)
        floatArrayOf(3.9f, 13.4f, 6.5f, 10.4f),
        floatArrayOf(8.0f, 15.3f, 12.0f, 10.8f),
        floatArrayOf(13.5f, 14.5f, 17.3f, 9.3f),
        floatArrayOf(18.5f, 13.2f, 20.9f, 8.3f),
        // нижний лист с разрывом и точкой
        floatArrayOf(4.2f, 15.1f, 0.8f, 16.2f, 9.1f, 20.6f, 14.4f, 19.0f),
        floatArrayOf(16.2f, 18.45f, 16.21f, 18.45f),
        floatArrayOf(17.9f, 17.9f, 23.2f, 16.2f, 19.7f, 14.4f)
    )

    /**
     * Звезда-искра ключа эффекта: замкнутый контур (x, y, ...) с центром ([cx], [cy]), внешним радиусом [r] и
     * внутренним [r] * [inner]; [rays] лучей, первый - вверх.
     */
    fun fxStar(cx: Float, cy: Float, r: Float, rays: Int = 4, inner: Float = 0.38f): FloatArray {
        val n = rays.coerceIn(3, 12)
        val rr = if (r.isFinite() && r > 0f) r else 0f
        val k = inner.coerceIn(0.1f, 0.9f)
        val out = FloatArray(n * 4)
        for (i in 0 until n * 2) {
            val a = -PI / 2 + PI * i / n
            val rad = if (i % 2 == 0) rr else rr * k
            out[i * 2] = cx + (cos(a) * rad).toFloat()
            out[i * 2 + 1] = cy + (sin(a) * rad).toFloat()
        }
        return out
    }
}
