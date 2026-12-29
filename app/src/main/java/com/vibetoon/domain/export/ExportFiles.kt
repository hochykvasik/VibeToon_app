package com.vibetoon.domain.export

import com.vibetoon.domain.project.SafeFiles
import java.io.File
import java.io.OutputStream

/** Close output before deleting an incomplete export, including on cancellation/failure. */
object ExportFiles {
    inline fun <T> write(file: File, block: (OutputStream) -> T): T {
        try {
            file.parentFile?.mkdirs()
            return file.outputStream().buffered().use(block)
        } catch (t: Throwable) {
            discard(file)
            throw t
        }
    }
    fun discard(file: File): Boolean = !file.exists() || file.delete()

    /**
     * Заменяет готовым [tmp] исходное видео или изображение одной атомарной операцией.
     * При отказе сохраняет [target] и передаёт ошибку вызывающему коду для очистки [tmp].
     */
    fun replace(tmp: File, target: File) {
        SafeFiles.replaceAtomically(tmp, target)
    }
}
