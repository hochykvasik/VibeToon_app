package com.vibetoon.domain.model

import com.vibetoon.domain.project.SymbolMath

/**
 * Мультивыбор папок (как в Krita): выбор папки выделяет её саму и всё её содержимое - вложенные слои и вложенные папки,
 * свёрнутые или раскрытые. Чистая логика без Android, проверяется JVM-тестом.
 */
object GroupSelection {
    /**
     * [id] и всё, что в нём (рекурсивно), по карте «слой -> родитель». Сам [id] - первым, даже если это кость (id от [limit]);
     * потомки от [limit] и выше (кости) не входят: они выделяются отдельно.
     */
    fun withContents(id: Int, parentOf: Map<Int, Int>, limit: Int): LinkedHashSet<Int> {
        val out = LinkedHashSet<Int>()
        out += id
        for (c in SymbolMath.descendants(id, parentOf).filter { it in 0 until limit }.sorted()) out += c
        return out
    }
}
