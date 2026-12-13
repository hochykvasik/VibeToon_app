package com.vibetoon.domain.paint

/** Пресет кисти: название для меню и все настройки (размер, форма, жёсткость, режим, зерно). Цвет не входит - берётся текущий. */
data class BrushPreset(val id: String, val title: String, val params: BrushParams)

/** Базовые кисти и ластики. Размеры - диаметр в пикселях слоя. */
object BrushPresets {
    val brushes: List<BrushPreset> = listOf(
        BrushPreset(
            "pen", "Перо",
            BrushParams(size = 10f, spacing = 0.1f, minSizePercent = 0.25f, hardness = 1f, mode = StrokeMode.CAP_OPACITY, presetId = "pen")
        ),
        BrushPreset(
            "marker", "Маркер",
            BrushParams(size = 40f, spacing = 0.2f, minSizePercent = 0.3f, hardness = 0.85f, mode = StrokeMode.CAP_OPACITY, presetId = "marker")
        ),
        BrushPreset(
            "airbrush", "Аэрограф",
            BrushParams(size = 90f, spacing = 0.1f, minSizePercent = 0.4f, flow = 0.12f, hardness = 0f, mode = StrokeMode.ACCUMULATE, presetId = "airbrush")
        ),
        BrushPreset(
            "pencil", "Карандаш",
            BrushParams(
                size = 12f, spacing = 0.12f, minSizePercent = 0.35f, flow = 0.55f, hardness = 0.7f, mode = StrokeMode.ACCUMULATE,
                grain = GrainKind.PENCIL, grainMode = GrainMode.CANVAS, rotation = DabRotation.TRAJECTORY, grainScale = 1f, grainContrast = 1f, presetId = "pencil"
            )
        ),
        BrushPreset(
            "screentone", "Скринтон мелкий",
            BrushParams(
                size = 80f, spacing = 0.2f, minSizePercent = 1f, hardness = 1f, mode = StrokeMode.CAP_OPACITY,
                grain = GrainKind.SCREENTONE, grainMode = GrainMode.CANVAS, grainScale = 1f, grainContrast = 1f, presetId = "screentone"
            )
        ),
        BrushPreset(
            "square", "Квадратный маркер",
            BrushParams(
                size = 24f, spacing = 0.25f, minSizePercent = 0.5f, hardness = 1f, mode = StrokeMode.CAP_OPACITY, shape = BrushShape.SQUARE,
                roundness = 0.4f, rotation = DabRotation.TRAJECTORY, presetId = "square"
            )
        ),
        BrushPreset(
            "ink", "Ручка (Ink)",
            BrushParams(size = 14f, spacing = 0.08f, minSizePercent = 0.05f, hardness = 1f, mode = StrokeMode.CAP_OPACITY, taperPx = 40f, presetId = "ink")
        ),
        BrushPreset(
            "dense", "Плотный маркер",
            BrushParams(size = 60f, spacing = 0.15f, minSizePercent = 1f, flow = 1f, hardness = 1f, mode = StrokeMode.CAP_OPACITY, presetId = "dense")
        ),
        BrushPreset(
            "screentone_coarse", "Скринтон крупный",
            BrushParams(
                size = 80f, spacing = 0.2f, minSizePercent = 1f, hardness = 1f, mode = StrokeMode.CAP_OPACITY,
                grain = GrainKind.SCREENTONE_COARSE, grainMode = GrainMode.CANVAS, presetId = "screentone_coarse"
            )
        ),
        BrushPreset(
            "pixel", "Пиксельная",
            BrushParams(size = 4f, spacing = 0.5f, minSizePercent = 1f, hardness = 1f, mode = StrokeMode.CAP_OPACITY, shape = BrushShape.SQUARE, pixelSnap = true, presetId = "pixel")
        ),
        BrushPreset(
            "soft_edge", "Градиентная",
            BrushParams(size = 50f, spacing = 0.1f, minSizePercent = 0.3f, hardness = 0.25f, curve = 1, mode = StrokeMode.CAP_OPACITY, presetId = "soft_edge")
        ),
        BrushPreset(
            "hline", "Штриховка ═",
            BrushParams(
                size = 70f, spacing = 0.2f, minSizePercent = 1f, hardness = 1f, mode = StrokeMode.CAP_OPACITY,
                grain = GrainKind.HLINES, grainMode = GrainMode.MOVING, rotation = DabRotation.TRAJECTORY, presetId = "hline"
            )
        ),
        BrushPreset(
            "vline", "Штриховка ║",
            BrushParams(
                size = 70f, spacing = 0.2f, minSizePercent = 1f, hardness = 1f, mode = StrokeMode.CAP_OPACITY,
                grain = GrainKind.VLINES, grainMode = GrainMode.MOVING, rotation = DabRotation.TRAJECTORY, presetId = "vline"
            )
        )
    )

