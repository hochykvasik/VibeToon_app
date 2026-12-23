package com.vibetoon.domain.paint

/**
 * 0.8.33: каталог кистей в две колонки (как библиотека кистей в планшетных редакторах): слева - разделы, справа -
 * карточки с превью мазка и названием. Встроенные кисти разложены по пяти разделам по 5 кистей; кисти не добавляются
 * и не меняются - только раскладка меню. Свои группы ([BrushLibrary.Groups]), свои кисти, .vtbrush и QR не меняются.
 */
object BrushCatalog {
    data class Category(val id: String, val title: String, val ids: List<String>)

    const val RECENT = "recent"
    const val ALL = "all"
    const val OWN = "own"

    val BUILTIN: List<Category> = listOf(
        Category("inks", "Чернила и линии", listOf("pen", "pencil", "ink", "gpen", "outline")),
        Category("markers", "Маркеры", listOf("marker", "square", "dense", "dry_marker", "highlighter")),
        Category("paint", "Живопись", listOf("airbrush", "watercolor", "gouache", "soft_glow", "soft_edge")),
        Category("comics", "Комикс и тон", listOf("screentone", "screentone_coarse", "hline", "vline", "crosshatch")),
        Category("dry", "Сухие и эффекты", listOf("chalk", "charcoal", "splatter", "pixel", "ribbon"))
    )

    /** Пункт левой колонки: id раздела, подпись и число кистей. */
    data class Section(val id: String, val title: String, val count: Int)

    /**
     * Разделы для набора [presets] текущего инструмента: «Недавние» (если есть), «Все», встроенные разделы (у ластика -
     * только те, где есть его кисти), «Свои» ([ownIds]) и группы пользователя. Пустые разделы не показываются.
     */
    fun sections(presets: List<BrushPreset>, recent: List<String>, ownIds: Set<String>, groups: BrushLibrary.Groups): List<Section> {
        val ids = presets.map { it.id }.toSet()
        val out = ArrayList<Section>()
        val rec = recent.count { it in ids }
        if (rec > 0) out += Section(RECENT, BrushLibrary.RECENT, rec)
        out += Section(ALL, BrushLibrary.ALL_BRUSHES, presets.size)
        for (c in BUILTIN) { val n = c.ids.count { it in ids }; if (n > 0) out += Section(c.id, c.title, n) }
        val own = ownIds.count { it in ids }
        if (own > 0) out += Section(OWN, "Свои кисти", own)
        for (g in groups.groups) out += Section("g:" + g.id, g.name, BrushLibrary.inGroup(presets, groups, g.id).size)
        return out
    }

    /** Кисти раздела [sectionId] в порядке меню. Неизвестный раздел - «Все». */
    fun entries(sectionId: String, presets: List<BrushPreset>, recent: List<String>, ownIds: Set<String>, groups: BrushLibrary.Groups): List<BrushPreset> {
        val byId = presets.associateBy { it.id }
        return when {
            sectionId == RECENT -> recent.mapNotNull { byId[it] }
            sectionId == OWN -> presets.filter { it.id in ownIds }
            sectionId.startsWith("g:") -> BrushLibrary.inGroup(presets, groups, sectionId.removePrefix("g:"))
            else -> BUILTIN.firstOrNull { it.id == sectionId }?.ids?.mapNotNull { byId[it] } ?: presets
        }
    }

    /** Раздел встроенной кисти [id] (null - своя кисть или ластик). */
    fun categoryOf(id: String): String? = BUILTIN.firstOrNull { id in it.ids }?.id
}
