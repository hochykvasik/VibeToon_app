package com.vibetoon.domain.ui

/**
 * 0.8.29: масштаб и сдвиг мини-холста окна «Физика» (щипок двумя пальцами, протяжка - сдвиг, двойной тап и кнопка
 * «1:1» - сброс). Вид рисуется слоем с началом координат в левом верхнем углу: точка картинки p на экране -
 * p·zoom + pan. Масштаб - [MIN_ZOOM]..[MAX_ZOOM]; сдвиг - так, чтобы увеличенная картинка всегда закрывала окно (за
 * край не уводится пустотой). Только вид окна: не Undo, не `.tsproj`, сцена редактора не пересчитывается.
 * Чистый Kotlin, без выделений памяти.
 */
object PhysView {
    const val MIN_ZOOM = 1f
    const val MAX_ZOOM = 6f
    /** Двойной тап по неувеличенному мини-холсту - приблизить в эту точку. */
    const val TAP_ZOOM = 2.5f
    /** Масштаб больше этого - показывается кнопка «1:1». */
    const val ZOOMED = 1.01f

    fun zoom(z: Float): Float = if (!z.isFinite()) MIN_ZOOM else z.coerceIn(MIN_ZOOM, MAX_ZOOM)

    /** Сдвиг по оси длиной [size] при масштабе [z]: в пределах [size]·(1 − z)..0. */
    fun clampPan(pan: Float, z: Float, size: Float): Float {
        if (!pan.isFinite() || !size.isFinite() || size <= 0f) return 0f
        val lo = size * (1f - zoom(z))
        return if (pan < lo) lo else if (pan > 0f) 0f else pan
    }

    /** Сдвиг после смены масштаба [z0] -> [z1] с неподвижной точкой экрана [c] (центр щипка) и протяжкой [drag]. */
    fun pinch(pan: Float, c: Float, z0: Float, z1: Float, drag: Float, size: Float): Float {
        val a = zoom(z0); val b = zoom(z1)
        val p = if (c.isFinite()) c - (c - pan) * (b / a) else pan
        return clampPan(p + (if (drag.isFinite()) drag else 0f), b, size)
    }

    /** Точка картинки (0..size) под точкой экрана [screen] - для проверки «под пальцем то же место». */
    fun content(screen: Float, pan: Float, z: Float): Float = (screen - pan) / zoom(z)
}
