package com.vibetoon.domain.anim

import com.vibetoon.domain.project.BONE_ID_BASE

/**
 * Выбор id новой кости (чистая логика, без Android).
 *
 * Раньше id брался как максимум среди ЖИВЫХ костей + 1: после удаления кости с наибольшим id новая кость получала
 * тот же id, а старые таргеты контроллеров, связи и ключи дорожек снова относились к ней. Теперь новый id выше всех
 * ссылок на кости: живых костей, связей, таргетов контроллеров, дорожек и `base`. Формат `.tsproj` не меняется.
 *
 * Учитываются только id из диапазона костей: [BONE_ID_BASE] .. [MeshMath.ID_BASE] (выше начинаются вершины сеток,
 * отрицательные - эффекты). Без этого новая кость попала бы в диапазон вершин.
 */
object BoneIds {
    /** Id в диапазоне костей. */
    fun isBoneRange(id: Int): Boolean = id >= BONE_ID_BASE && id < MeshMath.ID_BASE

    /** Следующий свободный id кости; без ссылок - [BONE_ID_BASE]. */
    fun next(
        bones: Collection<Int>,
        links: Map<Int, Int>,
        targets: Collection<Int>,
        trackIds: Collection<Int>,
        baseIds: Collection<Int>,
    ): Int {
        var max = BONE_ID_BASE - 1
        fun see(id: Int) { if (isBoneRange(id) && id > max) max = id }
        bones.forEach(::see)
        for ((child, parent) in links) { see(child); see(parent) }
        targets.forEach(::see)
        trackIds.forEach(::see)
        baseIds.forEach(::see)
        return max + 1
    }
}
