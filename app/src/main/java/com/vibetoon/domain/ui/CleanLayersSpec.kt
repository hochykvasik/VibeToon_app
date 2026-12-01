package com.vibetoon.domain.ui

/**
 * 0.4.1: панель «Слои» в рисовании поверх чистого холста - крупная и понятная, как в ibisPaint: большие строки-карточки
 * с миниатюрой, глазом и непрозрачностью, под списком - ползунок непрозрачности выбранного слоя с «−/+» и крупные
 * действия с подписями. Без лишних режимов (мультивыбор, вид «Список», кости, маски - в обычной вкладке «Слои»).
 *
 * Добавление слоя - одна большая кнопка «Слой для рисования» (раньше в быстром меню было «Пиксельный», и новичок
 * не понимал, какой слой выбрать); рядом «Ещё» - покадровая анимация и папка, тоже простыми словами.
 *
 * Чистая логика (размеры, порядок, подписи, шаг непрозрачности), unit-тесты ([com.vibetoon.Release041CleanLayersTest]).
 */
object CleanLayersSpec {
    /** Высота строки-карточки: не меньше 56 dp (миниатюра 44+ dp и глаз 44 dp помещаются с отступами). */
    fun rowDp(tablet: Boolean): Float = if (tablet) 76f else 64f
    fun thumbDp(tablet: Boolean): Float = rowDp(tablet) - 12f
    /** Кнопка глаза и кнопки действий - не меньше минимального касания. */
    const val BUTTON_DP = CleanDrawLayout.MIN_TOUCH_DP + 4f

    enum class Add { DRAWING, FRAMES, FOLDER }
    enum class Action { UP, DOWN, DUPLICATE, MERGE_DOWN, CLEAR, DELETE }

    /** Большая кнопка - первая; остальные - в «Ещё». */
    val ADD = listOf(Add.DRAWING, Add.FRAMES, Add.FOLDER)
    val ACTIONS = listOf(Action.UP, Action.DOWN, Action.DUPLICATE, Action.MERGE_DOWN, Action.CLEAR, Action.DELETE)

    fun addTitle(a: Add): String = when (a) {
        Add.DRAWING -> "Слой для рисования"
        Add.FRAMES -> "Покадровая анимация (лесенка)"
        Add.FOLDER -> "Папка для слоёв"
    }

    fun addHint(a: Add): String = when (a) {
        Add.DRAWING -> "Пустой прозрачный слой: рисуйте кистью, стирайте ластиком"
        Add.FRAMES -> "Слой, где у каждого кадра свой рисунок: «+ Кадр» на таймлайне"
        Add.FOLDER -> "Группа: соберите в неё слои, чтобы двигать и прятать их вместе"
    }

    fun actionTitle(a: Action): String = when (a) {
        Action.UP -> "Выше"
        Action.DOWN -> "Ниже"
        Action.DUPLICATE -> "Копия"
        Action.MERGE_DOWN -> "Слить вниз"
        Action.CLEAR -> "Очистить"
        Action.DELETE -> "Удалить"
    }

    /** Действия, доступные слою: у папки нет «Слить вниз» и «Очистить». */
    fun actionsFor(isGroup: Boolean): List<Action> =
        if (isGroup) ACTIONS.filter { it != Action.MERGE_DOWN && it != Action.CLEAR } else ACTIONS

    /** Тип слоя простыми словами (подпись под именем): «Картинка» без кадров - рисунок, с кадрами - покадровый. */
    fun friendlyType(type: String, frames: Boolean): String = when {
        frames -> "Покадровый"
        type == "Картинка" || type == "Пиксели" -> "Рисунок"
        type == "Группа" -> "Папка"
        else -> type
    }

    /** «−/+» у ползунка непрозрачности: шаг 1 %, 0..100 %. */
    fun opacityStep(opacity: Float, deltaPercent: Int): Float {
        val cur = if (opacity.isFinite()) Math.round(opacity.coerceIn(0f, 1f) * 100f) else 100
        return ((cur + deltaPercent).coerceIn(0, 100)) / 100f
    }

    fun percent(opacity: Float): String = "${Math.round((if (opacity.isFinite()) opacity else 1f).coerceIn(0f, 1f) * 100f)}%"

    /** Ширина карточки слоёв: шире обычных всплывающих панелей (как в ibisPaint), но в пределах экрана. */
    fun panelWidth(s: CleanDrawLayout.Spec): Float {
        val tablet = minOf(s.widthDp, s.heightDp) >= 600f
        val room = s.widthDp - CleanDrawLayout.EDGE_DP - CleanDrawLayout.bottomPanelEndInset(s)
        // низкий ландшафт телефона: список и управление стоят рядом - карточке нужна ширина, высоты мало
        val cap = if (tablet) 480f else if (s.topVertical) SIDE_PANEL_MAX_DP else 420f
        return minOf(room, cap)
    }

    /** Шапка панели: кнопка «Слой для рисования» и «Ещё». */
    const val HEADER_DP = BUTTON_DP + 6f
    /** Управление выбранным слоем под списком: разделитель, строка непрозрачности, строка действий. */
    const val CONTROLS_DP = 8f + BUTTON_DP + BUTTON_DP + 8f
    /** Колонка управления справа от списка (низкий ландшафт): 3 действия в ряд по 72 dp + отступы. */
    const val SIDE_CONTROLS_DP = 3 * 72f + 24f
    const val SIDE_PANEL_MAX_DP = 600f

    /**
     * Управление выбранным слоем - справа от списка, если под ним списку остаётся меньше двух строк (телефон в
     * альбомной ориентации): иначе в низком окне виден бы был один слой или меньше. [heightDp] - высота панели.
     */
    fun sideBySide(heightDp: Float, tablet: Boolean): Boolean = heightDp - HEADER_DP - CONTROLS_DP < 2 * rowDp(tablet)

    /** Сколько строк списка видно целиком при высоте панели [heightDp]. */
    fun visibleRows(heightDp: Float, tablet: Boolean): Int {
        val list = heightDp - HEADER_DP - (if (sideBySide(heightDp, tablet)) 0f else CONTROLS_DP)
        return (list / (rowDp(tablet) + 4f)).toInt().coerceAtLeast(0)
    }
}
