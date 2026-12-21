package com.vibetoon.domain.project

/**
 * 0.8.37: проверка ссылок проекта при открытии (и перед резервной копией .tsproj). Ищет записи, привязанные к id слоя,
 * которого в проекте нет: дорожки ключей (в том числе вершин сеток, пинов, точек Warp/Perspective), сетки, пины,
 * скининг, эффекты, свойства слоёв, родителей, клипы, привязки 2D-контроллеров. Ничего не удаляет и не «чинит»:
 * данные остаются как есть, пользователь видит предупреждение, журнал `VT/Integrity` - подробности.
 */
object ProjectIntegrity {
    /** Вид записей «дорожки»: в отчёте - id дорожек, в [Report.missingLayers] - их слои. */
    const val TRACKS = "tracks"
    class Report(val byKind: Map<String, List<Int>>) {
        val total: Int get() = byKind.values.sumOf { it.size }
        val isEmpty: Boolean get() = total == 0
        /** Отсутствующие слои (без повторов, по возрастанию). */
        val missingLayers: List<Int> get() = byKind.flatMap { (k, v) -> if (k == TRACKS) v.mapNotNull { LayerIdSpace.owner(it) } else v }.toSortedSet().toList()
        fun summary(): String = byKind.entries.filter { it.value.isNotEmpty() }.joinToString(", ") { "${it.key}: ${it.value.size}" }
    }

    /**
     * [existing] - все узлы проекта (записи PSD, в том числе скрытые удалением, слои и группы медиа); [trackIds] - id
     * дорожек анимации; [keyed] - таблицы «вид -> id слоёв». Дорожка считается висячей, если её владелец - слой или узел
     * (диапазон ниже [BONE_ID_BASE]) и его нет в [existing].
     */
    fun check(existing: Set<Int>, trackIds: Collection<Int>, keyed: Map<String, Collection<Int>>): Report {
        val out = LinkedHashMap<String, List<Int>>()
        val tracks = ArrayList<Int>()
        for (id in trackIds) {
            val o = LayerIdSpace.owner(id) ?: continue
            if (o < 0 || o >= BONE_ID_BASE) continue
            if (com.vibetoon.domain.anim.FrameEcho.isPoolId(o)) continue
            if (o !in existing) tracks += id
        }
        out[TRACKS] = tracks
        for ((kind, ids) in keyed) {
            val miss = ids.filter { it in 0 until BONE_ID_BASE && it !in existing }
            out[kind] = miss.distinct()
        }
        return Report(out)
    }
}
