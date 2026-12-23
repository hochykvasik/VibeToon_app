package com.vibetoon.domain.perf

/**
 * 0.8.36: профиль производительности устройства для адаптивных политик (стекло, масштаб предпросмотра при протяжке и
 * Play). Считается один раз по памяти, ядрам и площади экрана; тепловое состояние и энергосбережение - отдельно
 * ([com.vibetoon.domain.ui.GlassSurfacePolicy.Auto]), они меняются во время работы.
 *
 * Большой экран (3K-планшет) - отдельный признак, а не «слабый» профиль: мощный планшет с экраном 3К рисует за кадр в
 * 2-3 раза больше пикселей, чем телефон, - тяжёлые эффекты и размытие окон бьют по композитору сильнее.
 */
object DeviceTier {
    enum class Tier { LOW, MID, HIGH }

    /** Экран больше этой площади (px) - «большой» (3K-планшет: 3200×2136 ≈ 6,8 Мп; телефон FHD+ ≈ 2,6 Мп). */
    const val LARGE_SCREEN_PX = 3_500_000L

    /**
     * [ramMb] - общая память, [cores] - ядра, [lowRam] - ActivityManager.isLowRamDevice. LOW: lowRam или < 4 ГБ, или < 6
     * ядер; HIGH: ≥ 8 ГБ и ≥ 8 ядер; иначе MID.
     */
    fun of(ramMb: Long, cores: Int, lowRam: Boolean): Tier = when {
        lowRam || ramMb in 1 until 4_000 || cores in 1 until 6 -> Tier.LOW
        ramMb >= 7_500 && cores >= 8 -> Tier.HIGH
        else -> Tier.MID
    }

    fun largeScreen(widthPx: Int, heightPx: Int): Boolean =
        widthPx.toLong().coerceAtLeast(0) * heightPx.toLong().coerceAtLeast(0) > LARGE_SCREEN_PX
}
