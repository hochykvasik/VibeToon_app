package com.vibetoon.domain.render

/**
 * Какие текстуры слоёв PSD нужно загрузить заново после пересоздания GL-контекста.
 * Текстуры PSD-слоёв живут только в GPU (файл проекта - исходный PSD), поэтому при потере контекста
 * их перечитывает [com.vibetoon.ui.MainViewModel] из assets/source.psd. Медиа (id >= [mediaBase]) восстанавливаются отдельно.
 */
object PsdTextureRestore {
    /** Id PSD-слоёв сцены в порядке сцены, без повторов и без медиа. */
    fun ids(sceneIds: IntArray, mediaBase: Int): IntArray =
        sceneIds.asSequence().filter { it in 0 until mediaBase }.distinct().toList().toIntArray()
}

/**
 * Решения восстановления PSD без Android и GL (проверяются JVM-тестом).
 */
object PsdReload {
    /**
     * Полная загрузка PSD нужна, если у проекта есть PSD, а в сцене нет ни одного PSD-слоя (сцены нет или её построили
     * до разбора PSD). Такой путь раньше молча пропускал восстановление.
     */
    fun needsFullLoad(hasPsd: Boolean, sceneIds: IntArray?, mediaBase: Int): Boolean =
        hasPsd && (sceneIds == null || PsdTextureRestore.ids(sceneIds, mediaBase).isEmpty())

    /**
     * Повтор восстановления, если часть текстур не дошла до GPU: смена GL-контекста во время загрузки отбрасывает
     * уже поставленные в очередь текстуры (нативная эпоха), и без повтора эти слои остаются пустыми.
     */
    fun retryNeeded(requested: Int, dropped: Int): Boolean = dropped > 0 && requested > 0
}
