package com.vibetoon.domain.ui

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * 0.8.40: чистая математика связки осей X–Y и сенсорной площадки [com.vibetoon.ui.inspector.XyPad] во вкладке
 * «Трансформация» (референс Alight Motion Move & Transform). Не дублирует состояние слоя: считает только дельты для
 * единого потока команд трансформации, ключей и Undo/Redo.
 */
object XyPadMath {
    /** Режим ограничения осей сенсорной площадки X–Y. */
    enum class AxisMode {
        /** Свободное перемещение в любую сторону. */
        FREE,
        /** Мягкое прилипание к горизонтальной или вертикальной оси перекрестия вблизи 0°/90°. */
        SNAP,
        /** Строго вдоль оси X. */
        X_ONLY,
        /** Строго вдоль оси Y. */
        Y_ONLY
    }

    /** Тангенс угла захвата оси в режиме [AxisMode.SNAP] (~12.4°). */
    const val SNAP_TAN = 0.22f

    /**
     * Сцепленное изменение X и Y в полях/ползунках: при [linked] = true сдвиг одной координаты на Δ добавляет ту же Δ
     * ко второй координате за одну команду. При [linked] = false вторая координата не меняется.
     */
    fun applyLinkedField(xOld: Float, yOld: Float, newValue: Float, editingX: Boolean, linked: Boolean): Pair<Float, Float> {
        if (!newValue.isFinite()) return xOld to yOld
        return if (editingX) {
            val d = newValue - xOld
            newValue to (if (linked) yOld + d else yOld)
        } else {
            val d = newValue - yOld
            (if (linked) xOld + d else xOld) to newValue
        }
    }

    /**
     * Применяет режим ограничения оси [mode] и сцепку [linked] к экранному сдвигу пальца ([rawDx], [rawDy]) на площадке.
     * Возвращает пару (dx, dy) и признак захвата оси: 1 - сработала ось X, 2 - сработала ось Y, 0 - свободно/диагональ.
     */
    fun constrainDelta(
        rawDx: Float,
        rawDy: Float,
        linked: Boolean,
        mode: AxisMode,
        totalDx: Float = rawDx,
        totalDy: Float = rawDy,
        snapTan: Float = SNAP_TAN
    ): Triple<Float, Float, Int> {
        val dx = if (rawDx.isFinite()) rawDx else 0f
        val dy = if (rawDy.isFinite()) rawDy else 0f
        if (dx == 0f && dy == 0f) return Triple(0f, 0f, 0)
        if (linked) {
            val d = if (abs(dx) >= abs(dy)) dx else dy
            return Triple(d, d, 0)
        }
        return when (mode) {
            AxisMode.FREE -> Triple(dx, dy, 0)
            AxisMode.X_ONLY -> Triple(dx, 0f, 1)
            AxisMode.Y_ONLY -> Triple(0f, dy, 2)
            AxisMode.SNAP -> {
                val ax = abs(if (totalDx.isFinite() && hypot(totalDx, totalDy) > 4f) totalDx else dx)
                val ay = abs(if (totalDy.isFinite() && hypot(totalDx, totalDy) > 4f) totalDy else dy)
                when {
                    ax > 1e-4f && ay <= ax * snapTan -> Triple(dx, 0f, 1)
                    ay > 1e-4f && ax <= ay * snapTan -> Triple(0f, dy, 2)
                    else -> Triple(dx, dy, 0)
                }
            }
        }
    }

    /**
     * Перевод экранного сдвига (px) в координаты холста с учётом масштаба [zoom] (> 0), поворота вида [rotationRad]
     * (радианы) и отражения холста ([flipX], [flipY]). Совпадает с обратной матрицей вида редактора.
     */
    fun screenToCanvasDelta(
        screenDx: Float,
        screenDy: Float,
        zoom: Float,
        rotationRad: Float,
        flipX: Boolean = false,
        flipY: Boolean = false
    ): Pair<Float, Float> {
        if (!screenDx.isFinite() || !screenDy.isFinite()) return 0f to 0f
        val z = zoom.takeIf { it.isFinite() && it > 1e-5f } ?: 1f
        val sx = (if (flipX) -screenDx else screenDx) / z
        val sy = (if (flipY) -screenDy else screenDy) / z
        val c = cos(-rotationRad.toDouble()).toFloat()
        val s = sin(-rotationRad.toDouble()).toFloat()
        return (sx * c - sy * s) to (sx * s + sy * c)
    }

    /** Мягкое ограничение смещения прицела внутри площадки радиусом [maxRadiusPx] (возвращается в (0, 0) при отпускании). */
    fun reticleOffset(accumX: Float, accumY: Float, maxRadiusPx: Float): Pair<Float, Float> {
        if (maxRadiusPx <= 0f || !accumX.isFinite() || !accumY.isFinite()) return 0f to 0f
        val r = hypot(accumX, accumY)
        if (r <= 1e-4f) return 0f to 0f
        // Плавная компрессия r / (1 + r / R) * R: внутри центра 1:1 за пальцем, у края не выходит за уголки рамки
        val clamped = (r / (1f + r / maxRadiusPx))
        val k = clamped / r
        return (accumX * k) to (accumY * k)
    }
}