    /**
     * 0.8.17: 11 новых кистей. Все собраны из параметров движка (тип, зерно, разброс, концы, режим смешивания), поэтому
     * работают в конструкторе кистей, в .vtbrush/QR и в превью как обычные. «Обводка» - свой тип штампа (BrushType.OUTLINE):
     * внутри цвет кисти, снаружи кайма темнее; круг одним штрихом остаётся одним контуром без завитков.
     */
    val added0817: List<BrushPreset> = listOf(
        BrushPreset("outline", "Обводка", BrushParams(size = 28f, spacing = 0.06f, minSizePercent = 0.45f, hardness = 1f, mode = StrokeMode.CAP_OPACITY,
            presetId = "outline", ext = BrushExtras(type = BrushType.OUTLINE))),
        BrushPreset("watercolor", "Акварель", BrushParams(size = 70f, spacing = 0.08f, minSizePercent = 0.5f, flow = 0.3f, opacity = 0.85f, hardness = 0.35f,
            mode = StrokeMode.ACCUMULATE, grain = GrainKind.PAPER, grainMode = GrainMode.CANVAS, grainScale = 1.3f, grainContrast = 1.4f, presetId = "watercolor",
            ext = BrushExtras(type = BrushType.WATERCOLOR, jitterSize = 0.12f, jitterOpacity = 0.25f))),
        BrushPreset("dry_marker", "Сухой маркер", BrushParams(size = 30f, spacing = 0.1f, minSizePercent = 0.8f, flow = 0.9f, hardness = 1f, mode = StrokeMode.CAP_OPACITY,
            shape = BrushShape.SQUARE, roundness = 0.35f, rotation = DabRotation.TRAJECTORY, grain = GrainKind.PENCIL, grainMode = GrainMode.CANVAS,
            grainScale = 1.5f, grainContrast = 1.8f, presetId = "dry_marker")),
        BrushPreset("gpen", "G-перо", BrushParams(size = 12f, spacing = 0.05f, minSizePercent = 0.02f, hardness = 1f, mode = StrokeMode.CAP_OPACITY, taperPx = 24f,
            presetId = "gpen", ext = BrushExtras(startThickness = 0.1f, startLengthPx = 30f, endThickness = 0.05f, endLengthPx = 60f, pressureGamma = 1.3f))),
        BrushPreset("chalk", "Мел", BrushParams(size = 32f, spacing = 0.12f, minSizePercent = 0.6f, flow = 0.9f, hardness = 0.8f, mode = StrokeMode.CAP_OPACITY,
            rotation = DabRotation.RANDOM, grain = GrainKind.PAPER, grainMode = GrainMode.CANVAS, grainScale = 1.6f, grainContrast = 2.6f, presetId = "chalk")),
        BrushPreset("gouache", "Гуашь", BrushParams(size = 46f, spacing = 0.07f, minSizePercent = 0.7f, flow = 0.95f, opacity = 0.95f, hardness = 0.75f,
            mode = StrokeMode.CAP_OPACITY, roundness = 0.8f, rotation = DabRotation.TRAJECTORY, grain = GrainKind.PAPER, grainMode = GrainMode.CANVAS,
            grainScale = 1.2f, grainContrast = 0.7f, presetId = "gouache")),
        BrushPreset("charcoal", "Уголь", BrushParams(size = 24f, spacing = 0.1f, minSizePercent = 0.4f, flow = 0.55f, hardness = 0.5f, mode = StrokeMode.ACCUMULATE,
            rotation = DabRotation.RANDOM, grain = GrainKind.PENCIL, grainMode = GrainMode.CANVAS, grainScale = 1.7f, grainContrast = 1.9f, presetId = "charcoal",
            ext = BrushExtras(jitterSize = 0.15f))),
        BrushPreset("splatter", "Брызги", BrushParams(size = 60f, spacing = 0.6f, minSizePercent = 0.3f, hardness = 0.9f, mode = StrokeMode.CAP_OPACITY, presetId = "splatter",
            ext = BrushExtras(jitterVertical = 1.5f, jitterSize = 0.8f, jitterSpacing = 0.6f, jitterOpacity = 0.3f))),
        BrushPreset("crosshatch", "Перекрёстная штриховка", BrushParams(size = 70f, spacing = 0.2f, minSizePercent = 1f, hardness = 1f, mode = StrokeMode.CAP_OPACITY,
            grain = GrainKind.CROSSHATCH, grainMode = GrainMode.CANVAS, presetId = "crosshatch")),
        BrushPreset("soft_glow", "Мягкое свечение", BrushParams(size = 90f, spacing = 0.1f, minSizePercent = 0.5f, flow = 0.22f, opacity = 0.85f, hardness = 0f,
            mode = StrokeMode.ACCUMULATE, presetId = "soft_glow", ext = BrushExtras(blend = BrushBlend.ADD))),
        BrushPreset("ribbon", "Лента", BrushParams(size = 32f, spacing = 0.03f, minSizePercent = 0.6f, hardness = 1f, mode = StrokeMode.CAP_OPACITY,
            roundness = 0.15f, presetId = "ribbon", ext = BrushExtras(initialAngleDeg = 45f)))
    )

