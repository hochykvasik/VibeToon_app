package com.vibetoon.domain.project

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE

/**
 * Спринт 63: запись файлов без «полукопий». Обрыв (нет места, нет доступа, отмена) не оставляет ни временного
 * project.json.tmp, ни наполовину скопированной папки проекта, ни битого файла копии .tsproj.
 */
object SafeFiles {
    /**
     * Публикует готовый [tmp] одной атомарной операцией файловой системы.
     * Вызывающий код закрывает и при необходимости синхронизирует временный файл до вызова.
     * При отказе прежний [target] не удаляется, а [tmp] остаётся у вызывающего кода.
     * Если атомарный перенос недоступен, ошибка передаётся без копирования поверх [target].
     */
    fun replaceAtomically(tmp: File, target: File) {
        Files.move(tmp.toPath(), target.toPath(), ATOMIC_MOVE)
    }

    /**
     * Записывает текст [write] во временный [tmp] через буфер UTF-8, синхронизирует и публикует его.
     * При ошибке временный файл удаляется, а прежний [target] сохраняется.
     */
    fun writeAtomicallyStreaming(target: File, tmp: File, sync: Boolean = true, write: (java.io.Writer) -> Unit) {
        try {
            tmp.parentFile?.mkdirs()
            java.io.FileOutputStream(tmp).use { s ->
                val w = java.io.BufferedWriter(java.io.OutputStreamWriter(s, Charsets.UTF_8), 64 * 1024)
                write(w)
                w.flush()
                if (sync) s.fd.sync()
            }
            replaceAtomically(tmp, target)
        } catch (t: Throwable) {
            runCatching { tmp.delete() }
            throw t
        }
    }

    /** Записывает [bytes] через временный [tmp] с теми же гарантиями, что [writeAtomicallyStreaming]. */
    fun writeAtomically(target: File, tmp: File, bytes: ByteArray, sync: Boolean = true) {
        try {
            tmp.parentFile?.mkdirs()
            java.io.FileOutputStream(tmp).use { s ->
                s.write(bytes)
                if (sync) s.fd.sync()
            }
            replaceAtomically(tmp, target)
        } catch (t: Throwable) {
            runCatching { tmp.delete() }
            throw t
        }
    }

    /**
     * Перенос папки: переименование, а если оно невозможно (другой том) - копия и удаление исходной. Если копия
     * оборвалась, недописанная [dst] удаляется целиком и ошибка пробрасывается: в списке не появится полупроект.
     * [dst] не должна существовать.
     */
    fun moveDir(
        src: File, dst: File,
        rename: (File, File) -> Boolean = { a, b -> a.renameTo(b) },
        copy: (File, File) -> Unit = { a, b -> if (!a.copyRecursively(b, overwrite = false)) throw IOException("copy failed: ${a.name}") }
    ) {
        if (dst.exists()) throw IOException("target exists: ${dst.name}")
        if (rename(src, dst)) return
        try {
            copy(src, dst)
        } catch (t: Throwable) {
            runCatching { dst.deleteRecursively() }
            throw t
        }
        runCatching { src.deleteRecursively() }
    }

    enum class Outcome { OK, NO_SPACE, FAILED }

    /**
     * Запись в выбранный пользователем документ (копия .tsproj, настройки). При любой ошибке вызывается [cleanup]
     * (удалить созданный недописанный файл), исход - [Outcome.NO_SPACE] или [Outcome.FAILED]. Не бросает, кроме
     * отмены корутины ([java.util.concurrent.CancellationException]): её получатель тоже чистит файл.
     */
    fun writeDocument(open: () -> OutputStream?, cleanup: () -> Unit, body: (OutputStream) -> Unit): Outcome {
        return try {
            val out = open() ?: throw IOException("no output stream")
            out.use(body)
            Outcome.OK
        } catch (t: java.util.concurrent.CancellationException) {
            runCatching(cleanup)
            throw t
        } catch (t: Throwable) {
            runCatching(cleanup)
            if (ProjectArchive.isNoSpace(t)) Outcome.NO_SPACE else Outcome.FAILED
        }
    }

    /**
     * Чтение небольшого файла (настройки, JSON) с ограничением размера: null - файл больше [max] байт. Огромный файл,
     * выбранный по ошибке (видео вместо настроек), не читается в память целиком.
     */
    fun readCapped(input: java.io.InputStream, max: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > max) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
