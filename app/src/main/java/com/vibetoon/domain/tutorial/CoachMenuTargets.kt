package com.vibetoon.domain.tutorial

/**
 * Спринт 57: цели подсказок внутри меню «Действия». Меню - отдельный Popup со своими координатами, поэтому такие цели
 * подсвечиваются в самом пункте меню (а не рамкой CoachOverlay), а редактор сам открывает меню на этом шаге и
 * закрывает его, когда урок ушёл на другой шаг.
 */
object CoachMenuTargets {
    /** Пункты меню «Действия», на которые умеют указывать уроки (подписи - как в интерфейсе). */
    val ACTIONS_MENU: List<String> = listOf("Тестовый PSD", "Окно референса…")

    fun inActionsMenu(target: String?): Boolean = target != null && target in ACTIONS_MENU

    /**
     * 0.3.2: цели внутри Popup меню кистей (урок «Своя кисть»): «⋮» и пункт «Конструктор кистей…». У Popup своё окно -
     * рамка рисуется в самом элементе (coachTarget), видимость - по факту показа элемента.
     */
    val BRUSH_POPUP: Set<String> = setOf("brush:more", "brush:studio")

    /**
     * 0.3.4: пункты симметрии в выпадающем меню «Направляющие» панели кисти (урок «Рисование»): вертикальная ось,
     * горизонтальная, обе, радиальная. Меню - тоже Popup: рамка в самом пункте, меню урок открывает сам.
     */
    val GUIDES_POPUP: List<String> = listOf("guides:sym:v", "guides:sym:h", "guides:sym:both", "guides:sym:radial")

    val POPUP: Set<String> = BRUSH_POPUP + GUIDES_POPUP

    /** Элементы панели кисти, на которые указывает урок «Рисование» (панель видна только при включённой кисти/ластике). */
    val PAINT_ROW: List<String> = listOf("paint:row", "paint:guides", "paint:guideedit", "paint:symlock", "paint:symangle", "paint:rays", "paint:mirror", "paint:guidesreset")

    /** Цели, которые видны только при включённой симметрии (урок включает вертикальную ось, если симметрия выключена). */
    val NEEDS_SYMMETRY: Set<String> = setOf("paint:guideedit", "paint:symlock", "paint:symangle", "paint:mirror", "paint:guidesreset")

    fun inPopup(target: String?): Boolean = target != null && target in POPUP

    /** Нужно ли уроку открыть меню кистей на этом шаге (цели шага - внутри него). */
    fun needsBrushMenu(targets: List<String>?): Boolean = targets?.any { it in BRUSH_POPUP } == true

    /** 0.3.4: нужно ли раскрыть меню «Направляющие» (шаг указывает на пункт симметрии). */
    fun needsGuidesMenu(targets: List<String>?): Boolean = targets?.any { it in GUIDES_POPUP } == true

    /** 0.3.4: нужна ли на шаге панель кисти (урок включает кисть, если не включён ни один инструмент рисования). */
    fun needsPaintRow(targets: List<String>?): Boolean = targets?.any { it in PAINT_ROW || it in GUIDES_POPUP || it == "brush:menu" } == true

    /**
     * 0.3.4: какую симметрию урок включает на шаге, чтобы названные элементы появились на панели: «Лучи» - радиальную,
     * замок / поворот / зеркалирование / сброс - вертикальную ось, если симметрия выключена. null - не трогать.
     * [current] - имя текущей симметрии (`DrawingGuides.Symmetry.name`).
     */
    fun symmetryFor(targets: List<String>?, current: String): String? = when {
        targets == null -> null
        "paint:rays" in targets -> if (current == "RADIAL") null else "RADIAL"
        targets.any { it in NEEDS_SYMMETRY } -> if (current == "OFF") "VERTICAL" else null
        else -> null
    }

