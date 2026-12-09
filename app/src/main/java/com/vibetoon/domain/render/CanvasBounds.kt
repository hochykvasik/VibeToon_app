package com.vibetoon.domain.render

/**
 * 0.6.2: границы рабочей области (кадра анимации) на экране во время вставки и подгонки картинки, фона или фрагмента.
 * В редакторе содержимое за кадром видно на сером «монтажном столе» (экспорт обрезан кадром), и большая картинка
 * закрывала собой край кадра - было не понять, что попадёт в анимацию. Пока видна рамка трансформации, поверх
 * рисуется контур кадра, а всё за ним слегка затемняется. Чистая геометрия, без Compose.
 */
object CanvasBounds {
    /** Затемнение за кадром (альфа чёрного): содержимое видно, но ясно, что оно вне анимации. */
    const val DIM_ALPHA = 0.35f

    /**
     * Четыре угла кадра на экране по часовой (левый верхний, правый верхний, правый нижний, левый нижний): 8 чисел.
     * Учитывает зум, сдвиг, поворот и отражение вида. null - вид или кадр ещё не известны.
     */
    fun screenQuad(camera: Camera, viewW: Float, viewH: Float, canvasW: Int, canvasH: Int): FloatArray? {
        if (!(viewW > 0f) || !(viewH > 0f) || canvasW <= 0 || canvasH <= 0) return null
        val cw = canvasW.toFloat(); val ch = canvasH.toFloat()
        val pts = arrayOf(0f to 0f, cw to 0f, cw to ch, 0f to ch)
        val out = FloatArray(8)
        for ((i, p) in pts.withIndex()) {
            val (sx, sy) = camera.toScreen(p.first, p.second, viewW, viewH, canvasW, canvasH)
            if (!sx.isFinite() || !sy.isFinite()) return null
            out[i * 2] = sx; out[i * 2 + 1] = sy
        }
        return out
    }

    /**
     * Показывать границы кадра: идёт подгонка - видна рамка трансформации слоя ([layerFrame]), выделения
     * ([selectionFrame]) или вставленной картинки ([placing]); во время воспроизведения - нет.
     */
    fun shown(layerFrame: Boolean, selectionFrame: Boolean, placing: Boolean, playing: Boolean): Boolean =
        !playing && (layerFrame || selectionFrame || placing)

    /**
     * 0.8.4: постоянные границы кадра (как рамка камеры в ToonSquid): настройка «Границы кадра» (vt_app, [PREF],
     * по умолчанию вкл.) - кадр обведён и всё за ним затемнено всегда, а не только при подгонке. Кадр - то, что попадёт в
     * экспорт: слой «Камера» двигает сцену внутри этого кадра (SceneBuilder.cameraView), поэтому рамка совпадает с
     * рендером и экспортом при любом зуме, сдвиге, повороте и отражении вида и любой ориентации экрана.
     */
    const val PREF = "canvas_frame_bounds"

    /** Рисовать постоянную рамку: настройка вкл. и вид известен; при подгонке её рисует рамка трансформации (без двойного затемнения). */
    fun persistentShown(setting: Boolean, fittingNow: Boolean): Boolean = setting && !fittingNow

    /** Затемнение за кадром у постоянной рамки: чуть сильнее при камере в проекте (видно, что вне кадра камеры). */
    fun persistentDim(hasCamera: Boolean): Float = if (hasCamera) 0.5f else DIM_ALPHA

    /** Рамка [frame] (8 чисел: 4 угла) хотя бы одним углом вне кадра [quad] - содержимое выходит за кадр. */
    fun exceeds(frame: FloatArray, quad: FloatArray): Boolean {
        if (frame.size < 8 || quad.size < 8) return false
        for (i in 0 until 4) if (!inside(quad, frame[i * 2], frame[i * 2 + 1])) return true
        return false
    }

    /** Точка внутри выпуклого четырёхугольника [q] (любой обход, допуск 0.5 px). */
    fun inside(q: FloatArray, x: Float, y: Float): Boolean {
        var sign = 0
        for (i in 0 until 4) {
            val ax = q[i * 2]; val ay = q[i * 2 + 1]
            val bx = q[(i + 1) % 4 * 2]; val by = q[(i + 1) % 4 * 2 + 1]
            val cross = (bx - ax) * (y - ay) - (by - ay) * (x - ax)
            val len = kotlin.math.hypot(bx - ax, by - ay).coerceAtLeast(1e-6f)
            val d = cross / len
            if (kotlin.math.abs(d) <= 0.5f) continue
            val s = if (d > 0) 1 else -1
            if (sign == 0) sign = s else if (s != sign) return false
        }
        return true
    }
}
