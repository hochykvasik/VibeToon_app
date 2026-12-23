package com.vibetoon.domain.ui

/**
 * 0.8.33: круглая кнопка «Сбросить трансформацию» (кружок с крестиком) у низа холста. Раньше сброс был только в конце
 * прокручиваемой строки инструментов таймлайна - его было не найти. Открыта рамка трансформации выделения с правками -
 * кнопка возвращает рамку в исходное положение (фрагмент на месте, рамка открыта); иначе - сброс трансформации
 * выделенного слоя (как прежняя кнопка).
 */
object QuickReset {
    enum class Target { NONE, SELECTION_BOX, LAYER }

    fun target(selBoxOpen: Boolean, selBoxIdentity: Boolean, layerSelected: Boolean, playing: Boolean, fullscreen: Boolean): Target = when {
        playing || fullscreen -> Target.NONE
        selBoxOpen && !selBoxIdentity -> Target.SELECTION_BOX
        selBoxOpen -> Target.NONE
        layerSelected -> Target.LAYER
        else -> Target.NONE
    }

    /**
     * 0.8.35: «лишний плавающий крестик» - это эта кнопка: с 0.8.33 она висела у низа холста при ЛЮБОМ выделенном слое,
     * даже когда сбрасывать нечего (трансформация не менялась), и рисовалась значком «×» - её принимали за «закрыть» или
     * «снять выделение». Теперь кнопка видна, только когда есть что сбросить: рамка выделения сдвинута/повёрнута или
     * трансформация выделенного слоя на этом кадре не исходная ([layerChanged]); значок - «сброс» (стрелка), не крестик.
     */
    fun target(selBoxOpen: Boolean, selBoxIdentity: Boolean, layerSelected: Boolean, layerChanged: Boolean, playing: Boolean, fullscreen: Boolean): Target =
        when (val t = target(selBoxOpen, selBoxIdentity, layerSelected, playing, fullscreen)) {
            Target.LAYER -> if (layerChanged) Target.LAYER else Target.NONE
            else -> t
        }

    /** Допуск «исходной» трансформации: сдвиг (px холста), масштаб и непрозрачность (%), поворот (градусы). */
    const val EPS_MOVE = 0.01f
    const val EPS_PCT = 0.01f
    const val EPS_DEG = 0.01f

    /** Трансформация слоя отличается от исходной: сдвиг [dx], [dy], масштаб [sxPct], [syPct], поворот [rotDeg], непрозрачность [opPct]. */
    fun layerChanged(dx: Float, dy: Float, sxPct: Float, syPct: Float, rotDeg: Float, opPct: Float): Boolean {
        fun off(v: Float, base: Float, eps: Float) = !v.isFinite() || kotlin.math.abs(v - base) > eps
        return off(dx, 0f, EPS_MOVE) || off(dy, 0f, EPS_MOVE) || off(sxPct, 100f, EPS_PCT) || off(syPct, 100f, EPS_PCT) ||
            off(rotDeg, 0f, EPS_DEG) || off(opPct, 100f, EPS_PCT)
    }

    /** Размер кнопки и отступ от низа области холста, dp (над строкой состояния). */
    const val SIZE_DP = 40f
    const val BOTTOM_DP = 36f
}
