package com.vibetoon.domain.render

import kotlin.math.min

/**
 * 0.8.40: политика сохранения исходного разрешения при создании и отрисовке символов (растр, PNG, PSD, вектор, видео,
 * мазки кистей). Разделяет облегчённый LOD предпросмотра ([draft] / [lowRam]) и полное качество исходника: при создании
 * символа размеры и файлы участников никогда не ужимаются необратимо, а на способных GPU буфер формы вмещает до 4K RGBA8
 * (64 МБ) вместо прежнего жёсткого потолка 12 МБ (~1773×1773 px, сжимавшего полноэкранные и деформируемые сеткой символы).
 */
object SymbolResolution {
    const val DRAFT_MAX_BYTES: Long = 12L * 1024L * 1024L
    const val MID_MAX_BYTES: Long = 24L * 1024L * 1024L
    const val HIGH_MAX_BYTES: Long = 64L * 1024L * 1024L

    /** Предел байт одного снимка формы после обрезки: сжатие только для чернового LOD / малой памяти. */
    fun formMaxBytes(maxTextureSize: Int, lowRam: Boolean, draft: Boolean = false): Long = when {
        draft || lowRam -> DRAFT_MAX_BYTES
        maxTextureSize >= ImageTextureSide.HIGH -> HIGH_MAX_BYTES
        else -> MID_MAX_BYTES
    }

    /** Предел стороны текстуры участника внутри символа (4096 на обычных устройствах с GPU >= 4K, 2048 при lowRam). */
    fun memberTextureSide(maxTextureSize: Int, lowRam: Boolean, canvasW: Int, canvasH: Int): Int {
        val base = ImageTextureSide.forImage(maxTextureSize, lowRam, canvasW, canvasH)
        if (lowRam) return base
        val cap = if (maxTextureSize >= ImageTextureSide.HIGH) ImageTextureSide.HIGH else base
        return maxOf(base, cap)
    }

    /**
     * Размер кадра внеэкранного снимка символа [canvasW]×[canvasH] с учётом наибольшей исходной стороны участников
     * [maxMemberSide] (PNG 4K, PSD, вектор, мазки кисти). В черновом режиме Play ([draft] = true) возвращается лёгкий
     * LOD [PlaybackProxy.formDims].
     */
    fun captureDims(
        canvasW: Int,
        canvasH: Int,
        maxMemberSide: Int = 0,
        maxTextureSize: Int = 8192,
        lowRam: Boolean = false,
        draft: Boolean = false,
        playFormFactor: Float = 1f
    ): Pair<Int, Int> {
        val cw = canvasW.coerceAtLeast(1)
        val ch = canvasH.coerceAtLeast(1)
        if (draft) return PlaybackProxy.formDims(cw, ch, playFormFactor)
        val longCanvas = maxOf(cw, ch).toFloat()
        val gpuCap = (if (maxTextureSize > 0) min(maxTextureSize, 8192) else 8192).coerceAtLeast(1024)
        val wantedScale = if (!lowRam && maxMemberSide > 0) {
            val memberCap = min(maxMemberSide, ImageTextureSide.HIGH).toFloat() / longCanvas
            maxOf(2f, memberCap)
        } else 2f
        val k = min(wantedScale, gpuCap.toFloat() / longCanvas)
        return maxOf(1, (cw * k).toInt()) to maxOf(1, (ch * k).toInt())
    }
}
