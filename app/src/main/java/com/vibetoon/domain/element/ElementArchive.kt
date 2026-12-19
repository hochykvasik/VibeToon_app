package com.vibetoon.domain.element

import com.vibetoon.domain.project.BackupMath
import com.vibetoon.domain.project.ProjectArchive
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Ход долгой операции: сделано и всего (байты); total <= 0 - неизвестно. Без объектов на каждый шаг. */
fun interface ElementProgress { fun on(done: Long, total: Long) }

/**
 * Формат .vtelem - версионный ZIP на основе полного .tsproj: element_manifest.json (первой записью), preview.png,
 * project.json (та же модель и версия, что у проекта) и все файлы папки assets в исходном качестве (байт в байт),
 * плюс использованные импортированные шрифты в fonts/. Запись и чтение идут потоком через буфер 64 КБ: ни архив, ни
 * PNG целиком в память не читаются.
 */
object ElementArchive {
    /** Версия формата архива. Архив более новой версии не импортируется (понятное сообщение). */
    const val FORMAT_VERSION = 1
    const val KIND = "vibetoon-element"
    const val EXT = "vtelem"
    const val MANIFEST = "element_manifest.json"
    const val PREVIEW = "preview.png"
    const val PROJECT = "project.json"
    const val MIME = "application/octet-stream"
    private const val BUF = 64 * 1024

    enum class Reason(val message: String) {
        NOT_ELEMENT("Файл не похож на элемент: нужен .vtelem"),
        NEWER_VERSION("Элемент создан в более новой версии VibeToon: обновите приложение и повторите импорт"),
        DAMAGED("Файл элемента повреждён или обрезан"),
        MISSING_TEXTURES("В элементе не хватает текстур: операция отменена, ничего не изменено"),
        TOO_LARGE("Архив слишком большой или содержит слишком много файлов"),
        NO_SPACE("Недостаточно места на устройстве"),
        READ_FAILED("Не удалось прочитать выбранный файл")
    }

    class ElementException(val reason: Reason, cause: Throwable? = null, val detail: List<String> = emptyList()) :
        IOException(reason.message, cause)

    /** Имя файла для экспорта: имя элемента без запрещённых символов + .vtelem. */
    fun fileName(name: String): String {
        val clean = name.trim().replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), "_").take(80).ifEmpty { "element" }
        return "$clean.$EXT"
    }

    /** Файлы папки элемента, которые входят в архив (относительные пути, по порядку): project.json и assets. */
    fun entries(dir: File): List<Pair<String, File>> {
        val out = ArrayList<Pair<String, File>>()
        File(dir, PROJECT).takeIf { it.isFile }?.let { out += PROJECT to it }
        val assets = File(dir, "assets")
        if (assets.isDirectory) assets.walkTopDown().filter { it.isFile }.sortedBy { it.path }.forEach { f ->
            val rel = f.relativeTo(dir).invariantSeparatorsPath
            if (BackupMath.included(rel)) out += rel to f
        }
        return out
    }

    /**
     * Пишет .vtelem в [out]: манифест, превью (thumbnail.png папки, если есть), project.json, assets, шрифты [fonts].
     * PNG/видео уже сжаты - пишутся без повторного сжатия (уровень 1), JSON сжимается.
     */
    fun write(dir: File, manifest: ElementManifest, fonts: List<File>, out: OutputStream, progress: ElementProgress? = null) {
        val files = entries(dir)
        val preview = File(dir, "thumbnail.png").takeIf { it.isFile }
        val total = files.sumOf { it.second.length() } + (preview?.length() ?: 0L) + fonts.sumOf { it.length() }
        var done = 0L
        val buf = ByteArray(BUF)
        val zip = ZipOutputStream(out.buffered(BUF))
        zip.setLevel(1)
        fun put(name: String, f: File) {
            zip.putNextEntry(ZipEntry(name).apply { time = f.lastModified() })
            f.inputStream().use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    zip.write(buf, 0, n)
                    done += n
                    progress?.on(done, total)
                }
            }
            zip.closeEntry()
        }
        zip.putNextEntry(ZipEntry(MANIFEST))
        zip.write(manifest.encode().toByteArray(Charsets.UTF_8))
        zip.closeEntry()
        preview?.let { put(PREVIEW, it) }
        for ((rel, f) in files) put(rel, f)
        for (f in fonts) if (f.isFile) put(ProjectArchive.FONTS_DIR + f.name, f)
        zip.finish()
        zip.flush()
    }

    /**
     * Читает только манифест архива [zip] (без распаковки) и проверяет версию: нет манифеста - NOT_ELEMENT, версия новее
     * [FORMAT_VERSION] - NEWER_VERSION, не ZIP - NOT_ELEMENT / DAMAGED.
     */
    fun readManifest(zip: File): ElementManifest {
        val m = try {
            ZipFile(zip).use { z ->
                val e = z.getEntry(MANIFEST) ?: throw ElementException(Reason.NOT_ELEMENT)
                if (e.size > 1_000_000) throw ElementException(Reason.DAMAGED)
                val text = z.getInputStream(e).use { it.readBytes() }.toString(Charsets.UTF_8)
                ElementManifest.decode(text)
            }
        } catch (e: ElementException) { throw e }
        catch (e: java.util.zip.ZipException) { throw ElementException(if (ProjectArchive.isZipFile(zip)) Reason.DAMAGED else Reason.NOT_ELEMENT, e) }
        catch (e: IOException) { throw ElementException(if (ProjectArchive.isNoSpace(e)) Reason.NO_SPACE else Reason.READ_FAILED, e) }
        if (m.formatVersion > FORMAT_VERSION) throw ElementException(Reason.NEWER_VERSION)
        return m
    }

    /** Распаковка .vtelem в [dest] потоком (безопасные пути, пределы числа файлов и размера), с ходом по байтам. */
    fun unpack(zip: File, dest: File, progress: ElementProgress? = null): ElementManifest {
        val manifest = readManifest(zip)
        var files = 0
        var done = 0L
        val buf = ByteArray(BUF)
        try {
            ZipFile(zip).use { z ->
                val total = z.entries().asSequence().sumOf { e -> e.size.coerceAtLeast(0L) }
                val en = z.entries()
                while (en.hasMoreElements()) {
                    val e = en.nextElement()
                    if (e.isDirectory) continue
                    val rel = BackupMath.safePath(e.name) ?: continue
                    if (ProjectArchive.isJunk(rel)) continue
                    if (++files > ProjectArchive.MAX_ENTRIES) throw ElementException(Reason.TOO_LARGE)
                    val f = File(dest, rel)
                    f.parentFile?.mkdirs()
                    z.getInputStream(e).use { input ->
                        f.outputStream().use { o ->
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                done += n
                                if (done > ProjectArchive.MAX_BYTES) throw ElementException(Reason.TOO_LARGE)
                                o.write(buf, 0, n)
                                progress?.on(done, total)
                            }
                        }
                    }
                }
            }
        } catch (e: ElementException) { throw e }
        catch (e: IOException) { throw ElementException(if (ProjectArchive.isNoSpace(e)) Reason.NO_SPACE else Reason.DAMAGED, e) }
        catch (e: IllegalArgumentException) { throw ElementException(Reason.DAMAGED, e) }
        if (!File(dest, PROJECT).isFile) throw ElementException(Reason.DAMAGED)
        return manifest
    }
}
