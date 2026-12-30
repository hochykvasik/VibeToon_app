package com.vibetoon.domain.project

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Снимки Liquify остаются в памяти до подтверждения записи именно своей версии. */
class LiquifySaveQueue {
    data class Target(val projectId: String, val layerId: Int, val file: String)

    class Snapshot internal constructor(
        val target: Target,
        val revision: Long,
        val generation: Long,
        val width: Int,
        val height: Int,
        private val pixels: IntArray
    ) {

        fun copyPixels(): IntArray = pixels.copyOf()

        internal fun retarget(target: Target): Snapshot =
            Snapshot(target, revision, generation, width, height, pixels)
    }

    private val snapshots = LinkedHashMap<Target, Snapshot>()
    private var revision = 0L

    @Synchronized
    fun enqueue(target: Target, width: Int, height: Int, pixels: IntArray, generation: Long): Snapshot {
        require(width > 0 && height > 0 && width.toLong() * height.toLong() == pixels.size.toLong()) {
            "Liquify snapshot dimensions do not match its pixels"
        }
        check(revision < Long.MAX_VALUE) { "Liquify snapshot revision exhausted" }
        val snapshot = Snapshot(target, ++revision, generation, width, height, pixels.copyOf())
        snapshots[target] = snapshot
        return snapshot
    }

    @Synchronized
    fun pending(projectId: String): List<Snapshot> =
        snapshots.values.filter { it.target.projectId == projectId }

    @Synchronized
    fun latest(target: Target): Snapshot? = snapshots[target]

    /** Путь мог смениться после публикации нового raster asset, поэтому подтверждение ищется по версии. */
    @Synchronized
    fun acknowledge(snapshot: Snapshot): Boolean {
        val current = snapshots.entries.firstOrNull {
            it.value.revision == snapshot.revision &&
                it.key.projectId == snapshot.target.projectId && it.key.layerId == snapshot.target.layerId
        } ?: return false
        snapshots.remove(current.key)
        return true
    }

    @Synchronized
    fun remap(projectId: String, layerId: Int, from: String, to: String) {
        if (from == to) return
        val sourceTarget = Target(projectId, layerId, from)
        val source = snapshots[sourceTarget] ?: return
        val target = Target(projectId, layerId, to)
        val destination = snapshots[target]
        val moved = if (destination == null || source.revision > destination.revision) source.retarget(target) else null
        snapshots.remove(sourceTarget)
        if (moved != null) snapshots[target] = moved
    }

    /** Не забирает снимки из очереди до успеха, чтобы отказ или отмена не потеряли оставшиеся записи. */
    suspend fun flush(
        projectId: String,
        shouldWrite: (Snapshot) -> Boolean = { true },
        write: suspend (Snapshot) -> Boolean
    ): Boolean {
        for (snapshot in pending(projectId)) {
            if (latest(snapshot.target)?.revision != snapshot.revision) continue
            if (!shouldWrite(snapshot)) continue
            if (latest(snapshot.target)?.revision != snapshot.revision) continue
            currentCoroutineContext().ensureActive()
            // Завершаем начатую запись вместе с подтверждением, даже если автосохранение уже отменили.
            withContext(NonCancellable) {
                if (write(snapshot)) acknowledge(snapshot)
            }
        }
        return pending(projectId).isEmpty()
    }

    /** Счётчик версий сохраняется, чтобы позднее подтверждение не удалило новый снимок после сброса. */
    @Synchronized
    fun clear() { snapshots.clear() }
}
