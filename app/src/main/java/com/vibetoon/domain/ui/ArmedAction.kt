package com.vibetoon.domain.ui

/**
 * 0.8.33: опасная кнопка с подтверждением вторым касанием. «Удалить кадр» стояла вплотную к «Дублю кадра» значком
 * корзины - промах пальцем удалял рисунок кадра. Теперь первое касание только «взводит» кнопку (она краснеет и
 * спрашивает «Точно удалить?»), удаляет второе касание по той же кнопке для того же слоя и кадра в течение [WINDOW_MS].
 */
object ArmedAction {
    const val WINDOW_MS = 3000L

    data class State(val key: String? = null, val at: Long = 0L)

    /** Касание кнопки: новое состояние и true - действие подтверждено (выполнить). */
    fun tap(s: State, key: String, now: Long): Pair<State, Boolean> =
        if (armed(s, key, now)) State() to true else State(key, now) to false

    /** Кнопка взведена для [key] (слой и кадр) - показывать «Точно удалить?». */
    fun armed(s: State, key: String, now: Long): Boolean = s.key == key && now - s.at in 0..WINDOW_MS
}
