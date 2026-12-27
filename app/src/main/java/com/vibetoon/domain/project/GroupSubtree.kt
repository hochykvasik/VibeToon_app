package com.vibetoon.domain.project

/**
 * Спринт 1 / шаг 1: план дубля поддерева папки (чистая логика, без Android и GL).
 *
 * Дубль копирует папку вместе со всем содержимым: вложенные слои, вложенные папки и PSD-детей. Структура
 * (кто в какой папке) переносится через новые id и карту `regroup`. Длины плашек сохраняются: копия получает
 * те же начало и конец, что оригинал ([remapClips]). Выполнение (файлы, дорожки ключей, очередь PSD-детей) - в
 * вызывающем коде; здесь - только решение, кто что копирует и в каком порядке.
 */
object GroupSubtree {
    /** Узел дерева: [id], родитель [parent] (-1 - корень проекта), [isPsd] - слой PSD (признак задаёт вызывающий код). */
    data class Node(val id: Int, val parent: Int, val isPsd: Boolean)

    /**
     * [root] - новый id папки-копии; [idMap] - старый id -> новый для папки и всех её потомков (обход в глубину,
     * порядок - как в исходном списке); [regroup] - (новый ребёнок -> новый родитель) внутри копии; [psdIds] - PSD-дети
     * старыми id, их копируют отдельно и асинхронно; [plainIds] - все остальные потомки (слои, рисунки, вложенные папки)
     * старыми id, в порядке обхода.
     */
    class Plan(
        val root: Int,
        val idMap: Map<Int, Int>,
        val regroup: List<Pair<Int, Int>>,
        val psdIds: List<Int>,
        val plainIds: List<Int>,
    )

    /**
     * План дубля папки [root] по узлам [nodes]. null - папки нет в узлах. Циклы в данных и повторы id отсекаются
     * (каждый узел обходится один раз), узлы вне поддерева папки не попадают в план. [newId] выдаёт свободный id
     * по одному разу на узел, сначала - для папки.
     */
    fun plan(root: Int, nodes: List<Node>, newId: () -> Int): Plan? {
        val byId = LinkedHashMap<Int, Node>()
        for (n in nodes) byId.putIfAbsent(n.id, n)
        if (root !in byId) return null
        val children = HashMap<Int, MutableList<Int>>()
        for (n in byId.values) if (n.id != root) children.getOrPut(n.parent) { ArrayList() } += n.id

        val seen = HashSet<Int>()
        seen += root
        val order = ArrayList<Int>()
        fun walk(parent: Int) {
            for (c in children[parent].orEmpty()) if (seen.add(c)) { order += c; walk(c) }
        }
        walk(root)

        val idMap = LinkedHashMap<Int, Int>()
        idMap[root] = newId()
        for (c in order) idMap[c] = newId()

        val regroup = ArrayList<Pair<Int, Int>>(order.size)
        for (c in order) {
            val p = byId.getValue(c).parent
            val newParent = idMap[p] ?: continue
            regroup += idMap.getValue(c) to newParent
        }
        val psd = order.filter { byId.getValue(it).isPsd }
        val plain = order.filter { !byId.getValue(it).isPsd }
        return Plan(idMap.getValue(root), idMap, regroup, psd, plain)
    }

    /**
     * [roots] плюс все их потомки по [nodes] (вложенные папки и слои). Нужен перемещению, растяжке и разрезке папки, когда
     * выбрана сама папка. Циклы в данных не зацикливают обход; id вне дерева не добавляются.
     */
    fun expand(roots: Collection<Int>, nodes: List<Node>): Set<Int> {
        val children = HashMap<Int, MutableList<Int>>()
        for (n in nodes) if (n.parent >= 0) children.getOrPut(n.parent) { ArrayList() } += n.id
        val out = LinkedHashSet<Int>(roots)
        val stack = ArrayDeque<Int>(roots)
        while (stack.isNotEmpty()) {
            val p = stack.removeLast()
            for (c in children[p].orEmpty()) if (out.add(c)) stack.addLast(c)
        }
        return out
    }

    /** Плашки оригиналов [clips] перенесены на новые id по [idMap]; начало и конец сохраняются (длина та же). */
    fun remapClips(clips: Map<Int, Clip>, idMap: Map<Int, Int>): Map<Int, Clip> {
        val out = LinkedHashMap<Int, Clip>()
        for ((old, new) in idMap) clips[old]?.let { out[new] = it }
        return out
    }
}