    /** Нужно ли раскрыть подменю «⋮» меню кистей (шаг указывает на пункт «Конструктор кистей…»). */
    fun needsBrushMore(targets: List<String>?): Boolean = targets?.contains("brush:studio") == true

    /** Что сделать с меню при смене шага: true - открыть, false - закрыть (меню открыл урок), null - не трогать. */
    fun menuAction(target: String?, openedByCoach: Boolean): Boolean? = when {
        inActionsMenu(target) -> true
        openedByCoach -> false
        else -> null
    }

    /**
     * 0.4.0: цели урока «Рисование» в режиме чистого холста. [CLEAN_VIEW] видны в полном экране (круглые кнопки в правом
     * верхнем углу), [CLEAN_DRAW] - только когда включено рисование поверх холста (нижняя панель и верхние кнопки).
     * Урок сам включает нужный режим на шаге и возвращает обычный вид, когда ушёл на другой шаг.
     */
    val CLEAN_VIEW: Set<String> = setOf("clean:draw", "clean:fullexit")
    val CLEAN_DRAW: Set<String> = setOf(
        "clean:bar", "clean:tools", "clean:brush", "clean:color", "clean:collapse", "clean:layers", "clean:exit",
        "clean:top", "clean:undo", "clean:ruler", "clean:sliders",
        // 0.4.1: ползунок непрозрачности в одной строке с панелью (телефон, альбомная) и кнопка «Слой для рисования»
        "clean:sliders:opacity", "clean:addlayer",
        // 0.4.2: свойства слоя (режим наложения, Alpha Lock, Clip), окно «Кисти», «Кисть ↔ Ластик», градиент, «⋯»
        "clean:blend", "clean:alphalock", "clean:clip", "clean:picker", "clean:picker:size", "clean:picker:reset",
        "clean:swap", "clean:gradient", "clean:more"
    )

    /**
     * 0.4.2: какую панель режима рисования урок открывает сам на шаге: окно «Кисти» (его ползунки и «Сброс»),
     * «Слои» (кнопка добавления, режим наложения, Alpha Lock, Clip) или «Инструменты» (градиент); null - не трогать.
     * Панель, открытую уроком, он же закрывает, когда шаг сменился.
     */
    enum class CleanPanel { TOOLS, BRUSH, LAYERS }
    val CLEAN_LAYER_ITEMS: Set<String> = setOf("clean:addlayer", "clean:blend", "clean:alphalock", "clean:clip")
    fun cleanPanelFor(targets: List<String>?): CleanPanel? = when {
        targets == null -> null
        targets.any { it.startsWith("clean:picker") } -> CleanPanel.BRUSH
        targets.any { it in CLEAN_LAYER_ITEMS } -> CleanPanel.LAYERS
        targets.any { it == "clean:gradient" } -> CleanPanel.TOOLS
        else -> null
    }

    /** Режим чистого холста на шаге: [CleanMode.DRAW], [CleanMode.VIEW] или null - шаг не о нём. */
    enum class CleanMode { VIEW, DRAW }
    fun cleanModeFor(targets: List<String>?): CleanMode? = when {
        targets == null -> null
        targets.any { it in CLEAN_DRAW } -> CleanMode.DRAW
        targets.any { it in CLEAN_VIEW } -> CleanMode.VIEW
        else -> null
    }

    /**
     * Что сделать редактору при смене шага: (полный экран, рисование поверх холста) или null - не трогать.
     * [openedByCoach] - режим включил урок: на шаге не о чистом холсте он возвращает обычный вид.
     * На шаге VIEW рисование не выключается (пользователь мог включить его сам кнопкой кисти).
     */
    fun cleanAction(targets: List<String>?, openedByCoach: Boolean, drawing: Boolean): Pair<Boolean, Boolean>? = when (cleanModeFor(targets)) {
        CleanMode.DRAW -> true to true
        CleanMode.VIEW -> true to drawing
        null -> if (openedByCoach) false to false else null
    }
}
