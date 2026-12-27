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
