package com.vibetoon.domain.model

/**
 * 0.8.34: стрелки «Выше»/«Ниже» компактной панели слоёв по нескольким выделенным слоям.
 *
 * Было: панель вызывала шаг по одному слою на каждый выделенный - каждый шаг отдельной записью Undo, а верхний слой,
 * упёршийся в край группы, пропускал шаг, и следующий выделенный перепрыгивал через него (порядок выделенных слоёв
 * менялся). Стало: каждый выделенный слой меняется местами с невыделенным соседом в сторону шага; выделенный сосед
 * («блок») не перепрыгивается, упёршийся в край блок стоит - взаимный порядок выделенных слоёв сохраняется. Всё - одна
 * запись Undo, выделение не меняется. Чистая логика - unit-тесты (Release0834Test).
 */
object BlockMove {
    /**
     * Перестановки для шага: [siblings] - дети одного родителя снизу вверх, [selected] - выделенные. Результат - пары
     * (слой, сосед), над/под которым он встаёт (по порядку применения); пусто - шагать некуда.
     */
    fun moves(siblings: List<Int>, selected: Set<Int>, up: Boolean): List<Pair<Int, Int>> {
        val list = siblings.toMutableList()
        val out = ArrayList<Pair<Int, Int>>()
        val idx = if (up) list.indices.reversed() else list.indices
        for (i in idx) {
            val id = list[i]
            if (id !in selected) continue
            val j = if (up) i + 1 else i - 1
            val n = list.getOrNull(j) ?: continue
            if (n in selected) continue
            list[j] = id; list[i] = n
            out += id to n
        }
        return out
    }

    /** Порядок снизу вверх после [moves] (для проверки). */
    fun result(siblings: List<Int>, selected: Set<Int>, up: Boolean): List<Int> {
        val list = siblings.toMutableList()
        for ((id, n) in moves(siblings, selected, up)) {
            val a = list.indexOf(id); val b = list.indexOf(n)
            list[a] = n; list[b] = id
        }
        return list
    }
}
