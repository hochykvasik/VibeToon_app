package com.vibetoon.data

import android.content.Context
import com.vibetoon.domain.element.ElementStore
import com.vibetoon.nativebridge.LayerKind
import com.vibetoon.nativebridge.PsdNative
import java.io.File

/**
 * 2-й этап: глобальная библиотека элементов (filesDir/elements). Работа с файлами - в [ElementStore] (чистый JVM-код
 * с тестами); здесь - пути приложения и подсчёт слоёв PSD-источника через разбор PSD (без пикселей).
 */
class ElementRepository(context: Context) {
    private val app = context.applicationContext

    val store = ElementStore(
        File(app.filesDir, ProjectRepository.ELEMENTS_DIR),
        File(app.filesDir, "fonts"),
        psdCount = { f, deleted ->
            runCatching {
                if (!f.isFile) null else {
                    val all = PsdNative.parseLayers(f.absolutePath).filter { it.kind != LayerKind.GROUP_END && it.id !in deleted }
                    all.count { it.kind == LayerKind.LAYER && !it.isEmpty } to all.count { it.kind == LayerKind.GROUP_OPEN || it.kind == LayerKind.GROUP_CLOSED }
                }
            }.getOrNull()
        },
        previewMaker = { dir, data, out -> ElementPreviewRenderer.render(dir, data, out) }   // 0.8.32
    )

    /** Папка временных файлов импорта / экспорта элементов. */
    fun tempFile(name: String): File = File(app.cacheDir, "elements_tmp").apply { mkdirs() }.let { File(it, name) }
}
