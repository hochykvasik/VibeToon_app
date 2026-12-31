package com.vibetoon.domain.project

/**
 * Ревизии файлов cel-слоёв (Этап 1, изоляция по кадрам): каждый файл рисунка слоя кадра имеет монотонный
 * счётчик записей. Загрузка текстуры слота фиксирует ревизию файла на старте и публикует результат только
 * если файл за это время не перезаписывался, а слот всё ещё хочет именно этот файл кадра, - иначе в сцене
 * кадра мог оказаться растр прошлой ревизии/соседнего кадра.
 */
class CelFileRevisions {
    private val revs = HashMap<String, Int>()

    @Synchronized fun revisionOf(file: String): Int = revs[file] ?: 0

    /** Файл перезаписан на диске: ревизия выросла, все загрузки по старой ревизии недействительны. */
    @Synchronized fun bump(file: String): Int {
        val v = (revs[file] ?: 0) + 1
        revs[file] = v
        return v
    }

    @Synchronized fun isCurrent(file: String, revision: Int): Boolean = (revs[file] ?: 0) == revision

    @Synchronized fun forget(file: String) { revs.remove(file) }

    @Synchronized fun clear() { revs.clear() }
}