    /** Три ластика: жёсткий круглый, мягкий, прямоугольный. */
    val erasers: List<BrushPreset> = listOf(
        BrushPreset("e_hard", "Жёсткий ластик", BrushParams(size = 40f, spacing = 0.15f, minSizePercent = 0.5f, hardness = 1f, mode = StrokeMode.ERASE, presetId = "e_hard")),
        BrushPreset("e_soft", "Мягкий ластик", BrushParams(size = 80f, spacing = 0.12f, minSizePercent = 0.5f, hardness = 0.1f, mode = StrokeMode.ERASE, presetId = "e_soft")),
        BrushPreset("e_square", "Квадратный ластик", BrushParams(size = 40f, spacing = 0.2f, minSizePercent = 0.5f, hardness = 1f, mode = StrokeMode.ERASE, shape = BrushShape.SQUARE, presetId = "e_square"))
    )

    /** Все встроенные кисти (без ластиков): базовые и 0.8.17. */
    fun allBrushes(): List<BrushPreset> = brushes + added0817
    fun all(): List<BrushPreset> = brushes + added0817 + erasers
    fun byId(id: String): BrushPreset? = all().firstOrNull { it.id == id }

    /**
     * S-образный мазок для превью: точки вдоль кривой с имитацией давления (в начале 0.05, в середине 1.0).
     * 0.3.3: кисть масштабируется целиком (размер, пределы толщины, сужения) - см. [BrushPreviewPlan].
     */
    fun previewDabs(p: BrushParams, w: Int, h: Int): FloatArray = BrushPreviewPlan.dabs(p, w, h)
}
