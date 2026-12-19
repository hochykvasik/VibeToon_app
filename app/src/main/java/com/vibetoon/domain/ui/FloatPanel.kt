package com.vibetoon.domain.ui

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 0.8.33: открепляемое плавающее окно «Слои». Окно тянут за шапку, размер меняют уголком, закрывают крестиком.
 * Отпущенное у угла экрана окно «магнитом» сворачивается в значок в этом углу; тап по значку возвращает окно на прежнее
 * место. Выделение слоёв живёт в редакторе - открепление, сворачивание и возврат его не сбрасывают. Все величины - dp.
 */
object FloatPanel {
    const val DEF_W = 260f
    const val DEF_H = 360f
    const val MIN_W = 180f
    const val MIN_H = 200f
    const val MAX_W = 520f
    const val MARGIN = 6f
    /** Дальше этого от угла (по обеим осям) - не магнит. */
    const val SNAP = 28f
    /** Значок свёрнутого окна, dp. */
    const val CHIP = 44f
    const val PREF_DETACHED = "layers_win_detached"
    const val PREF_FRAME = "layers_win_frame"

    enum class Corner { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

    data class Frame(val x: Float, val y: Float, val w: Float = DEF_W, val h: Float = DEF_H, val docked: Corner? = null)

    private fun f(v: Float, def: Float) = if (v.isFinite()) v else def

    fun initial(areaW: Float, areaH: Float, leftHanded: Boolean = false): Frame {
        val w = min(DEF_W, max(MIN_W, f(areaW, DEF_W) - 2 * MARGIN))
        val h = min(DEF_H, max(MIN_H, f(areaH, DEF_H) - 2 * MARGIN))
        val x = if (leftHanded) MARGIN else max(MARGIN, f(areaW, w) - w - MARGIN)
        return Frame(x, MARGIN + 48f, w, h).let { clamp(it, areaW, areaH) }
    }

    fun clamp(fr: Frame, areaW: Float, areaH: Float): Frame {
        val aw = max(0f, f(areaW, 0f)); val ah = max(0f, f(areaH, 0f))
        val w = f(fr.w, DEF_W).coerceIn(MIN_W, max(MIN_W, min(MAX_W, aw - 2 * MARGIN)))
        val h = f(fr.h, DEF_H).coerceIn(MIN_H, max(MIN_H, ah - 2 * MARGIN))
        val x = f(fr.x, MARGIN).coerceIn(min(MARGIN, aw - w), max(MARGIN, aw - w - MARGIN))
        val y = f(fr.y, MARGIN).coerceIn(min(MARGIN, ah - h), max(MARGIN, ah - h - MARGIN))
        return fr.copy(x = x, y = y, w = w, h = h)
    }

    fun moveBy(fr: Frame, dx: Float, dy: Float, areaW: Float, areaH: Float): Frame =
        clamp(fr.copy(x = fr.x + f(dx, 0f), y = fr.y + f(dy, 0f)), areaW, areaH)

    fun resizeBy(fr: Frame, dw: Float, dh: Float, areaW: Float, areaH: Float): Frame =
        clamp(fr.copy(w = fr.w + f(dw, 0f), h = fr.h + f(dh, 0f)), areaW, areaH)

    /** Угол, к которому прижато окно (оба края ближе [SNAP]), или null. */
    fun cornerNear(fr: Frame, areaW: Float, areaH: Float): Corner? {
        val left = fr.x <= MARGIN + SNAP
        val right = abs(f(areaW, 0f) - (fr.x + fr.w)) <= MARGIN + SNAP
        val top = fr.y <= MARGIN + SNAP
        val bottom = abs(f(areaH, 0f) - (fr.y + fr.h)) <= MARGIN + SNAP
        return when {
            top && left -> Corner.TOP_LEFT
            top && right -> Corner.TOP_RIGHT
            bottom && left -> Corner.BOTTOM_LEFT
            bottom && right -> Corner.BOTTOM_RIGHT
            else -> null
        }
    }

    /** Отпускание шапки: у угла - окно сворачивается в значок этого угла (место и размер окна помнятся). */
    fun release(fr: Frame, areaW: Float, areaH: Float): Frame {
        val c = clamp(fr, areaW, areaH)
        return c.copy(docked = cornerNear(c, areaW, areaH))
    }

    /** Тап по значку: окно возвращается на прежнее место, чуть отступив от угла (чтобы снова не свернуться). */
    fun restore(fr: Frame, areaW: Float, areaH: Float): Frame {
        val c = fr.docked ?: return clamp(fr, areaW, areaH)
        val off = SNAP + MARGIN + 2f
        val dx = if (c == Corner.TOP_LEFT || c == Corner.BOTTOM_LEFT) off else -off
        val dy = if (c == Corner.TOP_LEFT || c == Corner.TOP_RIGHT) off else -off
        val moved = clamp(fr.copy(x = fr.x + dx, y = fr.y + dy, docked = null), areaW, areaH)
        return if (cornerNear(moved, areaW, areaH) == null) moved else moved.copy(docked = null)
    }

    /** Левый верхний угол значка свёрнутого окна. */
    fun chipAt(c: Corner, areaW: Float, areaH: Float): Pair<Float, Float> {
        val r = max(MARGIN, f(areaW, 0f) - CHIP - MARGIN); val b = max(MARGIN, f(areaH, 0f) - CHIP - MARGIN)
        return when (c) {
            Corner.TOP_LEFT -> MARGIN to MARGIN
            Corner.TOP_RIGHT -> r to MARGIN
            Corner.BOTTOM_LEFT -> MARGIN to b
            Corner.BOTTOM_RIGHT -> r to b
        }
    }

    fun encode(fr: Frame): String = "v1;%.1f;%.1f;%.1f;%.1f;%s".format(java.util.Locale.ROOT, f(fr.x, 0f), f(fr.y, 0f), f(fr.w, DEF_W), f(fr.h, DEF_H), fr.docked?.name ?: "-")

    fun decode(text: String?): Frame? {
        val p = text?.split(';') ?: return null
        if (p.size != 6 || p[0] != "v1") return null
        val n = p.subList(1, 5).map { it.toFloatOrNull() ?: return null }
        if (n.any { !it.isFinite() }) return null
        return Frame(n[0], n[1], n[2], n[3], Corner.values().firstOrNull { it.name == p[5] })
    }
}
