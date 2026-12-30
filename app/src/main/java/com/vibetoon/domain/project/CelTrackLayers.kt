package com.vibetoon.domain.project

/** Общий слой покадрового трека. Он применяется ко всем кадрам трека, если кадр не переопределил этот id. */
data class CelTrackLayer(
    val id: Int,
    val file: String = "",
    val blend: Int = BlendMode.NORMAL,
    val opacity: Float = 1f,
    val visible: Boolean = true,
    val clip: Boolean = false,
    val name: String = "",
    val group: Int = 0,
    val warp: List<Float> = emptyList(),
    val perspective: List<Float> = emptyList(),
    val groupName: String = "",
    /** Shared track layer can opt out of frame/track effects while remaining visible. */
    val skipEffects: Boolean = false
) {
    fun asLayer() = CelLayer(CelTrackStack.COMMON_BASE_ID + id, file, blend, opacity, visible, clip, name, group, warp, perspective, groupName, skipEffects)
}

/** Чистая модель гибридного стека. Старые проекты с пустым cls дают пустой список и работают по-старому. */
object CelTrackStack {
    // Не «tls»: этот ключ уже занят lineSpacing в текстовых слоях.
    const val JSON_KEY = "cls"
    const val MAX_LAYERS = 127
    /** IDs 0..127 remain available to per-frame layers. Common track layers use 128..254. */
    const val COMMON_BASE_ID = 128

    fun normalized(raw: List<CelTrackLayer>): List<CelTrackLayer> {
        val seen = HashSet<Int>()
        // Сырые id общих слоёв - 0..126 (как слой: 128..254); 127+ уехал бы в 255+ и пересёкся с хвостом слота CelRender.
        return raw.asSequence().filter { it.id in 0 until MAX_LAYERS && seen.add(it.id) }
            .map { it.copy(blend = BlendMode.coerce(it.blend), opacity = if (it.opacity.isFinite()) it.opacity.coerceIn(0f, 1f) else 1f, name = it.name.take(40)) }
            .take(MAX_LAYERS).toList()
    }

    /** Общие слои снизу, затем изолированные слои кадра. При совпадении id кадр переопределяет общий слой. */
    fun effective(common: List<CelTrackLayer>, cell: FrameCell): List<CelLayer> {
        val local = CelStack.effective(cell)
        if (common.isEmpty()) return local
        val byId = LinkedHashMap<Int, CelLayer>()
        for (l in normalized(common).map { it.asLayer() }) byId[l.id] = l
        for (l in local) byId[l.id] = l
        return byId.values.toList()
    }

    fun toMap(layer: CelTrackLayer): LinkedHashMap<String, Any?> = linkedMapOf<String, Any?>("id" to layer.id).also { o ->
        if (layer.file.isNotEmpty()) o["f"] = layer.file
        if (layer.blend != BlendMode.NORMAL) o["b"] = layer.blend
        if (layer.opacity != 1f) o["o"] = layer.opacity.toDouble()
        if (!layer.visible) o["v"] = false
        if (layer.clip) o["c"] = true
        if (layer.name.isNotEmpty()) o["n"] = layer.name
        if (layer.group > 0) o["g"] = layer.group
        if (layer.group > 0 && layer.groupName.isNotBlank()) o["gn"] = layer.groupName
        if (layer.warp.isNotEmpty()) o["w"] = layer.warp.map { it.toDouble() }
        if (layer.perspective.isNotEmpty()) o["p"] = layer.perspective.map { it.toDouble() }
        if (layer.skipEffects) o["fx"] = false
    }

    fun parse(raw: List<*>): List<CelTrackLayer> = normalized(raw.mapNotNull { item ->
        val m = item as? Map<*, *> ?: return@mapNotNull null
        val id = (m["id"] as? Number)?.toInt() ?: return@mapNotNull null
        CelTrackLayer(id, m["f"] as? String ?: "", BlendMode.coerce((m["b"] as? Number)?.toInt() ?: 0),
            (m["o"] as? Number)?.toFloat() ?: 1f, m["v"] != false, m["c"] == true, m["n"] as? String ?: "",
            (m["g"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
            CelStack.offsets((m["w"] as? List<*>).orEmpty(), 32),
            CelStack.offsets((m["p"] as? List<*>).orEmpty(), 8), (m["gn"] as? String).orEmpty().take(40), m["fx"] == false)
    })
}
