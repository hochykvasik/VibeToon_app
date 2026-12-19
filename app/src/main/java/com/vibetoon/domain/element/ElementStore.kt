package com.vibetoon.domain.element

import com.vibetoon.domain.project.BackupMath
import com.vibetoon.domain.project.ProjectArchive
import com.vibetoon.domain.project.ProjectData
import com.vibetoon.domain.project.ProjectJson
import com.vibetoon.domain.project.ProjectMeta
import com.vibetoon.domain.project.SafeFiles
import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * Глобальная библиотека элементов на диске: [root]/<id>/{project.json, assets/..., thumbnail.png} - та же раскладка,
 * что у проекта, поэтому элемент открывается и правится полным редактором (id с префиксом [ElementIds.PREFIX]).
 * Чистый Kotlin/JVM без Android: все операции блокирующие (вызывать в фоне) и проверяются юнит-тестами.
 *
 * [psdCount] - разбор PSD-источника (слои, группы без удалённых) для счётчиков; null - не считать слои PSD.
 */
class ElementStore(
    val root: File,
    private val fontsDir: File? = null,
    private val psdCount: ((File, Set<Int>) -> Pair<Int, Int>?)? = null,
    /**
     * 0.8.32: отрисовка превью (папка элемента, данные, файл thumbnail.png) -> удалось ли. Задаёт слой data
     * ([com.vibetoon.data.ElementPreviewRenderer]); null - превью не рисуется (тесты без Android).
     */
    private val previewMaker: ((File, ProjectData, File) -> Boolean)? = null
) {
    init { root.mkdirs() }

    /** Карточка библиотеки: заголовок, состав, размер на диске, есть ли превью. */
    data class Info(val meta: ProjectMeta, val stats: ElementStats, val bytes: Long, val preview: File?, val previewStamp: Long = 0L)

    /** Итог «Сделать элементом»: новый элемент и проверка целостности копии. */
    data class Made(val meta: ProjectMeta, val expected: ElementStats, val actual: ElementStats, val integrity: Integrity)

    /** Итог импорта .vtelem: новый элемент, манифест, расхождения со статистикой манифеста. */
    data class Imported(val meta: ProjectMeta, val manifest: ElementManifest, val stats: ElementStats, val integrity: Integrity, val renamed: Boolean)

    fun dir(id: String) = File(root, id)
    private fun json(id: String) = File(dir(id), "project.json")

    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Triple<Long, Long, Long>, Info>>()

    /** Все элементы (новые правки сверху); повреждённые пропускаются. Состав и размер кэшируются по штампу файлов. */
    fun list(): List<Info> = root.listFiles { f -> f.isDirectory && ElementIds.isElement(f.name) }.orEmpty().mapNotNull { d ->
        val f = File(d, "project.json")
        if (!f.isFile) return@mapNotNull null
        val stamp = Triple(f.lastModified(), f.length(), File(d, "assets").lastModified())
        cache[d.name]?.takeIf { it.first == stamp }?.let { return@mapNotNull it.second }
        val data = ProjectJson.decode(f.readText()).getOrNull() ?: return@mapNotNull null
        val thumb = File(d, "thumbnail.png").takeIf { it.isFile }
        val info = Info(data.meta.copy(id = d.name), statsOf(d, data), sizeOf(d), thumb, thumb?.lastModified() ?: 0L)
        cache[d.name] = stamp to info
        info
    }.sortedByDescending { it.meta.updatedAt }

    fun names(): List<String> = list().map { it.meta.name }

    /** Файл превью элемента (в .vtelem он едет как [ElementArchive.PREVIEW]). */
    fun previewFile(id: String) = File(dir(id), "thumbnail.png")

    /** 0.8.32: превью нет, оно пустое или старше project.json (см. [ElementPreview.needsPreview]). */
    fun previewStale(id: String): Boolean {
        val f = previewFile(id); val j = json(id)
        return j.isFile && ElementPreview.needsPreview(f.isFile, f.length(), f.lastModified(), j.lastModified())
    }

    /**
     * 0.8.32: нарисовать превью, если его нет или оно устарело ([force] - в любом случае). Возвращает true, если файл
     * превью записан. Раньше превью было только у элементов из проектов, у которых был снимок холста, - карточки
     * остальных показывали «Нет превью».
     */
    fun ensurePreview(id: String, force: Boolean = false): Boolean {
        val maker = previewMaker ?: return false
        if (!force && !previewStale(id)) return false
        val data = runCatching { load(id) }.getOrNull() ?: return false
        val ok = runCatching { maker(dir(id), data, previewFile(id)) }.getOrDefault(false)
        cache.remove(id)
        return ok
    }

    /** Элементы без превью или с устаревшим превью (карточки библиотеки дорисовываются в фоне). */
    fun staleIds(): List<String> = list().map { it.meta.id }.filter { previewStale(it) }

    fun load(id: String): ProjectData? = json(id).takeIf { it.isFile }?.let { ProjectJson.decode(it.readText()).getOrNull() }

    /** Состав элемента в папке [d] (с PSD-источником, если есть разбор). */
    fun statsOf(d: File, data: ProjectData): ElementStats {
        val psd = if (data.psd != null) psdCount?.invoke(File(d, "assets/source.psd"), data.deleted) else null
        return ElementStats.of(data, psd?.first ?: 0, psd?.second ?: 0)
    }

    private fun sizeOf(d: File): Long {
        val exports = File(d, "exports")
        return d.walkTopDown().filter { it.isFile && !it.startsWith(exports) }.sumOf { it.length() }
    }

    private fun write(id: String, data: ProjectData) {
        dir(id).mkdirs()
        SafeFiles.writeAtomicallyStreaming(json(id), File(dir(id), "project.json.tmp")) { w -> ProjectJson.encodeTo(data, w) }
        cache.remove(id)
    }

    /** Новый пустой элемент (холст, fps, фон - как у нового проекта). */
    fun create(meta: ProjectMeta): ProjectMeta {
        require(ElementIds.isElement(meta.id))
        write(meta.id, ProjectData(meta))
        return meta
    }

    /**
     * «Сделать элементом»: копия папки проекта [projectDir] в библиотеку под новым id. Исходный проект только читается
     * (ни project.json, ни файлы не меняются). Копия собирается во временной папке и появляется в библиотеке одним
     * переименованием. После копирования - проверка целостности: счётчики слоёв, групп, сеток, контроллеров, физики...
     * и наличие всех текстур того же размера, что в проекте.
     */
    fun fromProject(projectDir: File, newId: String, name: String, now: Long): Made {
        require(ElementIds.isElement(newId))
        val srcJson = File(projectDir, "project.json")
        val data = (if (srcJson.isFile) ProjectJson.decode(srcJson.readText()).getOrNull() else null)
            ?: throw ElementArchive.ElementException(ElementArchive.Reason.DAMAGED)
        val stage = File(root, ".make_$newId")
        stage.deleteRecursively()
        try {
            stage.mkdirs()
            val exports = File(projectDir, "exports")
            projectDir.walkTopDown().filter { it.isFile && !it.startsWith(exports) }.forEach { f ->
                val rel = f.relativeTo(projectDir).invariantSeparatorsPath
                if (rel == "project.json" || !BackupMath.included(rel)) return@forEach
                val to = File(stage, rel)
                to.parentFile?.mkdirs()
                f.inputStream().use { i -> to.outputStream().use { o -> i.copyTo(o, 64 * 1024) } }
                to.setLastModified(f.lastModified())
            }
            val meta = data.meta.copy(id = newId, name = ProjectArchive.uniqueName(name, names()), createdAt = now, updatedAt = now, folder = "")
            val copy = data.copy(meta = meta)
            SafeFiles.writeAtomicallyStreaming(File(stage, "project.json"), File(stage, "project.json.tmp")) { w -> ProjectJson.encodeTo(copy, w) }
            // 0.8.32: снимок холста проекта годен, если он не старше project.json проекта, - он точнее превью без редактора;
            // время файла - время элемента (иначе копия выглядела бы устаревшей)
            val srcThumb = File(projectDir, "thumbnail.png")
            val thumbFresh = !ElementPreview.needsPreview(srcThumb.isFile, srcThumb.length(), srcThumb.lastModified(), srcJson.lastModified())
            val stagedThumb = File(stage, "thumbnail.png")
            if (thumbFresh) stagedThumb.setLastModified(System.currentTimeMillis()) else stagedThumb.delete()
            SafeFiles.moveDir(stage, dir(newId))
        } catch (t: Throwable) {
            stage.deleteRecursively()
            throw if (t is IOException && ProjectArchive.isNoSpace(t)) ElementArchive.ElementException(ElementArchive.Reason.NO_SPACE, t) else t
        }
        val made = load(newId) ?: throw ElementArchive.ElementException(ElementArchive.Reason.DAMAGED)
        ensurePreview(newId)
        val expected = statsOf(projectDir, data)
        val actual = statsOf(dir(newId), made)
        // текстуры: есть в проекте - должны быть в элементе того же размера; чего нет в проекте - отдельно (не потеря копии)
        val missing = ProjectArchive.referencedFiles(data).filter { rel ->
            val a = File(projectDir, rel); val b = File(dir(newId), rel)
            a.isFile && (!b.isFile || b.length() != a.length())
        }
        return Made(made.meta, expected, actual, Integrity.compare(expected, actual, missing))
    }

    /** Файлы, на которые ссылается проект, но которых нет в его папке (до создания элемента - предупреждение). */
    fun absentInProject(projectDir: File): List<String> {
        val data = File(projectDir, "project.json").takeIf { it.isFile }?.let { ProjectJson.decode(it.readText()).getOrNull() } ?: return emptyList()
        val regenerable = data.media.filter { it.vector && it.vectors.isNotEmpty() && it.cells.isEmpty() }.mapTo(HashSet()) { it.file }
        return ProjectArchive.referencedFiles(data).filter { !File(projectDir, it).isFile && it !in regenerable }
    }

    fun rename(id: String, name: String): ProjectMeta? {
        val clean = name.trim().take(80)
        if (clean.isEmpty()) return null
        val data = load(id) ?: return null
        val meta = data.meta.copy(name = clean, updatedAt = System.currentTimeMillis())
        val fresh = !previewStale(id)
        write(id, data.copy(meta = meta))
        // 0.8.32: новое имя не меняет рисунок - годное превью остаётся годным (иначе его заменил бы снимок без редактора)
        if (fresh) previewFile(id).setLastModified(System.currentTimeMillis())
        cache.remove(id)
        return meta
    }

    fun duplicate(id: String, newId: String, copySuffix: String): ProjectMeta? {
        val data = load(id) ?: return null
        val now = System.currentTimeMillis()
        val stage = File(root, ".dup_$newId")
        try {
            dir(id).copyRecursively(stage, overwrite = true)
            File(stage, "project.json.tmp").delete()
            val meta = data.meta.copy(id = newId, name = ProjectArchive.uniqueName("${data.meta.name} $copySuffix", names()), createdAt = now, updatedAt = now)
            val fresh = !previewStale(id)
            SafeFiles.writeAtomicallyStreaming(File(stage, "project.json"), File(stage, "project.json.tmp")) { w -> ProjectJson.encodeTo(data.copy(meta = meta), w) }
            if (fresh) File(stage, "thumbnail.png").setLastModified(System.currentTimeMillis())   // 0.8.32: копия рисунка - превью годно
            SafeFiles.moveDir(stage, dir(newId))
            ensurePreview(newId)
            return meta
        } catch (t: Throwable) {
            stage.deleteRecursively()
            throw t
        }
    }

    fun delete(id: String) {
        if (!ElementIds.isElement(id)) return
        dir(id).deleteRecursively()
        cache.remove(id)
    }

    /** Манифест для экспорта элемента [id]. */
    fun manifest(id: String, appVersion: String): ElementManifest {
        val data = load(id) ?: throw ElementArchive.ElementException(ElementArchive.Reason.DAMAGED)
        return ElementManifest(ElementArchive.FORMAT_VERSION, appVersion, id, data.meta.name, data.meta.createdAt,
            statsOf(dir(id), data), data.meta.width, data.meta.height, ProjectJson.VERSION)
    }

    /** Экспорт .vtelem в [out] потоком (с ходом). */
    fun export(id: String, appVersion: String, out: OutputStream, progress: ElementProgress? = null) {
        ensurePreview(id)   // 0.8.32: превью в архиве - не старше самого элемента
        val data = load(id) ?: throw ElementArchive.ElementException(ElementArchive.Reason.DAMAGED)
        val fonts = fontsDir?.let { fd -> ProjectArchive.usedFontFiles(data).map { File(fd, it) }.filter { it.isFile } }.orEmpty()
        ElementArchive.write(dir(id), manifest(id, appVersion), fonts, out, progress)
    }

    /**
     * Импорт .vtelem [zip]: манифест и версия, потоковая распаковка во временную папку, проверка project.json и всех
     * текстур. Новый элемент появляется только целиком (одним переименованием); при любой ошибке - временная папка
     * удаляется, библиотека не меняется. Расхождение счётчиков с манифестом не мешает импорту - оно в [Imported.integrity].
     */
    fun import(zip: File, newId: String, now: Long, progress: ElementProgress? = null): Imported {
        require(ElementIds.isElement(newId))
        val stage = File(root, ".import_$newId")
        stage.deleteRecursively()
        try {
            stage.mkdirs()
            val manifest = ElementArchive.unpack(zip, stage, progress)
            val text = File(stage, "project.json").readText()
            val names = names()
            val rep = try {
                ProjectArchive.prepareJson(text, newId, now, names) { rel -> File(stage, rel).let { it.isFile && it.length() > 0 } }
            } catch (e: ProjectArchive.ImportException) {
                throw ElementArchive.ElementException(if (e.reason == ProjectArchive.Reason.NEWER_VERSION) ElementArchive.Reason.NEWER_VERSION else ElementArchive.Reason.DAMAGED, e)
            }
            if (rep.missing.isNotEmpty()) throw ElementArchive.ElementException(ElementArchive.Reason.MISSING_TEXTURES, detail = rep.missing)
            val fixedName = if (manifest.name.isNotEmpty() && rep.data.meta.name.isEmpty()) manifest.name else rep.data.meta.name
            val data = rep.data.copy(meta = rep.data.meta.copy(name = fixedName, folder = ""))
            SafeFiles.writeAtomicallyStreaming(File(stage, "project.json"), File(stage, "project.json.tmp")) { w -> ProjectJson.encodeTo(data, w) }
            val preview = File(stage, ElementArchive.PREVIEW)
            val thumb = File(stage, "thumbnail.png")
            thumb.delete()
            // 0.8.32: превью из архива - время импорта (project.json переписан выше); нет превью - дорисовывается ниже
            if (preview.isFile && preview.length() > 0 && preview.renameTo(thumb)) thumb.setLastModified(System.currentTimeMillis()) else preview.delete()
            File(stage, ElementArchive.MANIFEST).delete()
            val fonts = File(stage, ProjectArchive.FONTS_DIR.trimEnd('/'))
            if (fontsDir != null && fonts.isDirectory) ProjectArchive.restoreFonts(fonts, fontsDir, ProjectArchive.usedFontFiles(data))
            fonts.deleteRecursively()
            val stats = statsOf(stage, data)
            // манифест старой версии без счётчиков (все нули) не сравнивается
            val integrity = if (manifest.stats == ElementStats()) Integrity(emptyList(), emptyList())
                else Integrity.compare(manifest.stats, stats.let { if (psdCount == null && data.psd != null) it.copy(layers = manifest.stats.layers, groups = manifest.stats.groups) else it }, emptyList())
            SafeFiles.moveDir(stage, dir(newId))
            ensurePreview(newId)
            return Imported(data.meta, manifest, stats, integrity, rep.renamed)
        } catch (t: Throwable) {
            stage.deleteRecursively()
            if (t is ElementArchive.ElementException) throw t
            if (t is IOException) throw ElementArchive.ElementException(if (ProjectArchive.isNoSpace(t)) ElementArchive.Reason.NO_SPACE else ElementArchive.Reason.DAMAGED, t)
            throw t
        }
    }

    /** Остатки прерванных операций (временные папки). */
    fun cleanStale() {
        root.listFiles { f -> f.isDirectory && f.name.startsWith(".") }.orEmpty().forEach { it.deleteRecursively() }
    }
}
