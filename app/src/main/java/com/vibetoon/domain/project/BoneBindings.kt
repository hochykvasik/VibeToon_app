package com.vibetoon.domain.project

/** Непосредственные привязки реально существующих слоёв; порядок задаётся панелью, а не картой links. */
data class BoundLayer(val id: Int, val name: String, val isGroup: Boolean = false)

object BoneBindings {
    fun layers(boneId: Int, links: Map<Int, Int>, ordered: List<BoundLayer>): List<BoundLayer> =
        ordered.filter { links[it.id] == boneId }.distinctBy { it.id }

    /** 0.8.39: все слои под управлением кости — прямые привязки [links] и автоскиннинг сетки [skins]. */
    fun allBound(boneId: Int, links: Map<Int, Int>, skins: Map<Int, Map<Int, Float>>, ordered: List<BoundLayer>): List<BoundLayer> =
        ordered.filter { links[it.id] == boneId || skins[it.id]?.containsKey(boneId) == true }.distinctBy { it.id }

    /** 0.8.39: отвязать один слой [layerId] от кости [boneId] (и из [links], и из [skins]); изменений нет — null. */
    fun unbind(boneId: Int, layerId: Int, links: Map<Int, Int>, skins: Map<Int, Map<Int, Float>>): Pair<Map<Int, Int>, Map<Int, Map<Int, Float>>>? {
        val hadLink = links[layerId] == boneId
        val curSkin = skins[layerId]
        val hadSkin = curSkin?.containsKey(boneId) == true
        if (!hadLink && !hadSkin) return null
        val nextLinks = if (hadLink) links - layerId else links
        val nextSkins = if (!hadSkin) skins else {
            val left = curSkin!! - boneId
            if (left.isEmpty()) skins - layerId else skins + (layerId to left)
        }
        return nextLinks to nextSkins
    }

    /** 0.8.39: перенос мультивыделения слоёв (панель «Слои» / таймлайн / холст) в список ручной привязки к кости. */
    fun carryForBind(selection: Set<Int>, bindable: Set<Int>, currentLasso: Set<Int> = emptySet()): Set<Int> {
        val picked = selection intersect bindable
        return if (picked.isNotEmpty()) picked else currentLasso intersect bindable
    }
}

/** Старый формат проекта не хранит происхождение имени; переводим только стандартный шаблон. */
object DefaultBoneName {
    private val pattern = Regex("^Кость [1-9][0-9]*$")
    fun isDefault(name: String): Boolean = pattern.matches(name)
}

/** Только известные автоматически создаваемые подписи; остальные имена — пользовательские данные. */
object DefaultLayerName {
    private val drawing = Regex("^Рисунок [1-9][0-9]*$")
    private val shapes = setOf("Фигура: Круг", "Фигура: Сердце", "Фигура: Звезда", "Фигура: Квадрат", "Фигура: Треугольник", "Фигура: Стрелка", "Фигура: Диалог")
    fun isDefault(name: String): Boolean = name in shapes || drawing.matches(name)
}
