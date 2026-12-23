package com.vibetoon.domain.element

import com.vibetoon.domain.project.ProjectMeta

/** Сортировка библиотеки элементов. */
enum class ElementSort(val label: String) {
    DATE("По дате"), NAME("По имени"), SIZE("По размеру");

    companion object {
        fun of(key: String?): ElementSort = entries.firstOrNull { it.name == key } ?: DATE
    }
}

/** Вкладки главного экрана: проекты и элементы. */
object MainTabs {
    const val PROJECTS = 0
    const val ELEMENTS = 1
    fun of(v: Int): Int = if (v == ELEMENTS) ELEMENTS else PROJECTS
}

/** Чистая логика списка элементов: поиск, сортировка, подписи карточки. */
object ElementListMath {
    /** Поиск по имени без учёта регистра (и по показанному имени [shown]), затем сортировка. */
    fun <T> visible(list: List<T>, query: String, sort: ElementSort, meta: (T) -> ProjectMeta, bytes: (T) -> Long,
                    shown: (String) -> String = { it }): List<T> {
        val q = query.trim().lowercase()
        val found = if (q.isEmpty()) list else list.filter { val n = meta(it).name; n.lowercase().contains(q) || shown(n).lowercase().contains(q) }
        return when (sort) {
            ElementSort.DATE -> found.sortedByDescending { meta(it).updatedAt }
            ElementSort.NAME -> found.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { meta(it).name })
            ElementSort.SIZE -> found.sortedByDescending { bytes(it) }
        }
    }

    /** Сводка карточки: «Слоёв: N · Контроллеров: N · Физики: N» - числа подставляет интерфейс по шаблонам. */
    fun summary(s: ElementStats): Triple<Int, Int, Int> = Triple(s.layers, s.controllers, s.physics)

    /** Заголовок редактора для элемента: «Имя (Элемент)», где слово уже переведено ([word]). */
    fun title(name: String, word: String): String = "$name ($word)"
}
